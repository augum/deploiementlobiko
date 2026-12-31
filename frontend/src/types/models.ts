export interface Specialite {
  id?: number;
  nom: string;
}

/**
 * Le numéro de téléphone n'est jamais conservé ni affiché : il n'apparaît que dans
 * les données échangées avec l'API (création, remplacement).
 */
export type WithTel<T> = T & { tel?: string | null };

export interface Hopital {
  id?: number;
  nom: string;
  longitude?: number;
  latitude?: number;
  adresse?: string;
  mail?: string;
  localisation?: string;
  description?: string;
}

export interface Banque {
  id?: number;
  nom: string;
  longitude?: number;
  latitude?: number;
  adresse?: string;
  mail?: string;
  localisation?: string;
}

export interface Medecin {
  id?: number;
  nom: string;
  prenom?: string;
  hopital?: string;
  photo?: string;
  cnom?: string;
  specialite?: string;
  description?: string;
  idSpecialite?: number;
}

export interface AssociationItem {
  id?: number;
  idMedecin?: number;
  idHopital?: number;
  idSpecialite?: number;
}

// HopitalSpecialiteResponseDto ne contient pas d'id.
export interface HopitalSpecialite {
  hopital: { id?: number; nom: string } | null;
  specialisation: Specialite | null;
}

export interface MedecinSpecialite {
  id?: number;
  medecin: { id?: number; nom: string; prenom?: string } | null;
  specialisation: Specialite | null;
}
