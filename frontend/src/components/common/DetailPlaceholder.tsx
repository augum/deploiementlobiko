import { Link } from "react-router-dom";
import { ArrowLeft } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Skeleton } from "@/components/ui/skeleton";

interface DetailPlaceholderProps {
  failed: boolean;
  label: string;
  backTo: string;
}

/** Fiche en cours de chargement, ou impossible à charger. */
export function DetailPlaceholder({ failed, label, backTo }: DetailPlaceholderProps) {
  if (failed)
    return (
      <div className="flex flex-col items-center gap-3 py-20 text-center">
        <h1 className="text-xl font-bold">{label}</h1>
        <p className="text-sm text-muted-foreground">
          Cette fiche n'existe pas ou n'a pas pu être chargée.
        </p>
        <Button asChild variant="outline">
          <Link to={backTo}>
            <ArrowLeft className="h-4 w-4" /> Retour à la liste
          </Link>
        </Button>
      </div>
    );
  return (
    <div className="space-y-4">
      <Skeleton className="h-8 w-64" />
      <Skeleton className="h-64 w-full" />
    </div>
  );
}
