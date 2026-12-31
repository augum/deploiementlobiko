import axios, { AxiosError } from "axios";
import { toast } from "sonner";
import { getSession } from "@/auth/session";

declare module "axios" {
  interface AxiosRequestConfig {
    /** L'appelant affiche lui-même l'erreur. */
    skipErrorToast?: boolean;
  }
}

export const API_BASE_URL = (
  (import.meta.env.VITE_API_BASE_URL as string | undefined) || "https://api2.bdomkikwit.tech"
).replace(/\/+$/, "");

/** WebSocket des appels : même hôte que l'API (https -> wss). */
export const CALLS_WS_URL = `${API_BASE_URL.replace(/^http/, "ws")}/ws/calls`;

export const api = axios.create({
  baseURL: API_BASE_URL,
  headers: { "Content-Type": "application/json" },
  timeout: 15000,
});

api.interceptors.request.use((config) => {
  const token = getSession()?.token;
  if (token) config.headers.set("Authorization", `Bearer ${token}`);
  return config;
});

/** Code stable renvoyé par /api/auth et /api/calls (CallErrorDto) ; absent des autres endpoints. */
export function apiErrorCode(error: unknown): string | undefined {
  return (error as AxiosError<{ code?: string }>)?.response?.data?.code;
}

const FRIENDLY: Record<number, string> = {
  400: "Données invalides. Vérifiez les champs saisis.",
  401: "Authentification requise. Veuillez vous reconnecter.",
  403: "Vous n'avez pas les droits pour cette action.",
  404: "Ressource introuvable.",
  409: "Conflit : cet élément existe déjà.",
  413: "Fichier trop volumineux.",
  500: "Erreur interne du serveur. Réessayez plus tard.",
};

export function errorMessage(error: unknown): string {
  const response = (error as AxiosError<{ message?: string }>)?.response;
  if (!response) return "Impossible de joindre le serveur (erreur réseau).";
  // Les messages accompagnés d'un code sont rédigés pour l'utilisateur.
  if (apiErrorCode(error) && response.data.message) return response.data.message;
  return FRIENDLY[response.status] ?? "Une erreur est survenue.";
}

api.interceptors.response.use(
  (r) => r,
  (error: AxiosError) => {
    const sent = error.config?.headers?.get("Authorization");
    if (error.response?.status === 401 && sent) {
      // Un jeton déjà remplacé ne doit pas fermer la session actuelle.
      if (sent === `Bearer ${getSession()?.token}`) {
        window.dispatchEvent(new Event("auth:expired"));
      }
    } else if (!error.config?.skipErrorToast) {
      toast.error(errorMessage(error));
    }
    return Promise.reject(error);
  },
);

/** URL de la photo d'une entité. */
export const buildPhotoUrl = (entity: "medecins" | "hopitals" | "banques", id: number | string) =>
  `${API_BASE_URL}/api/${entity}photo/${id}`;
