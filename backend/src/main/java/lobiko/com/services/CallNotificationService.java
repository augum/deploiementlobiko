package lobiko.com.services;

import lobiko.com.config.ConditionalOnCalls;
import lobiko.com.config.WebSocketConfig;
import lobiko.com.dtos.CallEventDto;
import lobiko.com.entities.Call;
import lobiko.com.enums.CallEventType;
import lobiko.com.enums.CallStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.task.TaskExecutor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;

/**
 * Prévient les participants. À appeler après la validation de la transaction ;
 * un échec d'envoi n'interrompt jamais l'appel.
 */
@Slf4j
@Service
@ConditionalOnCalls
@RequiredArgsConstructor
public class CallNotificationService {
    private final SimpMessagingTemplate messaging;
    private final PushService push;
    private final TaskExecutor pushExecutor;
    private final Clock clock;

    public void incoming(Call call, String callerDisplayName, Instant ringExpiresAt) {
        CallEventDto event = base(call, CallEventType.INCOMING_CALL)
                .callerId(call.getCallerId())
                .callerDisplayName(callerDisplayName)
                .roomName(call.getLivekitRoomName())
                .ringExpiresAt(ringExpiresAt)
                .build();
        sendSocket(call.getReceiverId(), event);
        sendPush(call.getReceiverId(), event);
    }

    /** Prévient l'appelant, et les autres appareils du destinataire pour qu'ils cessent de sonner. */
    public void accepted(Call call) {
        toBoth(call, base(call, CallEventType.CALL_ACCEPTED).build());
        sendPush(call.getReceiverId(), base(call, CallEventType.CALL_ACCEPTED).build());
    }

    public void finished(Call call) {
        if (call.getRingingAt() == null) {
            return; // le destinataire n'a jamais été prévenu, l'appelant reçoit l'erreur HTTP
        }
        CallEventDto event = base(call, eventFor(call.getCallStatus())).endReason(call.getEndReason()).build();
        toBoth(call, event);
        if (call.getAcceptedAt() == null) {
            sendPush(call.getReceiverId(), event); // arrête la sonnerie en arrière-plan
        }
    }

    public void participant(Call call, Long recipientId, CallEventType type) {
        sendSocket(recipientId, base(call, type).build());
    }

    private static CallEventType eventFor(CallStatus status) {
        return switch (status) {
            case REJECTED -> CallEventType.CALL_REJECTED;
            case CANCELLED -> CallEventType.CALL_CANCELLED;
            case MISSED -> CallEventType.CALL_MISSED;
            default -> CallEventType.CALL_ENDED;
        };
    }

    private CallEventDto.CallEventDtoBuilder base(Call call, CallEventType type) {
        return CallEventDto.builder()
                .event(type)
                .callReference(call.getCallReference())
                .callType(call.getCallType())
                .timestamp(clock.instant());
    }

    private void toBoth(Call call, CallEventDto event) {
        sendSocket(call.getCallerId(), event);
        sendSocket(call.getReceiverId(), event);
    }

    private void sendSocket(Long userId, CallEventDto event) {
        try {
            messaging.convertAndSendToUser(userId.toString(), WebSocketConfig.QUEUE, event);
        } catch (RuntimeException e) {
            log.warn("Événement {} non envoyé (appel {}) : {}", event.getEvent(), event.getCallReference(), e.toString());
        }
    }

    private void sendPush(Long userId, CallEventDto event) {
        pushExecutor.execute(() -> push.send(userId, event));
    }
}
