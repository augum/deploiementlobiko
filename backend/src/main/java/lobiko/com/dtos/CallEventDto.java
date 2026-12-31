package lobiko.com.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import lobiko.com.enums.CallEndReason;
import lobiko.com.enums.CallEventType;
import lobiko.com.enums.CallType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Événement temps réel. callerId, callerDisplayName, roomName et ringExpiresAt
 * ne sont présents que pour INCOMING_CALL. Ne contient jamais de jeton.
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CallEventDto {
    private CallEventType event;
    private String callReference;
    private Long callerId;
    private String callerDisplayName;
    private CallType callType;
    private String roomName;
    private Instant ringExpiresAt;
    private CallEndReason endReason;
    private Instant timestamp;
}
