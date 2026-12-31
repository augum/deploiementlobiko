import type {
  LocalAudioTrack,
  LocalTrack,
  LocalVideoTrack,
  RemoteTrack,
  Room,
  VideoTrack,
} from "livekit-client";
import { apiErrorCode, errorMessage } from "@/services/api";
import {
  callService,
  type CallAccess,
  type CallAvailability,
  type CallDetails,
  type CallDirection,
  type CallEndReason,
  type CallStatus,
  type CallType,
} from "./services/callService";
import { connectCallSocket, type CallEvent } from "./services/callSocket";

export type CallPhase =
  | "incoming" // ça sonne ici
  | "resumable" // appel actif retrouvé après un rechargement de la page
  | "starting" // autorisation du micro, puis création de l'appel
  | "outgoing" // ça sonne chez le correspondant
  | "connecting" // accepté, en attente du média
  | "active"
  | "reconnecting"
  | "ended"; // message final, affiché quelques secondes

export interface CurrentCall {
  ref: string | null;
  type: CallType;
  peerName: string;
  direction: CallDirection;
  phase: CallPhase;
  startedAt: number | null;
  peerPresent: boolean;
  micOn: boolean;
  camOn: boolean;
  audioBlocked: boolean;
  localVideo: VideoTrack | null;
  remoteVideo: VideoTrack | null;
  message?: string;
}

export interface CallSnapshot {
  call: CurrentCall | null;
  /** Connexion temps réel établie : sans elle, aucun appel ne peut sonner ici. */
  connected: boolean;
  /** Réponse du backend, seul juge ; null tant qu'elle est inconnue. */
  availability: CallAvailability | null;
  /** Change dès que l'historique a pu évoluer. */
  historyVersion: number;
}

const TERMINAL: CallStatus[] = ["COMPLETED", "CANCELLED", "MISSED", "REJECTED", "FAILED"];
const RETRY_DELAYS = [0, 2000, 4000, 8000, 12000]; // le serveur tolère 30 s d'absence
const ENDED_DISPLAY_MS = 4000;
const AVAILABILITY_CHECK_MS = 60_000;
const UNAVAILABLE_CHECK_MS = 15_000;

const wait = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));
const noop = () => undefined;
const isFinished = (e: unknown) =>
  ["CALL_ALREADY_TERMINATED", "CALL_ALREADY_REJECTED", "CALL_EXPIRED", "CALL_NOT_FOUND"].includes(
    apiErrorCode(e) ?? "",
  );

/** Chargé au premier appel seulement : la bibliothèque est volumineuse. */
const loadLiveKit = () => import("livekit-client");

/** Erreur dont le message est destiné à l'utilisateur. */
export class CallError extends Error {}

export const callErrorMessage = (e: unknown) =>
  e instanceof CallError ? e.message : errorMessage(e);

function endMessage(status: CallStatus, reason: CallEndReason | null, direction: CallDirection) {
  switch (status) {
    case "REJECTED":
      return "Appel refusé";
    case "MISSED":
      return direction === "INCOMING" ? "Appel manqué" : "Pas de réponse";
    case "CANCELLED":
      return direction === "INCOMING" ? "Appel manqué" : "Appel annulé";
  }
  switch (reason) {
    case "PARTICIPANT_LEFT":
      return "Le correspondant a été déconnecté";
    case "CONNECTION_FAILED":
      return "La connexion n'a pas pu être établie";
    case "MAX_DURATION":
      return "Durée maximale atteinte";
    case "SERVER_ERROR":
      return "Le service d'appel a rencontré une erreur";
    default:
      return "Appel terminé";
  }
}

const EVENT_STATUS: Partial<Record<CallEvent["event"], CallStatus>> = {
  CALL_REJECTED: "REJECTED",
  CALL_CANCELLED: "CANCELLED",
  CALL_MISSED: "MISSED",
  CALL_ENDED: "COMPLETED",
};

function mediaError(e: unknown): CallError {
  switch ((e as Error)?.name) {
    case "NotAllowedError":
      return new CallError(
        "Accès au micro ou à la caméra refusé. Autorisez-le dans les réglages du navigateur.",
      );
    case "NotFoundError":
      return new CallError("Aucun micro détecté sur cet appareil.");
    case "NotReadableError":
      return new CallError("Le micro ou la caméra est déjà utilisé par une autre application.");
    default:
      return new CallError("Impossible d'accéder au micro.");
  }
}

/**
 * Un seul appel à la fois, comme dans le backend. Celui-ci décide de tout (droits, états,
 * fin d'appel) ; cette classe reflète son état et gère la connexion LiveKit.
 *
 * `session` change à chaque nouvel appel et à chaque fin : après une attente, une
 * opération dont la session n'est plus la bonne s'arrête et libère ses ressources.
 */
export class CallManager {
  private snapshot: CallSnapshot = {
    call: null,
    connected: false,
    availability: null,
    historyVersion: 0,
  };
  private listeners = new Set<() => void>();
  private session = 0;
  private room: Room | null = null;
  private tracks: LocalTrack[] = [];
  private audioElements = new Set<HTMLMediaElement>();
  private ringing = false;
  private earlyEvents: CallEvent[] = [];
  /** Appels quittés ici mais dont la fin n'est pas encore confirmée par le serveur. */
  private closing = new Set<string>();
  /** Appels en cours dans une autre fenêtre, que l'utilisateur a choisi d'ignorer. */
  private ignored = new Set<string>();
  private timer: ReturnType<typeof setTimeout> | undefined;
  private closeSocket: (() => void) | null = null;
  private availabilityTimer: ReturnType<typeof setTimeout> | undefined;
  /** Change à chaque vérification et à la fermeture : une réponse tardive est ignorée. */
  private availabilityCheck = 0;

  subscribe = (listener: () => void) => {
    this.listeners.add(listener);
    return () => void this.listeners.delete(listener);
  };
  getSnapshot = () => this.snapshot;

  open() {
    void this.checkAvailability();
  }

  /** Interroge le backend, puis régulièrement : les boutons suivent une panne ou un retour. */
  private async checkAvailability() {
    clearTimeout(this.availabilityTimer);
    const check = ++this.availabilityCheck;
    const availability = await callService.availability().catch(() => null);
    if (this.availabilityCheck !== check) return;
    if (availability) {
      this.emit({ availability });
      // LiveKit en panne n'empêche pas de recevoir les événements ; un module désactivé, si.
      if (availability.code !== "CALLS_DISABLED") this.openSocket();
    }
    this.availabilityTimer = setTimeout(
      () => void this.checkAvailability(),
      availability?.available ? AVAILABILITY_CHECK_MS : UNAVAILABLE_CHECK_MS,
    );
  }

  private openSocket() {
    this.closeSocket ??= connectCallSocket({
      onEvent: (e) => this.onEvent(e),
      onConnected: () => {
        this.emit({ connected: true });
        void this.synchronise(); // les événements manqués ne sont pas rejoués
      },
      onDisconnected: () => this.snapshot.connected && this.emit({ connected: false }),
    });
  }

  close() {
    this.availabilityCheck++;
    clearTimeout(this.availabilityTimer);
    this.closeSocket?.();
    this.closeSocket = null;
    this.reset();
    this.emit({ connected: false });
  }

  // ---------------------------------------------------------------- actions

  async start(receiverId: number, peerName: string, type: CallType) {
    if (this.busy) throw new CallError("Vous avez déjà un appel en cours.");
    const { availability } = this.snapshot;
    if (!availability?.available) {
      throw new CallError(availability?.message ?? "Le service d'appel est injoignable.");
    }
    const session = this.begin({ ref: null, type, peerName, direction: "OUTGOING" }, "starting");
    try {
      // Le micro d'abord : inutile de faire sonner si l'on ne peut pas parler.
      if (!(await this.openMedia(type, session))) return;
      const access = await callService.initiate(receiverId, type);
      if (this.session !== session) {
        await callService.cancel(access.callReference).catch(noop); // annulé entre-temps
        this.historyChanged();
        return;
      }
      this.ringing = access.callStatus === "RINGING";
      this.patch({ ref: access.callReference, phase: "outgoing" });
      this.earlyEvents.splice(0).forEach((e) => this.onEvent(e));
      if (this.session === session) await this.join(access, session);
    } catch (e) {
      if (this.session !== session) return;
      this.reset();
      void this.synchronise(); // un appel entrant a pu arriver au même moment
      throw e;
    }
  }

  async accept() {
    const call = this.call;
    if (call?.phase !== "incoming" || !call.ref) return;
    const session = this.session;
    this.patch({ phase: "connecting" });
    try {
      if (!(await this.openMedia(call.type, session))) return;
    } catch (e) {
      if (this.session !== session) return;
      this.patch({ phase: "incoming" }); // l'utilisateur peut corriger et réessayer
      this.watchRinging();
      throw e;
    }
    await this.connect(session, () => callService.accept(call.ref!));
  }

  /** Reprend, dans cette fenêtre, un appel encore actif côté serveur. */
  async resume() {
    const call = this.call;
    if (call?.phase !== "resumable" || !call.ref) return;
    const session = this.session;
    this.patch({ phase: "connecting" });
    try {
      if (!(await this.openMedia(call.type, session))) return;
    } catch (e) {
      if (this.session === session) this.patch({ phase: "resumable" });
      throw e;
    }
    await this.connect(session, () => callService.renewToken(call.ref!));
  }

  /** Masque l'appel sans y mettre fin : il se poursuit dans une autre fenêtre. */
  ignore() {
    if (this.call?.phase !== "resumable" || !this.call.ref) return;
    this.ignored.add(this.call.ref);
    this.reset();
  }

  /** Refuse, annule ou raccroche, selon l'état de l'appel. */
  async hangUp() {
    const call = this.call;
    if (!call || call.phase === "ended") return;
    if (!call.ref) return this.reset(); // start() annulera l'appel s'il vient d'être créé
    const { ref, direction } = call;
    const wasRinging = this.ringing;
    this.finish(
      wasRinging ? (direction === "INCOMING" ? "Appel refusé" : "Appel annulé") : "Appel terminé",
    );
    await this.terminate(ref, direction, wasRinging);
  }

  async setMicrophone(on: boolean) {
    const track = this.localAudio;
    if (!track) return;
    await (on ? track.unmute() : track.mute());
    this.patch({ micOn: on });
  }

  async setCamera(on: boolean) {
    const session = this.session;
    let track = this.localVideo;
    if (!track && on) {
      const { createLocalVideoTrack } = await loadLiveKit();
      try {
        track = await createLocalVideoTrack();
      } catch (e) {
        throw mediaError(e);
      }
      if (this.session !== session) return track.stop();
      this.tracks.push(track);
      await this.room?.localParticipant.publishTrack(track);
    } else if (track) {
      try {
        await (on ? track.unmute() : track.mute());
      } catch (e) {
        throw mediaError(e);
      }
    }
    if (this.session === session)
      this.patch({ camOn: on, localVideo: on ? (track ?? null) : null });
  }

  /** Le navigateur exige parfois un clic avant de jouer du son. */
  async unblockAudio() {
    await this.room?.startAudio();
  }

  // ---------------------------------------------------------------- événements serveur

  private onEvent(e: CallEvent) {
    const call = this.call;
    const status = EVENT_STATUS[e.event];
    if (status) {
      this.closing.delete(e.callReference);
      this.historyChanged();
    }
    if (e.event === "INCOMING_CALL") {
      if (this.busy) return;
      this.begin(
        {
          ref: e.callReference,
          type: e.callType,
          peerName: e.callerDisplayName || `Utilisateur n° ${e.callerId}`,
          direction: "INCOMING",
        },
        "incoming",
      );
      this.ringing = true;
      this.watchRinging(e.ringExpiresAt);
      return;
    }
    if (call?.phase === "starting") {
      this.earlyEvents.push(e); // la réponse HTTP n'est pas encore arrivée
      return;
    }
    if (!call || call.phase === "ended" || call.ref !== e.callReference) return;
    if (status) {
      this.finish(endMessage(status, e.endReason ?? null, call.direction));
    } else if (e.event === "CALL_ACCEPTED") {
      if (call.phase === "incoming") {
        this.finish("Appel pris sur un autre appareil");
      } else {
        this.ringing = false;
        if (call.phase === "outgoing") this.patch({ phase: "connecting" });
      }
    }
    // PARTICIPANT_JOINED / PARTICIPANT_LEFT : la salle LiveKit donne la même
    // information directement et plus tôt.
  }

  /** Aligne l'affichage sur l'état du serveur. */
  private async synchronise() {
    const before = this.call;
    const active = await callService.active().catch(() => null);
    if (!active) return;
    for (const c of active.filter((c) => this.closing.has(c.callReference))) {
      void this.terminate(c.callReference, c.direction, isRinging(c));
    }
    const call = this.call;
    if (call?.ref && call.phase !== "ended") {
      const mine = active.find((c) => c.callReference === call.ref);
      if (!mine) {
        if (before?.ref === call.ref) await this.finishIfOver(call.ref);
      } else if (!isRinging(mine)) {
        if (call.phase === "incoming") this.finish("Appel pris sur un autre appareil");
        else if (this.ringing) {
          this.ringing = false;
          if (call.phase === "outgoing") this.patch({ phase: "connecting" });
        }
      }
      return;
    }
    const found = active.find(
      (c) => !this.closing.has(c.callReference) && !this.ignored.has(c.callReference),
    );
    if (!found || this.busy) return;
    const incoming = found.direction === "INCOMING" && isRinging(found);
    this.begin(
      {
        ref: found.callReference,
        type: found.callType,
        peerName: found.peerDisplayName || `Utilisateur n° ${found.peerId}`,
        direction: found.direction,
      },
      incoming ? "incoming" : "resumable",
    );
    this.ringing = isRinging(found);
    if (found.startedAt) this.patch({ startedAt: new Date(found.startedAt).getTime() });
    if (incoming) this.watchRinging();
  }

  /** Filet de sécurité si l'événement de fin de sonnerie se perd. */
  private watchRinging(expiresAt?: string) {
    const session = this.session;
    clearTimeout(this.timer);
    const left = expiresAt ? Math.max(0, new Date(expiresAt).getTime() - Date.now()) : 0;
    this.timer = setTimeout(async () => {
      const call = this.call;
      if (this.session !== session || call?.phase !== "incoming" || !call.ref) return;
      await this.finishIfOver(call.ref);
      if (this.session === session && this.call?.phase === "incoming") this.watchRinging();
    }, left + 6000);
  }

  /** Termine l'affichage si le serveur considère l'appel comme fini. */
  private async finishIfOver(ref: string): Promise<boolean> {
    const details = await callService.get(ref).catch(() => null);
    if (!details || !TERMINAL.includes(details.callStatus)) return false;
    if (this.call?.ref === ref && this.call.phase !== "ended") {
      this.finish(endMessage(details.callStatus, details.endReason, details.direction));
    }
    return true;
  }

  private async terminate(ref: string, direction: CallDirection, ringing: boolean) {
    this.closing.add(ref);
    const beforeAnswer = direction === "INCOMING" ? callService.reject : callService.cancel;
    const [first, second] = ringing
      ? [beforeAnswer, callService.end]
      : [callService.end, beforeAnswer];
    try {
      // L'autre personne peut répondre au même instant : le second appel couvre ce cas.
      await first(ref).catch((e) => {
        const code = apiErrorCode(e);
        if (code === "CALL_ALREADY_ACCEPTED" || code === "CALL_INVALID_STATE") return second(ref);
        throw e;
      });
      this.closing.delete(ref);
    } catch (e) {
      // Serveur injoignable : nouvel essai à la prochaine connexion (synchronise).
      if (isFinished(e)) this.closing.delete(ref);
    }
    this.historyChanged();
  }

  // ---------------------------------------------------------------- média

  /** @returns faux si l'appel a été quitté pendant la demande d'autorisation */
  private async openMedia(type: CallType, session: number): Promise<boolean> {
    if (!navigator.mediaDevices?.getUserMedia) {
      throw new CallError("Les appels nécessitent une connexion sécurisée (HTTPS).");
    }
    const { createLocalTracks } = await loadLiveKit();
    const wantCamera = type === "VIDEO" && (this.call?.camOn ?? true);
    let tracks: LocalTrack[];
    try {
      tracks = await createLocalTracks({ audio: true, video: wantCamera });
    } catch (e) {
      if (!wantCamera) throw mediaError(e);
      // Caméra absente ou refusée : l'appel reste possible avec le micro seul.
      tracks = await createLocalTracks({ audio: true, video: false }).catch((err) => {
        throw mediaError(err);
      });
    }
    if (this.session !== session) {
      tracks.forEach((t) => t.stop());
      return false;
    }
    this.tracks = tracks;
    if (this.call && !this.call.micOn) await this.localAudio?.mute();
    this.patch({ camOn: !!this.localVideo, localVideo: this.localVideo ?? null });
    return true;
  }

  private async connect(session: number, getAccess: () => Promise<CallAccess>) {
    try {
      const access = await getAccess();
      if (this.session !== session) return;
      this.ringing = access.callStatus === "RINGING";
      await this.join(access, session);
    } catch (e) {
      if (this.session !== session) return;
      this.finish(callErrorMessage(e));
    }
  }

  private async join(access: CallAccess, session: number) {
    try {
      await this.enterRoom(access, session);
    } catch {
      if (this.session !== session || !this.call) return;
      const { direction } = this.call;
      const wasRinging = this.ringing;
      this.finish("Connexion au service d'appel impossible");
      await this.terminate(access.callReference, direction, wasRinging);
    }
  }

  private async enterRoom(access: CallAccess, session: number) {
    const { DisconnectReason, Room, RoomEvent, Track } = await loadLiveKit();
    if (this.session !== session) return;
    const room = new Room({ adaptiveStream: true, dynacast: true });
    const isCurrent = () => this.room === room && this.session === session;
    const when = (action: () => void) => () => {
      if (isCurrent()) action();
    };
    const showRemoteVideo = () => {
      const [peer] = room.remoteParticipants.values();
      const camera = peer?.getTrackPublication(Track.Source.Camera);
      const track = camera && !camera.isMuted ? camera.videoTrack : undefined;
      this.patch({ remoteVideo: track ?? null });
    };

    room
      .on(
        RoomEvent.ParticipantConnected,
        when(() => this.updatePresence(room)),
      )
      .on(
        RoomEvent.ParticipantDisconnected,
        when(() => this.updatePresence(room)),
      )
      .on(
        RoomEvent.Reconnecting,
        when(() => this.patch({ phase: "reconnecting" })),
      )
      .on(
        RoomEvent.Reconnected,
        when(() => this.updatePresence(room)),
      )
      .on(RoomEvent.TrackMuted, when(showRemoteVideo))
      .on(RoomEvent.TrackUnmuted, when(showRemoteVideo))
      .on(
        RoomEvent.AudioPlaybackStatusChanged,
        when(() => this.patch({ audioBlocked: !room.canPlaybackAudio })),
      )
      .on(RoomEvent.TrackSubscribed, (track: RemoteTrack) => {
        if (!isCurrent()) return;
        if (track.kind === Track.Kind.Audio) {
          const element = track.attach();
          document.body.appendChild(element);
          this.audioElements.add(element);
        } else showRemoteVideo();
      })
      .on(RoomEvent.TrackUnsubscribed, (track: RemoteTrack) => {
        if (track.kind === Track.Kind.Audio) {
          track.detach().forEach((element) => {
            element.remove();
            this.audioElements.delete(element);
          });
        } else if (isCurrent()) showRemoteVideo();
      })
      .on(RoomEvent.Disconnected, (reason) => {
        if (!isCurrent()) return;
        if (reason === DisconnectReason.DUPLICATE_IDENTITY) {
          if (this.call?.ref) this.ignored.add(this.call.ref);
          this.finish("L'appel continue dans une autre fenêtre");
        } else void this.rejoin(session);
      });

    this.room = room;
    await room.connect(access.livekitUrl, access.token);
    if (!isCurrent()) return void room.disconnect();
    for (const track of this.tracks) await room.localParticipant.publishTrack(track);
    if (isCurrent()) this.updatePresence(room);
  }

  /** LiveKit a abandonné : nouveau jeton, tant que le serveur considère l'appel actif. */
  private async rejoin(session: number) {
    const ref = this.call?.ref;
    if (!ref) return;
    this.patch({ phase: "reconnecting", peerPresent: false, remoteVideo: null });
    for (const delay of RETRY_DELAYS) {
      await wait(delay);
      if (this.session !== session) return;
      this.releaseMedia();
      try {
        const access = await callService.renewToken(ref);
        if (this.session !== session) return;
        this.ringing = access.callStatus === "RINGING";
        if (!(await this.openMedia(access.callType, session))) return;
        return await this.enterRoom(access, session);
      } catch (e) {
        if (this.session !== session) return;
        if (isFinished(e)) {
          if (!(await this.finishIfOver(ref)) && this.session === session) {
            this.finish("Appel terminé");
          }
          return;
        }
      }
    }
    if (this.session !== session || !this.call) return;
    const { direction } = this.call;
    const wasRinging = this.ringing;
    this.finish("Connexion perdue");
    await this.terminate(ref, direction, wasRinging);
  }

  private updatePresence(room: Room) {
    const peerPresent = room.remoteParticipants.size > 0;
    // Le destinataire ne peut entrer dans la salle qu'après avoir accepté.
    if (peerPresent) this.ringing = false;
    const startedAt = this.call?.startedAt ?? (peerPresent ? Date.now() : null);
    this.patch({
      peerPresent,
      startedAt,
      phase: startedAt ? "active" : this.ringing ? "outgoing" : "connecting",
      ...(peerPresent ? {} : { remoteVideo: null }),
    });
  }

  private get localAudio() {
    return this.tracks.find((t) => t.kind === "audio") as LocalAudioTrack | undefined;
  }
  private get localVideo() {
    return this.tracks.find((t) => t.kind === "video") as LocalVideoTrack | undefined;
  }

  /** Quitte la salle, éteint micro et caméra. */
  private releaseMedia() {
    const room = this.room;
    this.room = null; // d'abord : les événements qui suivent sont ignorés
    void room?.disconnect();
    this.tracks.splice(0).forEach((t) => t.stop());
    this.audioElements.forEach((element) => {
      element.srcObject = null;
      element.remove();
    });
    this.audioElements.clear();
  }

  // ---------------------------------------------------------------- état

  private get call() {
    return this.snapshot.call;
  }

  get busy() {
    const phase = this.call?.phase;
    return !!phase && phase !== "ended" && phase !== "resumable";
  }

  private begin(
    call: Pick<CurrentCall, "ref" | "type" | "peerName" | "direction">,
    phase: CallPhase,
  ) {
    this.reset();
    this.emit({
      call: {
        ...call,
        phase,
        startedAt: null,
        peerPresent: false,
        micOn: true,
        camOn: call.type === "VIDEO",
        audioBlocked: false,
        localVideo: null,
        remoteVideo: null,
      },
    });
    return this.session;
  }

  private finish(message: string) {
    const call = this.call;
    this.reset();
    if (!call) return;
    this.emit({
      call: { ...call, phase: "ended", message, localVideo: null, remoteVideo: null },
    });
    this.timer = setTimeout(() => this.reset(), ENDED_DISPLAY_MS);
  }

  private reset() {
    this.session++;
    clearTimeout(this.timer);
    this.releaseMedia();
    this.ringing = false;
    this.earlyEvents = [];
    if (this.call) this.emit({ call: null });
  }

  private patch(change: Partial<CurrentCall>) {
    if (this.call) this.emit({ call: { ...this.call, ...change } });
  }

  private historyChanged() {
    this.emit({ historyVersion: this.snapshot.historyVersion + 1 });
  }

  private emit(change: Partial<CallSnapshot>) {
    this.snapshot = { ...this.snapshot, ...change };
    this.listeners.forEach((l) => l());
  }
}

function isRinging(c: CallDetails) {
  return c.callStatus === "RINGING" || c.callStatus === "INITIATED";
}
