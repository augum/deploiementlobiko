package lobiko.com.services;

import lobiko.com.dtos.CallAvailabilityDto;
import lobiko.com.exceptions.CallErrorCode;
import lobiko.com.exceptions.CallException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Set;

/** Disponibilité réelle des appels : module activé, et serveur LiveKit qui accepte notre clé. */
@Slf4j
@Service
@RequiredArgsConstructor
public class CallAvailabilityService {
    /** Une seule requête vers LiveKit par période, quel que soit le nombre d'utilisateurs connectés. */
    private static final long CACHE_NANOS = Duration.ofSeconds(10).toNanos();
    private static final Set<String> PROBE = Set.of("lobiko-disponibilite");

    /** Absent quand les appels sont désactivés. */
    private final ObjectProvider<LiveKitService> liveKit;
    private CallAvailabilityDto last;
    private long checkedAt;

    public synchronized CallAvailabilityDto current() {
        if (last == null || System.nanoTime() - checkedAt > CACHE_NANOS) {
            last = check();
            checkedAt = System.nanoTime();
        }
        return last;
    }

    private CallAvailabilityDto check() {
        LiveKitService service = liveKit.getIfAvailable();
        if (service == null) {
            return CallAvailabilityDto.unavailable(CallErrorCode.CALLS_DISABLED);
        }
        try {
            service.existingRooms(PROBE); // requête authentifiée : vérifie aussi la clé et le secret
            return CallAvailabilityDto.AVAILABLE;
        } catch (CallException e) {
            log.warn("LiveKit injoignable ou clé refusée : {}", e.getCause() == null ? e.getMessage() : e.getCause().getMessage());
            return CallAvailabilityDto.unavailable(CallErrorCode.LIVEKIT_UNAVAILABLE);
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void logAtStartup() {
        CallAvailabilityDto now = current();
        if (now.available()) {
            log.info("Appels activés, LiveKit répond");
        } else if (CallErrorCode.CALLS_DISABLED.name().equals(now.code())) {
            log.info("Appels désactivés : définir CALLS_ENABLED=true, JWT_SECRET, LIVEKIT_URL, LIVEKIT_API_KEY et LIVEKIT_API_SECRET");
        } else {
            log.warn("Appels activés mais impossibles : vérifier que LiveKit est démarré, LIVEKIT_API_URL, LIVEKIT_API_KEY et LIVEKIT_API_SECRET");
        }
    }
}
