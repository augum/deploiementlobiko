import { api } from "@/services/api";

// Requête : { id, nom, postnom, prenom, login, password, id_role }
// Réponse : mêmes champs + "role" { id, libelle }. Un ancien backend y joignait le
// mot de passe : il est retiré ici par précaution.
export interface Utilisateur {
  id?: number;
  nom: string;
  postnom?: string;
  prenom?: string;
  login: string;
  id_role?: number;
  role?: { id?: number; libelle?: string } | null;
}

export type UtilisateurPayload = Omit<Utilisateur, "role"> & { password?: string };

function clean(row: UtilisateurPayload & Utilisateur): Utilisateur {
  const copy = { ...row };
  delete copy.password;
  return copy;
}

export const utilisateurService = {
  list: () => api.get<Utilisateur[]>("/api/utilisateurs").then((r) => r.data.map(clean)),
  get: (id: number) => api.get<Utilisateur>(`/api/utilisateurs/${id}`).then((r) => clean(r.data)),
  create: (data: UtilisateurPayload) =>
    api.post<Utilisateur>("/api/utilisateurs", data).then((r) => clean(r.data)),
  update: (id: number, data: UtilisateurPayload) =>
    api.put<Utilisateur>(`/api/utilisateurs/${id}`, data).then((r) => clean(r.data)),
};
