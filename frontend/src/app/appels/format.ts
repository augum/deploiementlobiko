import type { CallDirection, CallStatus } from "./services/callService";

export function formatDuration(seconds: number) {
  const s = Math.max(0, Math.floor(seconds));
  const pad = (n: number) => String(n).padStart(2, "0");
  const h = Math.floor(s / 3600);
  const rest = `${pad(Math.floor((s % 3600) / 60))}:${pad(s % 60)}`;
  return h ? `${h}:${rest}` : rest;
}

export const STATUS_LABELS: Record<CallStatus, string> = {
  INITIATED: "Initié",
  RINGING: "Sonne",
  ACCEPTED: "Accepté",
  IN_PROGRESS: "En cours",
  COMPLETED: "Terminé",
  REJECTED: "Refusé",
  CANCELLED: "Annulé",
  MISSED: "Manqué",
  FAILED: "Échoué",
};

export const DIRECTION_LABELS: Record<CallDirection, string> = {
  INCOMING: "Entrant",
  OUTGOING: "Sortant",
};
