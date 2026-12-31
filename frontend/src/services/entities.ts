import { api } from "./api";
import type {
  Specialite,
  Hopital,
  Banque,
  Medecin,
  AssociationItem,
  HopitalSpecialite,
  MedecinSpecialite,
  WithTel,
} from "@/types/models";

// SPECIALITES
export const specialiteService = {
  list: () => api.get<Specialite[]>("/api/specialites").then((r) => r.data),
  get: (id: number) => api.get<Specialite>(`/api/specialites/${id}`).then((r) => r.data),
  create: (data: Specialite) => api.post<Specialite>("/api/specialites", data).then((r) => r.data),
  update: (id: number, data: Specialite) =>
    api.put<Specialite>(`/api/specialites/${id}`, data).then((r) => r.data),
};

// Le backend renvoie encore les numéros de téléphone. Ils sont retirés ici, à la
// réception, pour ne jamais atteindre le store ni l'affichage.
function withoutTel<T extends object>(row: WithTel<T>): T {
  const copy = { ...row };
  delete copy.tel;
  return copy;
}

// PUT remplace le numéro par la valeur reçue, même absente : sans nouveau numéro
// saisi, celui déjà enregistré est renvoyé tel quel pour ne pas être effacé.
async function keepTel<T extends object>(data: WithTel<T>, stored: () => Promise<WithTel<T>>) {
  const tel = data.tel?.trim() || (await stored()).tel;
  return { ...data, tel };
}

// Envoi multipart (nom du champ : "file"). L'erreur est affichée par ImageUpload.
const uploadPhoto =
  (path: string) => (id: number, file: File, onProgress?: (p: number) => void) => {
    const form = new FormData();
    form.append("file", file);
    return api.post(`${path}/${id}`, form, {
      headers: { "Content-Type": "multipart/form-data" },
      skipErrorToast: true,
      timeout: 60000,
      onUploadProgress: (e) => {
        if (onProgress && e.total) onProgress(Math.round((e.loaded * 100) / e.total));
      },
    });
  };

function findById<T extends { id?: number }>(rows: T[], id: number, label: string): T {
  const found = rows.find((r) => Number(r.id) === Number(id));
  if (!found) throw new Error(`${label} introuvable`);
  return found;
}

// HOPITAUX
const rawHopital = (id: number) =>
  api.get<WithTel<Hopital>>(`/api/hopitals/${id}`).then((r) => r.data);

export const hopitalService = {
  list: () =>
    api.get<WithTel<Hopital>[]>("/api/hopitals").then((r) => r.data.map(withoutTel<Hopital>)),
  get: (id: number) => rawHopital(id).then(withoutTel<Hopital>),
  create: (data: WithTel<Hopital>) =>
    api.post<WithTel<Hopital>>("/api/hopitals", data).then((r) => withoutTel<Hopital>(r.data)),
  update: async (id: number, data: WithTel<Hopital>) => {
    const body = await keepTel(data, () => rawHopital(id));
    const r = await api.put<WithTel<Hopital>>(`/api/hopitals/${id}`, body);
    return withoutTel<Hopital>(r.data);
  },
  uploadPhoto: uploadPhoto("/api/hopitals"),
};

// BANQUES
// Le backend n'expose pas GET /api/banques/{id} : on passe par la liste.
const rawBanque = (id: number) =>
  api.get<WithTel<Banque>[]>("/api/banques").then((r) => findById(r.data, id, "Banque"));

export const banqueService = {
  list: () =>
    api.get<WithTel<Banque>[]>("/api/banques").then((r) => r.data.map(withoutTel<Banque>)),
  get: (id: number) => rawBanque(id).then(withoutTel<Banque>),
  create: (data: WithTel<Banque>) =>
    api.post<WithTel<Banque>>("/api/banques", data).then((r) => withoutTel<Banque>(r.data)),
  update: async (id: number, data: WithTel<Banque>) => {
    const body = await keepTel(data, () => rawBanque(id));
    const r = await api.put<WithTel<Banque>>(`/api/banques/${id}`, body);
    return withoutTel<Banque>(r.data);
  },
  uploadPhoto: uploadPhoto("/api/banques"),
};

// MEDECINS
// Attention : GET /api/medecins/{id} attend l'id d'une SPÉCIALITÉ et renvoie ses
// médecins. Un médecin précis se lit donc dans la liste.
const rawMedecin = (id: number) =>
  api.get<WithTel<Medecin>[]>("/api/medecins").then((r) => findById(r.data, id, "Médecin"));

export const medecinService = {
  list: () =>
    api.get<WithTel<Medecin>[]>("/api/medecins").then((r) => r.data.map(withoutTel<Medecin>)),
  get: (id: number) => rawMedecin(id).then(withoutTel<Medecin>),
  create: (data: WithTel<Medecin>) =>
    api.post<WithTel<Medecin>>("/api/medecins", data).then((r) => withoutTel<Medecin>(r.data)),
  update: async (id: number, data: WithTel<Medecin>) => {
    const body = await keepTel(data, () => rawMedecin(id));
    const r = await api.put<WithTel<Medecin>>(`/api/medecins/${id}`, body);
    return withoutTel<Medecin>(r.data);
  },
  uploadPhoto: uploadPhoto("/api/medecins"),
};

// ASSOCIATIONS
// POST renvoie l'association sans ses objets liés (null) : recharger la liste après création.
const cleanMedecinSpecialite = (r: MedecinSpecialite): MedecinSpecialite => ({
  ...r,
  medecin: r.medecin && withoutTel(r.medecin),
});
const cleanHopitalSpecialite = (r: HopitalSpecialite): HopitalSpecialite => ({
  ...r,
  hopital: r.hopital && withoutTel(r.hopital),
});

export const medecinSpecialiteService = {
  list: () =>
    api
      .get<MedecinSpecialite[]>("/api/medecinspecialites")
      .then((r) => r.data.map(cleanMedecinSpecialite)),
  create: (data: Required<Pick<AssociationItem, "idMedecin" | "idSpecialite">>) =>
    api.post("/api/medecinspecialites", data).then(() => undefined),
};

export const hopitalSpecialiteService = {
  list: () =>
    api
      .get<HopitalSpecialite[]>("/api/hopitalspecialites")
      .then((r) => r.data.map(cleanHopitalSpecialite)),
  create: (data: Required<Pick<AssociationItem, "idHopital" | "idSpecialite">>) =>
    api.post("/api/hopitalspecialites", data).then(() => undefined),
};
