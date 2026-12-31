import { Client, ReconnectionTimeMode } from "@stomp/stompjs";
import { CALLS_WS_URL } from "@/services/api";
import { authService } from "@/auth/authService";
import { getSession } from "@/auth/session";
import type { CallEndReason, CallType } from "./callService";

/** CallEventDto. callerId, callerDisplayName et ringExpiresAt : INCOMING_CALL uniquement. */
export interface CallEvent {
  event:
    | "INCOMING_CALL"
    | "CALL_ACCEPTED"
    | "CALL_REJECTED"
    | "CALL_CANCELLED"
    | "CALL_ENDED"
    | "CALL_MISSED"
    | "PARTICIPANT_JOINED"
    | "PARTICIPANT_LEFT";
  callReference: string;
  callType: CallType;
  callerId?: number;
  callerDisplayName?: string;
  ringExpiresAt?: string;
  endReason?: CallEndReason;
  timestamp: string;
}

interface Handlers {
  onEvent: (event: CallEvent) => void;
  onConnected: () => void;
  onDisconnected: () => void;
}

/** Ouvre la connexion temps réel. Renvoie la fonction qui la ferme. */
export function connectCallSocket({ onEvent, onConnected, onDisconnected }: Handlers) {
  const client = new Client({
    brokerURL: CALLS_WS_URL,
    reconnectDelay: 2000,
    maxReconnectDelay: 30000,
    reconnectTimeMode: ReconnectionTimeMode.EXPONENTIAL,
    heartbeatIncoming: 10000,
    heartbeatOutgoing: 10000,
    // Relu à chaque reconnexion : le jeton peut avoir été prolongé. Il voyage dans la
    // trame CONNECT, jamais dans l'URL.
    beforeConnect: async (c) => {
      c.connectHeaders = { Authorization: `Bearer ${getSession()?.token ?? ""}` };
    },
    onConnect: () => {
      client.subscribe("/user/queue/calls", (m) => onEvent(JSON.parse(m.body) as CallEvent));
      onConnected();
    },
    // Jeton refusé : l'API confirmera par un 401, qui ferme la session.
    onStompError: () => void authService.refresh().catch(() => undefined),
    onWebSocketClose: onDisconnected,
  });
  client.activate();
  return () => void client.deactivate();
}
