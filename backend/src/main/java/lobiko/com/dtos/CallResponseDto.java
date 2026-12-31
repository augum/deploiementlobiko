package lobiko.com.dtos;

import lobiko.com.enums.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/** Détails d'un appel, du point de vue de l'utilisateur connecté. Ne contient jamais de jeton. */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class CallResponseDto {
    private String callReference;
    private CallType callType;
    private CallStatus callStatus;
    private CallDirection direction;
    /** L'autre participant. */
    private Long peerId;
    private String peerDisplayName;
    /** Fiche de l'annuaire appelée ; null pour un appel direct entre utilisateurs. */
    private CallContactType contactType;
    private Long contactId;
    private Instant initiatedAt;
    private Instant acceptedAt;
    private Instant startedAt;
    private Instant endedAt;
    private Long durationSeconds;
    private CallEndReason endReason;
}
