package lobiko.com.services;

import io.livekit.server.WebhookReceiver;
import livekit.LivekitWebhook;
import lobiko.com.config.ConditionalOnCalls;
import lobiko.com.entities.Call;
import lobiko.com.entities.CallWebhookEvent;
import lobiko.com.enums.*;
import lobiko.com.exceptions.CallErrorCode;
import lobiko.com.exceptions.CallException;
import lobiko.com.repositories.CallRepository;
import lobiko.com.repositories.CallWebhookEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Clock;

/** Met à jour les appels d'après les événements signés de LiveKit. */
@Slf4j
@Service
@ConditionalOnCalls
@RequiredArgsConstructor
public class CallWebhookService {
    private static final Runnable NOTHING = () -> { };

    private final WebhookReceiver receiver;
    private final CallRepository calls;
    private final CallWebhookEventRepository events;
    private final CallLifecycleService lifecycle;
    private final CallNotificationService notifications;
    private final Clock clock;

    public void receive(String body, String authorization) {
        if (authorization == null || authorization.isBlank()) {
            throw new CallException(CallErrorCode.INVALID_WEBHOOK_SIGNATURE);
        }
        LivekitWebhook.WebhookEvent event;
        try {
            event = receiver.receive(body, authorization); // vérifie la signature et l'empreinte du corps
        } catch (Exception e) {
            throw new CallException(CallErrorCode.INVALID_WEBHOOK_SIGNATURE, e);
        }
        process(event);
    }

    /** L'id de l'événement est enregistré dans la même transaction que ses effets : une erreur permet un nouvel essai. */
    void process(LivekitWebhook.WebhookEvent event) {
        if (event.getId().isEmpty() || events.existsById(event.getId())) {
            return;
        }
        Runnable afterCommit;
        try {
            afterCommit = lifecycle.inTransaction(() -> {
                events.saveAndFlush(new CallWebhookEvent(event.getId(), clock.instant()));
                return calls.lockByRoom(event.getRoom().getName())
                        .map(call -> apply(event, call))
                        .orElse(NOTHING);
            });
        } catch (DataIntegrityViolationException e) {
            if (events.existsById(event.getId())) {
                return; // doublon traité au même instant par une autre requête
            }
            throw e;
        }
        afterCommit.run();
    }

    private Runnable apply(LivekitWebhook.WebhookEvent event, Call call) {
        Runnable effects = switch (event.getEvent()) {
            case "participant_joined" -> joined(event, call);
            case "participant_left", "participant_connection_aborted" -> left(event, call);
            case "room_finished" -> roomFinished(call);
            default -> NOTHING; // room_started, track_published... : rien à enregistrer
        };
        calls.save(call);
        return effects;
    }

    private Runnable joined(LivekitWebhook.WebhookEvent event, Call call) {
        if (call.getCallStatus().isTerminal()) {
            return () -> lifecycle.closeRoom(call); // arrivé après la fin de l'appel
        }
        ParticipantRole role = ParticipantRole.fromIdentity(event.getParticipant().getIdentity());
        if (role == null) {
            return NOTHING;
        }
        call.markJoined(role, event.getParticipant().getSid());
        if (call.getCallStatus() == CallStatus.ACCEPTED && call.bothConnected()) {
            call.advance(CallStatus.IN_PROGRESS, clock.instant());
        }
        return notifyPeer(call, role, CallEventType.PARTICIPANT_JOINED);
    }

    /** L'appel n'est pas terminé tout de suite : le participant a un délai pour se reconnecter. */
    private Runnable left(LivekitWebhook.WebhookEvent event, Call call) {
        ParticipantRole role = ParticipantRole.fromIdentity(event.getParticipant().getIdentity());
        if (call.getCallStatus().isTerminal() || role == null
                || !call.markLeft(role, event.getParticipant().getSid(), clock.instant())) {
            return NOTHING;
        }
        return notifyPeer(call, role, CallEventType.PARTICIPANT_LEFT);
    }

    private Runnable roomFinished(Call call) {
        call.setRoomClosed(true);
        if (call.getCallStatus().isTerminal()) {
            return NOTHING;
        }
        lifecycle.finishInvoluntarily(call, CallEndReason.ROOM_FINISHED);
        return () -> lifecycle.afterFinish(call, null);
    }

    private Runnable notifyPeer(Call call, ParticipantRole role, CallEventType type) {
        if (call.getCallStatus() != CallStatus.ACCEPTED && call.getCallStatus() != CallStatus.IN_PROGRESS) {
            return NOTHING;
        }
        return () -> notifications.participant(call, call.otherThan(role), type);
    }
}
