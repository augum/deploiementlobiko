import { useEffect, useState } from "react";
import { useAuth } from "@/auth/AuthContext";
import { DetailPlaceholder } from "@/components/common/DetailPlaceholder";
import { Link, useParams } from "react-router-dom";
import { ArrowLeft, Save } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Textarea } from "@/components/ui/textarea";
import { Badge } from "@/components/ui/badge";
import { toast } from "sonner";
import { PageHeader } from "@/components/common/PageHeader";
import { ImageUpload } from "@/components/common/ImageUpload";
import { medecinService } from "@/services/entities";
import { buildPhotoUrl } from "@/services/api";
import type { Medecin, WithTel } from "@/types/models";

export function MedecinDetail() {
  const { id } = useParams<{ id: string }>();
  const numId = Number(id);
  const [data, setData] = useState<WithTel<Medecin> | null>(null);
  const [failed, setFailed] = useState(false);
  const canEdit = useAuth().can("edit");
  const [saving, setSaving] = useState(false);
  const [reloadKey, setReloadKey] = useState(0);

  useEffect(() => {
    setData(null);
    setFailed(false);
    medecinService
      .get(numId)
      .then(setData)
      .catch(() => setFailed(true));
  }, [numId]);

  const update = (patch: Partial<WithTel<Medecin>>) => setData((p) => (p ? { ...p, ...patch } : p));

  const save = async () => {
    if (!data) return;
    setSaving(true);
    try {
      const updated = await medecinService.update(numId, data);
      setData(updated);
      toast.success("Médecin mis à jour");
    } catch {
      /* message affiché par le client API */
    } finally {
      setSaving(false);
    }
  };

  if (!data) {
    return <DetailPlaceholder failed={failed} label="Médecin introuvable" backTo="/medecins" />;
  }

  return (
    <div>
      <PageHeader
        title={`${data.prenom || ""} ${data.nom}`.trim()}
        description={data.specialite ? `Spécialité — ${data.specialite}` : "Fiche médecin"}
        actions={
          <>
            <Button asChild variant="outline">
              <Link to="/medecins">
                <ArrowLeft className="h-4 w-4" /> Retour
              </Link>
            </Button>
            {canEdit && (
              <Button onClick={save} disabled={saving}>
                <Save className="h-4 w-4" /> Enregistrer
              </Button>
            )}
          </>
        }
      />
      <div className="grid gap-6 lg:grid-cols-3">
        <Card>
          <CardHeader>
            <CardTitle>Photo</CardTitle>
          </CardHeader>
          <CardContent>
            <ImageUpload
              photoUrl={`${buildPhotoUrl("medecins", numId)}?k=${reloadKey}`}
              entityLabel="médecin"
              readOnly={!canEdit}
              onUpload={async (file, onProgress) => {
                await medecinService.uploadPhoto(numId, file, onProgress);
                setReloadKey((k) => k + 1);
              }}
            />
          </CardContent>
        </Card>
        <Card className="lg:col-span-2">
          <CardHeader className="flex flex-row items-center justify-between">
            <CardTitle>Informations</CardTitle>
            {data.cnom && <Badge variant="secondary">CNOM: {data.cnom}</Badge>}
          </CardHeader>
          <CardContent>
            <fieldset disabled={!canEdit} className="space-y-3">
              <div className="grid gap-3 sm:grid-cols-2">
                <div className="space-y-1.5">
                  <Label>Nom</Label>
                  <Input value={data.nom} onChange={(e) => update({ nom: e.target.value })} />
                </div>
                <div className="space-y-1.5">
                  <Label>Prénom</Label>
                  <Input
                    value={data.prenom || ""}
                    onChange={(e) => update({ prenom: e.target.value })}
                  />
                </div>
                {canEdit && (
                  <div className="space-y-1.5">
                    <Label htmlFor="tel">Nouveau téléphone</Label>
                    <Input
                      id="tel"
                      type="tel"
                      autoComplete="off"
                      placeholder="Laisser vide pour conserver le numéro"
                      value={data.tel || ""}
                      onChange={(e) => update({ tel: e.target.value })}
                    />
                  </div>
                )}
                <div className="space-y-1.5">
                  <Label>Hôpital</Label>
                  <Input disabled value={data.hopital || ""} />
                </div>
                <div className="space-y-1.5">
                  <Label>Spécialité</Label>
                  <Input disabled value={data.specialite || ""} />
                </div>
                <div className="space-y-1.5">
                  <Label>CNOM</Label>
                  <Input
                    value={data.cnom || ""}
                    onChange={(e) => update({ cnom: e.target.value })}
                  />
                </div>
                <div className="space-y-1.5 sm:col-span-2">
                  <Label>Description</Label>
                  <Textarea
                    rows={4}
                    value={data.description || ""}
                    onChange={(e) => update({ description: e.target.value })}
                  />
                </div>
              </div>
              {canEdit && (
                <p className="text-xs text-muted-foreground">
                  Les champs grisés ne sont pas modifiables après la création.
                </p>
              )}
            </fieldset>
          </CardContent>
        </Card>
      </div>
    </div>
  );
}
