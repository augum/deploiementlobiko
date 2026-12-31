package lobiko.com.enums;

import java.util.EnumSet;
import java.util.Set;

/** États d'un appel et transitions autorisées. */
public enum CallStatus {
    INITIATED,
    RINGING,
    ACCEPTED,
    REJECTED,
    IN_PROGRESS,
    COMPLETED,
    CANCELLED,
    MISSED,
    FAILED;

    public static final Set<CallStatus> ACTIVE =
            Set.copyOf(EnumSet.of(INITIATED, RINGING, ACCEPTED, IN_PROGRESS));

    public boolean isTerminal() {
        return !ACTIVE.contains(this);
    }

    public boolean canTransitionTo(CallStatus next) {
        return switch (this) {
            case INITIATED -> next == RINGING || next == CANCELLED || next == FAILED;
            case RINGING -> next == ACCEPTED || next == REJECTED || next == CANCELLED
                    || next == MISSED || next == FAILED;
            case ACCEPTED -> next == IN_PROGRESS || next == COMPLETED || next == FAILED;
            case IN_PROGRESS -> next == COMPLETED || next == FAILED;
            default -> false;
        };
    }
}
