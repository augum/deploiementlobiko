package lobiko.com.services;

import lobiko.com.config.CallProperties;
import lobiko.com.config.ConditionalOnCalls;
import lobiko.com.entities.Call;
import lobiko.com.enums.CallEndReason;
import lobiko.com.enums.CallStatus;
import lobiko.com.enums.ParticipantRole;
import lobiko.com.repositories.CallRepository;
import lobiko.com.repositories.CallWebhookEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Délais et nettoyage. Sans risque avec plusieurs instances : chaque appel est
 * reverrouillé et sa condition revérifiée avant modification, donc une seule
 * instance effectue la transition et envoie la notification.
 */
@Slf4j
@Service
@ConditionalOnCalls
@RequiredArgsConstructor
public class CallMaintenanceService {
    private static final Set<CallStatus> CONNECTED = Set.of(CallStatus.ACCEPTED, CallStatus.IN_PROGRESS);

    private final CallRepository calls;
    private final CallWebhookEventRepository events;
    private final CallLifecycleService lifecycle;
    private final LiveKitService liveKit;
    private final CallProperties properties;
    private final Clock clock;

    /** Uniquement de la base de données : ne dépend jamais de la disponibilité de LiveKit pour décider. */
    @Scheduled(fixedDelayString = "${lobiko.calls.sweep-interval-ms:5000}",
            initialDelayString = "${lobiko.calls.sweep-interval-ms:5000}")
    public void expireCalls() {
        Instant now = clock.instant();

        Instant ringLimit = now.minus(properties.ringTimeout());
        for (String ref : calls.ringingBefore(CallStatus.RINGING, ringLimit)) {
            update(ref, c -> c.getCallStatus() == CallStatus.RINGING,
                    c -> c.finish(CallStatus.MISSED, CallEndReason.NO_ANSWER, now));
        }
        // Instance arrêtée entre la création de l'appel et la sonnerie
        for (String ref : calls.initiatedBefore(CallStatus.INITIATED, ringLimit)) {
            update(ref, c -> c.getCallStatus() == CallStatus.INITIATED,
                    c -> c.finish(CallStatus.FAILED, CallEndReason.SERVER_ERROR, now));
        }
        Instant graceLimit = now.minusSeconds(properties.reconnectGraceSeconds());
        for (String ref : calls.abandonedBefore(CONNECTED, graceLimit)) {
            update(ref, c -> c.firstLeftAt() != null && c.firstLeftAt().isBefore(graceLimit),
                    c -> lifecycle.finishInvoluntarily(c, CallEndReason.PARTICIPANT_LEFT));
        }
        Instant durationLimit = now.minusSeconds(properties.maxDurationSeconds());
        for (CallStatus status : CONNECTED) {
            for (String ref : calls.acceptedBefore(status, durationLimit)) {
                update(ref, c -> true, c -> lifecycle.finishInvoluntarily(c, CallEndReason.MAX_DURATION));
            }
        }
    }

    /** Compare avec l'état réel de LiveKit pour rattraper un webhook perdu. */
    @Scheduled(fixedDelayString = "${lobiko.calls.reconcile-interval-ms:20000}",
            initialDelayString = "${lobiko.calls.reconcile-interval-ms:20000}")
    public void reconcileWithLiveKit() {
        try {
            checkConnections();
            checkRooms();
            closeRemainingRooms();
        } catch (RuntimeException e) {
            log.warn("Rapprochement avec LiveKit interrompu, nouvel essai planifié : {}", e.getMessage());
        }
    }

    @Scheduled(cron = "0 15 3 * * *")
    public void purgeWebhookEvents() {
        Instant limit = clock.instant().minus(Duration.ofDays(7));
        lifecycle.inTransaction(() -> events.deleteByReceivedAtBefore(limit));
    }

    private void checkConnections() {
        Instant now = clock.instant();
        Instant limit = now.minusSeconds(properties.connectTimeoutSeconds());
        for (String ref : calls.acceptedBefore(CallStatus.ACCEPTED, limit)) {
            Call call = calls.findByCallReference(ref).orElseThrow();
            boolean connected = liveKit.connectedParticipants(call.getLivekitRoomName()).size()
                    == ParticipantRole.values().length;
            update(ref, c -> c.getCallStatus() == CallStatus.ACCEPTED, c -> {
                if (connected) {
                    c.advance(CallStatus.IN_PROGRESS, now);
                } else {
                    c.finish(CallStatus.FAILED, CallEndReason.CONNECTION_FAILED, now);
                }
            });
        }
    }

    private void checkRooms() {
        List<Call> inProgress = calls.findByCallStatus(CallStatus.IN_PROGRESS);
        if (inProgress.isEmpty()) {
            return;
        }
        Set<String> rooms = liveKit.existingRooms(inProgress.stream().map(Call::getLivekitRoomName).toList());
        for (Call call : inProgress) {
            if (!rooms.contains(call.getLivekitRoomName())) {
                update(call.getCallReference(), c -> c.getCallStatus() == CallStatus.IN_PROGRESS,
                        c -> lifecycle.finishInvoluntarily(c, CallEndReason.ROOM_FINISHED));
            }
        }
    }

    private void closeRemainingRooms() {
        for (Call call : calls.findRoomsToClose(CallStatus.ACTIVE, PageRequest.of(0, 50))) {
            if (!lifecycle.closeRoom(call)) {
                return; // LiveKit injoignable : inutile d'attendre le délai de chaque salle
            }
        }
    }

    /** Une erreur sur un appel ne doit pas bloquer les suivants. */
    private void update(String reference, Predicate<Call> condition,
                        Consumer<Call> change) {
        try {
            lifecycle.updateIf(reference, condition, change);
        } catch (RuntimeException e) {
            log.error("Mise à jour impossible de l'appel {}", reference, e);
        }
    }
}
