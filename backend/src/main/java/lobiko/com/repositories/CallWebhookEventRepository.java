package lobiko.com.repositories;

import lobiko.com.entities.CallWebhookEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;

public interface CallWebhookEventRepository extends JpaRepository<CallWebhookEvent, String> {
    long deleteByReceivedAtBefore(Instant limit);
}
