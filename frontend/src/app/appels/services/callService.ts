import { api } from "@/services/api";

export type CallType = "AUDIO" | "VIDEO";
export type CallDirection = "INCOMING" | "OUTGOING";
export type CallStatus =
  | "INITIATED"
  | "RINGING"
  | "ACCEPTED"
  | "REJECTED"
  | "IN_PROGRESS"
  | "COMPLETED"
  | "CANCELLED"
  | "MISSED"
  | "FAILED";
export type CallEndReason =
  | "HANGUP"
  | "REJECTED"
  | "CANCELLED"
  | "NO_ANSWER"
  | "PARTICIPANT_LEFT"
  | "CONNECTION_FAILED"
  | "ROOM_FINISHED"
  | "MAX_DURATION"
  | "SERVER_ERROR";

/** CallTokenResponseDto : accès à la salle LiveKit. Ne jamais journaliser ni stocker. */
export interface CallAccess {
  callReference: string;
  callType: CallType;
  callStatus: CallStatus;
  roomName: string;
  livekitUrl: string;
  token: string;
  tokenExpiresAt: string;
  ringExpiresAt: string | null;
}

/** CallResponseDto, du point de vue de l'utilisateur connecté. */
export interface CallDetails {
  callReference: string;
  callType: CallType;
  callStatus: CallStatus;
  direction: CallDirection;
  peerId: number;
  peerDisplayName: string;
  initiatedAt: string;
  acceptedAt: string | null;
  startedAt: string | null;
  endedAt: string | null;
  durationSeconds: number | null;
  endReason: CallEndReason | null;
}

/** CallAvailabilityDto. code : CALLS_DISABLED ou LIVEKIT_UNAVAILABLE, null si disponible. */
export interface CallAvailability {
  available: boolean;
  code: string | null;
  message: string | null;
}

export interface CallHistoryPage {
  content: CallDetails[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface CallHistoryQuery {
  callType?: CallType;
  status?: CallStatus;
  direction?: CallDirection;
  sort?: "ASC" | "DESC";
  page?: number;
  size?: number;
}

export type CallAction = "accept" | "token" | "reject" | "cancel" | "end";

// Les erreurs sont affichées par l'appelant, dans le contexte de l'appel.
const quiet = { skipErrorToast: true };

const act = <T>(ref: string, action: CallAction) =>
  api.post<T>(`/api/calls/${ref}/${action}`, undefined, quiet).then((r) => r.data);

export const callService = {
  availability: () =>
    api.get<CallAvailability>("/api/calls/availability", quiet).then((r) => r.data),
  initiate: (receiverId: number, callType: CallType) =>
    api
      .post<CallAccess>("/api/calls/initiate", { receiverId, callType }, quiet)
      .then((r) => r.data),
  accept: (ref: string) => act<CallAccess>(ref, "accept"),
  renewToken: (ref: string) => act<CallAccess>(ref, "token"),
  reject: (ref: string) => act<CallDetails>(ref, "reject"),
  cancel: (ref: string) => act<CallDetails>(ref, "cancel"),
  end: (ref: string) => act<CallDetails>(ref, "end"),
  get: (ref: string) => api.get<CallDetails>(`/api/calls/${ref}`, quiet).then((r) => r.data),
  active: () => api.get<CallDetails[]>("/api/calls/active", quiet).then((r) => r.data),
  history: (params: CallHistoryQuery) =>
    api.get<CallHistoryPage>("/api/calls/history", { ...quiet, params }).then((r) => r.data),
};
