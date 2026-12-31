import { Phone, Video } from "lucide-react";
import { Button } from "@/components/ui/button";
import { useCalls } from "../CallContext";

interface CallButtonsProps {
  /** Id d'un UTILISATEUR. Un id de médecin désignerait une autre personne. */
  userId: number;
  name: string;
}

export function CallButtons({ userId, name }: CallButtonsProps) {
  const { call, startCall, availability } = useCalls();
  const busy = !!call && call.phase !== "ended";
  const disabled = busy || !availability?.available;
  const reason = availability?.message;
  return (
    <>
      <Button
        size="sm"
        variant="outline"
        disabled={disabled}
        aria-label={`Appel audio : ${name}`}
        title={reason ?? "Appel audio"}
        onClick={() => startCall(userId, name, "AUDIO")}
      >
        <Phone className="h-3.5 w-3.5" />
      </Button>
      <Button
        size="sm"
        variant="outline"
        disabled={disabled}
        aria-label={`Appel vidéo : ${name}`}
        title={reason ?? "Appel vidéo"}
        onClick={() => startCall(userId, name, "VIDEO")}
      >
        <Video className="h-3.5 w-3.5" />
      </Button>
    </>
  );
}
