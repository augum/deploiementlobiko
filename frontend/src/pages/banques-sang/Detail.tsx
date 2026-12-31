import { useEffect, useState } from "react";
import { useAuth } from "@/auth/AuthContext";
import { DetailPlaceholder } from "@/components/common/DetailPlaceholder";
import { Link, useParams } from "react-router-dom";
import { ArrowLeft, Save, Mail } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { toast } from "sonner";
import { PageHeader } from "@/components/common/PageHeader";
import { GeoLocationField } from "@/components/common/GeoLocationField";
import { ImageUpload } from "@/components/common/ImageUpload";
import { banqueService } from "@/services/entities";
import { communeOf } from "@/lib/utils";
import { buildPhotoUrl } from "@/services/api";
import type { Banque, WithTel } from "@/types/models";

export function BanqueDetail() {
  const { id } = useParams<{ id: string }>();
  const numId = Number(id);
  const [data, setData] = useState<WithTel<Banque> | null>(null);
  const [failed, setFailed] = useState(false);
  const canEdit = useAuth().can("edit");
  const [saving, setSaving] = useState(false);
  const [reloadKey, setReloadKey] = useState(0);

  useEffect(() => {
    setData(null);
    setFailed(false);
    banqueService
      .get(numId)
      .then(setData)
      .catch(() => setFailed(true));
  }, [numId]);

  const update = (patch: Partial<WithTel<Banque>>) => setData((p) => (p ? { ...p, ...patch } : p));

  const save = async () => {
    if (!data) return;
    if (!data.nom.trim()) return toast.error("Le nom est requis");
    setSaving(true);
    try {
      const updated = await banqueService.update(numId, data);
      setData(updated);
      toast.success("Banque mise à jour");
    } catch {
      /* message affiché par le client API */
    } finally {
      setSaving(false);
    }
  };

  if (!data) {
    return <DetailPlaceholder failed={failed} label="Banque introuvable" backTo="/banques" />;
  }

  return (
    <div>
      <PageHeader
        title={data.nom || "Banque"}
        description="Détails et modification"
        actions={
          <>
            <Button asChild variant="outline">
              <Link to="/banques">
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
        <Card className="lg:col-span-2">
          <CardHeader>
            <CardTitle>Informations</CardTitle>
          </CardHeader>
          <CardContent>
            <fieldset disabled={!canEdit} className="space-y-3">
              <div className="grid gap-3 sm:grid-cols-2">
                <div className="space-y-1.5 sm:col-span-2">
                  <Label>Nom</Label>
                  <Input value={data.nom} onChange={(e) => update({ nom: e.target.value })} />
                </div>
                <div className="space-y-1.5 sm:col-span-2">
                  <Label>Adresse</Label>
                  <Input
                    value={data.adresse || ""}
                    onChange={(e) => update({ adresse: e.target.value })}
                  />
                </div>
                <div className="space-y-1.5 sm:col-span-2">
                  <Label>
                    <Mail className="inline h-3 w-3" /> Email
                  </Label>
                  <Input
                    type="email"
                    value={data.mail || ""}
                    onChange={(e) => update({ mail: e.target.value })}
                  />
                </div>
              </div>
              <GeoLocationField
                latitude={data.latitude}
                longitude={data.longitude}
                localisation={communeOf(data.localisation)}
                onChange={({ latitude, longitude }) => update({ latitude, longitude })}
                autoRequest={false}
                coordinatesLocked={!canEdit}
                localisationLocked
              />
              {canEdit && (
                <p className="text-xs text-muted-foreground">
                  Les champs grisés ne sont pas modifiables après la création.
                </p>
              )}
            </fieldset>
          </CardContent>
        </Card>
        <Card>
          <CardHeader>
            <CardTitle>Image</CardTitle>
          </CardHeader>
          <CardContent>
            <ImageUpload
              photoUrl={`${buildPhotoUrl("banques", numId)}?k=${reloadKey}`}
              entityLabel="la banque"
              readOnly={!canEdit}
              onUpload={async (file, onProgress) => {
                await banqueService.uploadPhoto(numId, file, onProgress);
                setReloadKey((k) => k + 1);
              }}
            />
          </CardContent>
        </Card>
      </div>
    </div>
  );
}
