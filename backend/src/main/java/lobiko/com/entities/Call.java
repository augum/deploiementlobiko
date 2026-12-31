package lobiko.com.entities;

import jakarta.persistence.*;
import lobiko.com.enums.CallContactType;
import lobiko.com.enums.CallEndReason;
import lobiko.com.enums.CallStatus;
import lobiko.com.enums.CallType;
import lobiko.com.enums.ParticipantRole;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Duration;
import java.time.Instant;

/**
 * Appel entre deux utilisateurs. Ne contient ni numéro de téléphone, ni jeton,
 * ni contenu audio/vidéo. La table s'appelle call_session car CALL est un mot
 * réservé de MySQL.
 */
@Entity
@Table(name = "call_session", indexes = {
        @Index(name = "idx_call_caller", columnList = "caller_id, initiated_at"),
        @Index(name = "idx_call_receiver", columnList = "receiver_id, initiated_at"),
        @Index(name = "idx_call_status", columnList = "call_status"),
        @Index(name = "idx_call_initiated_at", columnList = "initiated_at")
})
@Getter
@Setter
@NoArgsConstructor
public class Call {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "call_reference", nullable = false, unique = true, updatable = false, length = 36)
    private String callReference;
    @Column(name = "caller_id", nullable = false, updatable = false)
    private Long callerId;
    @Column(name = "receiver_id", nullable = false, updatable = false)
    private Long receiverId;
    /** Fiche de l'annuaire appelée ; null pour un appel direct entre utilisateurs. */
    @Enumerated(EnumType.STRING)
    @Column(name = "contact_type", updatable = false, length = 20)
    private CallContactType contactType;
    @Column(name = "contact_id", updatable = false)
    private Long contactId;
    @Column(name = "livekit_room_name", nullable = false, unique = true, updatable = false, length = 64)
    private String livekitRoomName;
    @Enumerated(EnumType.STRING)
    @Column(name = "call_type", nullable = false, updatable = false, length = 20)
    private CallType callType;
    @Setter(lombok.AccessLevel.NONE)
    @Enumerated(EnumType.STRING)
    @Column(name = "call_status", nullable = false, length = 20)
    private CallStatus callStatus = CallStatus.INITIATED;
    @Column(name = "initiated_at", nullable = false, updatable = false)
    private Instant initiatedAt;
    private Instant ringingAt;
    private Instant acceptedAt;
    /** Début de la conversation : les deux participants sont connectés à la salle. */
    private Instant startedAt;
    private Instant endedAt;
    private Long durationSeconds;
    @Enumerated(EnumType.STRING)
    @Column(name = "end_reason", length = 30)
    private CallEndReason endReason;

    /** Session LiveKit courante de chaque participant (permet d'ignorer les webhooks périmés). */
    @Column(length = 64)
    private String callerSid;
    @Column(length = 64)
    private String receiverSid;
    private Instant callerLeftAt;
    private Instant receiverLeftAt;
    /** Vrai lorsque la suppression de la salle LiveKit est confirmée ; sinon elle est réessayée. */
    @Column(nullable = false)
    private boolean roomClosed;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;
    @Column(nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    /** Fait avancer l'appel vers un état non terminal. */
    public void advance(CallStatus next, Instant at) {
        transition(next);
        switch (next) {
            case RINGING -> ringingAt = at;
            case ACCEPTED -> acceptedAt = at;
            case IN_PROGRESS -> startedAt = at;
            default -> throw new IllegalArgumentException("État terminal : utiliser finish()");
        }
    }

    /** Termine l'appel et calcule la durée de conversation (0 si elle n'a jamais commencé). */
    public void finish(CallStatus terminal, CallEndReason reason, Instant at) {
        if (!terminal.isTerminal()) {
            throw new IllegalArgumentException("État non terminal : " + terminal);
        }
        transition(terminal);
        endedAt = at;
        endReason = reason;
        durationSeconds = startedAt == null ? 0 : Math.max(0, Duration.between(startedAt, at).getSeconds());
    }

    private void transition(CallStatus next) {
        if (!callStatus.canTransitionTo(next)) {
            throw new IllegalStateException("Transition interdite : " + callStatus + " -> " + next);
        }
        callStatus = next;
    }

    public ParticipantRole roleOf(Long utilisateurId) {
        if (callerId.equals(utilisateurId)) {
            return ParticipantRole.CALLER;
        }
        return receiverId.equals(utilisateurId) ? ParticipantRole.RECEIVER : null;
    }

    public Long otherThan(ParticipantRole role) {
        return role == ParticipantRole.CALLER ? receiverId : callerId;
    }

    public void markJoined(ParticipantRole role, String sid) {
        if (role == ParticipantRole.CALLER) {
            callerSid = sid;
            callerLeftAt = null;
        } else {
            receiverSid = sid;
            receiverLeftAt = null;
        }
    }

    /** @return faux si l'événement concerne une session déjà remplacée ou déjà quittée */
    public boolean markLeft(ParticipantRole role, String sid, Instant at) {
        boolean caller = role == ParticipantRole.CALLER;
        if (!sid.equals(caller ? callerSid : receiverSid)
                || (caller ? callerLeftAt : receiverLeftAt) != null) {
            return false;
        }
        if (caller) {
            callerLeftAt = at;
        } else {
            receiverLeftAt = at;
        }
        return true;
    }

    public boolean bothConnected() {
        return callerSid != null && callerLeftAt == null && receiverSid != null && receiverLeftAt == null;
    }

    /** Premier départ constaté, utilisé comme fin réelle de la conversation. */
    public Instant firstLeftAt() {
        if (callerLeftAt == null) {
            return receiverLeftAt;
        }
        return receiverLeftAt == null || callerLeftAt.isBefore(receiverLeftAt) ? callerLeftAt : receiverLeftAt;
    }
}
