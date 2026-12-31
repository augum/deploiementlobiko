import { useEffect, useRef, useState } from "react";
import type { VideoTrack } from "livekit-client";
import { Mic, MicOff, Phone, PhoneOff, Video, VideoOff, Volume2 } from "lucide-react";
import {
  AlertDialog,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from "@/components/ui/alert-dialog";
import { Button } from "@/components/ui/button";
import { cn } from "@/lib/utils";
import { useCalls } from "../CallContext";
import type { CurrentCall } from "../callManager";
import { formatDuration } from "../format";
import { playRingtone } from "../ringtone";

function VideoView({
  track,
  mirror,
  className,
}: {
  track: VideoTrack;
  mirror?: boolean;
  className?: string;
}) {
  const ref = useRef<HTMLVideoElement>(null);
  useEffect(() => {
    const element = ref.current;
    if (!element) return;
    track.attach(element);
    return () => void track.detach(element);
  }, [track]);
  return (
    <video
      ref={ref}
      autoPlay
      playsInline
      muted
      className={cn(className, mirror && "-scale-x-100")}
    />
  );
}

function Duration({ since }: { since: number }) {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const id = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(id);
  }, []);
  return <span className="tabular-nums">{formatDuration((now - since) / 1000)}</span>;
}

function Status({ call }: { call: CurrentCall }) {
  switch (call.phase) {
    case "starting":
      return "Préparation de l'appel…";
    case "outgoing":
      return "Ça sonne…";
    case "connecting":
      return "Connexion…";
    case "reconnecting":
      return "Reconnexion…";
    case "resumable":
      return "Un appel est en cours";
    case "ended":
      return call.message;
    default:
      if (!call.peerPresent) return "Correspondant déconnecté, attente de son retour…";
      return call.startedAt ? <Duration since={call.startedAt} /> : null;
  }
}

/** Appel entrant et appel en cours ; à placer une seule fois dans la mise en page. */
export function CallOverlay() {
  const calls = useCalls();
  const { call, hangUp } = calls;
  const phase = call?.phase;
  const peerName = call?.peerName;

  useEffect(() => {
    if (phase === "incoming" || phase === "outgoing") return playRingtone(phase);
  }, [phase]);

  useEffect(() => {
    if (phase !== "incoming") return;
    const title = document.title;
    document.title = `Appel entrant : ${peerName}`;
    return () => {
      document.title = title;
    };
  }, [phase, peerName]);

  // Quitter la page couperait la conversation.
  const inCall = !!phase && !["incoming", "resumable", "ended"].includes(phase);
  useEffect(() => {
    if (!inCall) return;
    const warn = (e: BeforeUnloadEvent) => e.preventDefault();
    window.addEventListener("beforeunload", warn);
    return () => window.removeEventListener("beforeunload", warn);
  }, [inCall]);

  if (!call) return null;

  if (call.phase === "incoming")
    return (
      <AlertDialog open>
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>{call.peerName}</AlertDialogTitle>
            <AlertDialogDescription>
              {call.type === "VIDEO" ? "Appel vidéo entrant" : "Appel audio entrant"}
            </AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <Button variant="destructive" onClick={hangUp}>
              <PhoneOff className="h-4 w-4" /> Refuser
            </Button>
            <Button onClick={calls.accept}>
              {call.type === "VIDEO" ? (
                <Video className="h-4 w-4" />
              ) : (
                <Phone className="h-4 w-4" />
              )}
              Répondre
            </Button>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>
    );

  return (
    <section
      aria-label="Appel"
      // Une fenêtre modale ouverte désactive les clics hors d'elle : l'appel doit rester utilisable.
      className={cn(
        "pointer-events-auto fixed inset-x-3 bottom-3 z-60 space-y-3 rounded-xl border bg-card p-4 shadow-elegant sm:left-auto",
        call.type === "VIDEO" ? "sm:w-[28rem]" : "sm:w-80",
      )}
    >
      {call.type === "VIDEO" && inCall && (
        <div className="relative aspect-video overflow-hidden rounded-lg bg-muted">
          {call.remoteVideo ? (
            <VideoView track={call.remoteVideo} className="h-full w-full object-contain" />
          ) : (
            <div className="flex h-full items-center justify-center text-muted-foreground">
              <VideoOff className="h-8 w-8" />
            </div>
          )}
          {call.localVideo && (
            <VideoView
              track={call.localVideo}
              mirror
              className="absolute bottom-2 right-2 w-1/4 rounded-md border object-cover"
            />
          )}
        </div>
      )}
      <div>
        <div className="truncate font-medium">{call.peerName}</div>
        <div role="status" className="text-sm text-muted-foreground">
          <Status call={call} />
        </div>
      </div>
      {call.audioBlocked && inCall && (
        <Button size="sm" variant="secondary" className="w-full" onClick={calls.unblockAudio}>
          <Volume2 className="h-4 w-4" /> Activer le son
        </Button>
      )}
      {call.phase === "resumable" ? (
        <div className="flex flex-wrap gap-2">
          <Button size="sm" onClick={calls.resume}>
            <Phone className="h-4 w-4" /> Reprendre ici
          </Button>
          <Button size="sm" variant="destructive" onClick={hangUp}>
            <PhoneOff className="h-4 w-4" /> Raccrocher
          </Button>
          <Button size="sm" variant="ghost" onClick={calls.ignore}>
            Ignorer
          </Button>
        </div>
      ) : (
        call.phase !== "ended" && (
          <div className="flex gap-2">
            {call.phase !== "starting" && (
              <Button
                size="icon"
                variant="outline"
                aria-label={call.micOn ? "Couper le micro" : "Activer le micro"}
                onClick={() => calls.setMicrophone(!call.micOn)}
              >
                {call.micOn ? <Mic className="h-4 w-4" /> : <MicOff className="h-4 w-4" />}
              </Button>
            )}
            {call.phase !== "starting" && call.type === "VIDEO" && (
              <Button
                size="icon"
                variant="outline"
                aria-label={call.camOn ? "Couper la caméra" : "Activer la caméra"}
                onClick={() => calls.setCamera(!call.camOn)}
              >
                {call.camOn ? <Video className="h-4 w-4" /> : <VideoOff className="h-4 w-4" />}
              </Button>
            )}
            <Button variant="destructive" className="flex-1" onClick={hangUp}>
              <PhoneOff className="h-4 w-4" />
              {call.phase === "starting" || call.phase === "outgoing" ? "Annuler" : "Raccrocher"}
            </Button>
          </div>
        )
      )}
    </section>
  );
}
