import { MapPin, Loader2, RefreshCw, AlertCircle } from "lucide-react";
import { useEffect } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { useGeolocation } from "@/hooks/useGeolocation";

interface GeoLocationFieldProps {
  latitude?: number;
  longitude?: number;
  localisation?: string;
  onChange: (v: { latitude?: number; longitude?: number; localisation?: string }) => void;
  /** Demande la position dès l'affichage (création) ; sinon seulement sur clic. */
  autoRequest?: boolean;
  /** Champs que le backend n'enregistre pas en modification. */
  coordinatesLocked?: boolean;
  localisationLocked?: boolean;
}

export function GeoLocationField({
  latitude,
  longitude,
  localisation,
  onChange,
  autoRequest = true,
  coordinatesLocked = false,
  localisationLocked = false,
}: GeoLocationFieldProps) {
  const geo = useGeolocation(autoRequest);

  useEffect(() => {
    if (geo.status === "granted" && geo.latitude != null && geo.longitude != null) {
      // En création : ne remplit que les champs vides. En modification, la position
      // n'est lue que sur demande explicite et remplace donc les coordonnées.
      onChange({
        latitude: autoRequest ? (latitude ?? geo.latitude) : geo.latitude,
        longitude: autoRequest ? (longitude ?? geo.longitude) : geo.longitude,
        localisation: localisationLocked ? localisation : localisation || geo.commune || "",
      });
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [geo.status, geo.latitude, geo.longitude, geo.commune]);

  return (
    <div className="rounded-lg border bg-muted/20 p-4 space-y-3">
      <div className="flex items-center justify-between">
        <div className="flex items-center gap-2 text-sm font-medium">
          <MapPin className="h-4 w-4 text-primary" />
          Géolocalisation
        </div>
        {!coordinatesLocked && (
          <Button
            type="button"
            size="sm"
            variant="ghost"
            onClick={geo.request}
            disabled={geo.status === "requesting"}
          >
            {geo.status === "requesting" ? (
              <Loader2 className="h-4 w-4 animate-spin" />
            ) : (
              <RefreshCw className="h-4 w-4" />
            )}
            {autoRequest ? "Actualiser" : "Utiliser ma position"}
          </Button>
        )}
      </div>
      {geo.status === "denied" && (
        <div className="flex items-start gap-2 rounded-md bg-warning/10 p-2 text-xs text-warning-foreground">
          <AlertCircle className="h-4 w-4 mt-0.5 text-warning" />
          <span>
            Position indisponible ou autorisation refusée. Saisissez les valeurs manuellement.
          </span>
        </div>
      )}
      <div className="grid gap-3 sm:grid-cols-3">
        <div className="space-y-1.5">
          <Label className="text-xs">Latitude</Label>
          <Input
            type="number"
            step="any"
            disabled={coordinatesLocked}
            value={latitude ?? ""}
            onChange={(e) =>
              onChange({
                latitude: e.target.value ? Number(e.target.value) : undefined,
                longitude,
                localisation,
              })
            }
          />
        </div>
        <div className="space-y-1.5">
          <Label className="text-xs">Longitude</Label>
          <Input
            type="number"
            step="any"
            disabled={coordinatesLocked}
            value={longitude ?? ""}
            onChange={(e) =>
              onChange({
                latitude,
                longitude: e.target.value ? Number(e.target.value) : undefined,
                localisation,
              })
            }
          />
        </div>
        <div className="space-y-1.5">
          <Label className="text-xs">Commune / Localisation</Label>
          <Input
            disabled={localisationLocked}
            value={localisation ?? ""}
            onChange={(e) => onChange({ latitude, longitude, localisation: e.target.value })}
            placeholder="Ex: Limete"
          />
        </div>
      </div>
    </div>
  );
}
