package lobiko.com.dtos;

import lobiko.com.enums.CallStatus;
import lobiko.com.enums.CallType;
import lombok.*;

import java.time.Instant;

/** Accès à la salle LiveKit, renvoyé uniquement au participant concerné. */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class CallTokenResponseDto {
    private String callReference;
    private CallType callType;
    private CallStatus callStatus;
    private String roomName;
    private String livekitUrl;
    @ToString.Exclude
    private String token;
    private Instant tokenExpiresAt;
    /** Fin de la sonnerie ; null une fois l'appel accepté. */
    private Instant ringExpiresAt;
}
