// Session renvoyée par /api/auth/login, /register et /refresh (AuthResponseDto).
// Conservée dans sessionStorage : elle disparaît à la fermeture de l'onglet.
export interface AuthResponse {
  token: string;
  expiresAt: string;
  id: number;
  nom: string | null;
  prenom: string | null;
  role: string | null;
}

export interface Session extends AuthResponse {
  /** Moment (horloge du navigateur) où le jeton a été reçu : sert à décider quand le prolonger. */
  receivedAt: number;
}

const KEY = "medicare_auth_session";
// Ancienne session sans jeton : inutilisable avec le backend actuel.
sessionStorage.removeItem("medicare_auth_user");

let current: Session | null = read();

function read(): Session | null {
  try {
    const s = JSON.parse(sessionStorage.getItem(KEY) ?? "null") as Session | null;
    return s?.token && !isExpired(s) ? s : null;
  } catch {
    return null;
  }
}

export function isExpired(s: Session) {
  return new Date(s.expiresAt).getTime() <= Date.now();
}

/** Vrai lorsque la moitié de la durée de vie du jeton est écoulée. */
export function shouldRefresh(s: Session) {
  const end = new Date(s.expiresAt).getTime();
  return Date.now() - s.receivedAt > (end - s.receivedAt) / 2;
}

export const getSession = () => current;

export function saveSession(data: AuthResponse): Session {
  current = { ...data, receivedAt: Date.now() };
  sessionStorage.setItem(KEY, JSON.stringify(current));
  return current;
}

export function clearSession() {
  current = null;
  sessionStorage.removeItem(KEY);
}
