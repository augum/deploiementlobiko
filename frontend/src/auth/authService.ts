import { AxiosError } from "axios";
import { api, apiErrorCode, errorMessage } from "@/services/api";
import { clearSession, getSession, saveSession, type AuthResponse, type Session } from "./session";

export interface AuthUser {
  id: number;
  nom?: string;
  prenom?: string;
  role?: string;
}

// RegisterRequestDto : le rôle n'est pas accepté, le compte créé est toujours PATIENT.
export interface RegisterPayload {
  nom: string;
  postnom?: string;
  prenom: string;
  login: string;
  password: string;
}

const quiet = { skipErrorToast: true };

export const toAuthUser = (s: Session): AuthUser => ({
  id: s.id,
  nom: s.nom ?? undefined,
  prenom: s.prenom ?? undefined,
  role: s.role ?? undefined,
});

let refreshing: Promise<AuthUser | null> | null = null;

export const authService = {
  login: (login: string, password: string) =>
    api
      .post<AuthResponse>("/api/auth/login", { login, password }, quiet)
      .then((r) => toAuthUser(saveSession(r.data))),

  register: (data: RegisterPayload) =>
    api
      .post<AuthResponse>("/api/auth/register", data, quiet)
      .then((r) => toAuthUser(saveSession(r.data))),

  /** Prolonge la session. Renvoie null si l'utilisateur s'est déconnecté entre-temps. */
  refresh: () => {
    const token = getSession()?.token;
    refreshing ??= api
      .post<AuthResponse>("/api/auth/refresh", undefined, quiet)
      .then((r) => (getSession()?.token === token ? toAuthUser(saveSession(r.data)) : null))
      .finally(() => {
        refreshing = null;
      });
    return refreshing;
  },

  // Le backend n'a pas d'endpoint de déconnexion : le jeton est simplement oublié.
  logout: () => clearSession(),
};

/**
 * Message pour les pages de connexion et d'inscription. Quand le module d'authentification
 * est désactivé (CALLS_ENABLED=false), le backend répond 403 sans en-têtes CORS : le
 * navigateur ne voit alors qu'une erreur réseau. Un endpoint public permet de distinguer
 * ce cas d'un serveur réellement injoignable.
 */
export async function authErrorMessage(err: unknown): Promise<string> {
  const response = (err as AxiosError).response;
  const disabled = response
    ? response.status === 403 && !apiErrorCode(err)
    : await api.get("/api/specialites", quiet).then(
        () => true,
        () => false,
      );
  return disabled ? "La connexion n'est pas encore activée sur le serveur." : errorMessage(err);
}

export function rolesOf(u: AuthUser | null): string[] {
  const role = u?.role
    ?.trim()
    .toUpperCase()
    .replace(/^ROLE_/, "")
    .trim();
  return role ? [role] : [];
}
