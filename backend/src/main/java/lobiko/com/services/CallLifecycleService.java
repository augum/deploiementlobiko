package lobiko.com.services;

import lobiko.com.config.ConditionalOnCalls;
import lobiko.com.entities.Call;
import lobiko.com.enums.CallEndReason;
import lobiko.com.enums.CallStatus;
import lobiko.com.repositories.CallRepository;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Règles communes à toutes les fins d'appel (utilisateur, webhook, tâche planifiée) :
 * verrou de ligne, transition vérifiée, puis notification et fermeture de la salle
 * hors transaction.
 */
@Slf4j
@Service
@ConditionalOnCalls
public class CallLifecycleService {
    /** Journal d'audit : références et ids uniquement, jamais de nom ni de jeton. */
    private static final Logger AUDIT = LoggerFactory.getLogger("AUDIT_CALLS");

    private final CallRepository calls;
    private final LiveKitService liveKit;
    private final CallNotificationService notifications;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public CallLifecycleService(CallRepository calls, LiveKitService liveKit, CallNotificationService notifications,
                                Clock clock, PlatformTransactionManager transactionManager) {
        this.calls = calls;
        this.liveKit = liveKit;
        this.notifications = notifications;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
        // Après l'attente d'un verrou, on doit lire l'état validé par l'autre transaction.
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public <T> T inTransaction(Supplier<T> work) {
        return transaction.execute(status -> work.get());
    }

    /**
     * Modifie l'appel sous verrou si la condition est toujours vraie, puis exécute les
     * effets d'une éventuelle fin d'appel.
     *
     * @return l'appel modifié, ou vide si une autre instance a été plus rapide
     */
    public Optional<Call> updateIf(String reference, Predicate<Call> condition, Consumer<Call> change) {
        Optional<Call> updated = inTransaction(() -> calls.lockByReference(reference)
                .filter(call -> !call.getCallStatus().isTerminal())
                .filter(condition)
                .map(call -> {
                    change.accept(call);
                    return calls.save(call);
                }));
        updated.filter(call -> call.getCallStatus().isTerminal()).ifPresent(call -> afterFinish(call, null));
        return updated;
    }

    /** Fin subie (départ, panne, délai) : COMPLETED si la conversation avait commencé, FAILED sinon. */
    public void finishInvoluntarily(Call call, CallEndReason reason) {
        Instant left = call.firstLeftAt();
        boolean started = call.getStartedAt() != null;
        Instant end = started && left != null && left.isAfter(call.getStartedAt()) ? left : clock.instant();
        call.finish(started ? CallStatus.COMPLETED : CallStatus.FAILED, reason, end);
    }

    /** @param actorId utilisateur à l'origine de la fin, ou null si elle est automatique */
    public void afterFinish(Call call, Long actorId) {
        audit(call.getCallStatus().name() + "/" + call.getEndReason(), call, actorId);
        notifications.finished(call);
        if (!call.isRoomClosed()) {
            closeRoom(call);
        }
    }

    /** @return faux si LiveKit est injoignable ; la tâche planifiée réessaiera */
    public boolean closeRoom(Call call) {
        try {
            liveKit.deleteRoom(call.getLivekitRoomName());
        } catch (RuntimeException e) {
            log.warn("Salle de l'appel {} non fermée, nouvel essai planifié : {}", call.getCallReference(), e.getMessage());
            return false;
        }
        inTransaction(() -> {
            calls.markRoomClosed(call.getId());
            return null;
        });
        return true;
    }

    public void audit(String action, Call call, Long actorId) {
        AUDIT.info("action={} call={} caller={} receiver={} type={} actor={}", action, call.getCallReference(),
                call.getCallerId(), call.getReceiverId(), call.getCallType(), actorId == null ? "system" : actorId);
    }
}
