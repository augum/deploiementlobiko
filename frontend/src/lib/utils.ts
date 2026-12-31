import { clsx, type ClassValue } from "clsx";
import { twMerge } from "tailwind-merge";

export function cn(...inputs: ClassValue[]) {
  return twMerge(clsx(inputs));
}

/**
 * L'envoi d'une photo remplaçait autrefois "localisation" par le nom du fichier : des
 * fiches existantes en gardent la trace. Cette valeur technique n'est pas une commune et ne doit pas être affichée.
 */
export function communeOf(localisation?: string | null): string {
  return localisation && !/^(hopital|banque)\d+\.jpeg$/.test(localisation) ? localisation : "";
}
