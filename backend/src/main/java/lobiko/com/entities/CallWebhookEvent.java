package lobiko.com.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Persistable;

import java.time.Instant;

/** Identifiant d'un webhook LiveKit déjà traité (garantit l'idempotence). */
@Entity
@Table(name = "call_webhook_event", indexes = @Index(name = "idx_call_webhook_received", columnList = "received_at"))
@Getter
@NoArgsConstructor
public class CallWebhookEvent implements Persistable<String> {
    @Id
    @Column(length = 100)
    private String eventId;
    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;
    @Transient
    private boolean stored;

    public CallWebhookEvent(String eventId, Instant receivedAt) {
        this.eventId = eventId;
        this.receivedAt = receivedAt;
    }

    @Override
    public String getId() {
        return eventId;
    }

    /** Un objet neuf est toujours inséré : un doublon viole la clé primaire au lieu d'être fusionné. */
    @Override
    public boolean isNew() {
        return !stored;
    }

    @PostLoad
    @PostPersist
    void markStored() {
        stored = true;
    }
}
