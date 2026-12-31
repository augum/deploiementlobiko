package lobiko.com.calls;

import lobiko.com.entities.Call;
import lobiko.com.enums.CallEndReason;
import lobiko.com.enums.CallStatus;
import lobiko.com.enums.ParticipantRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import static lobiko.com.enums.CallStatus.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CallStatusTest {
    private static final Map<CallStatus, Set<CallStatus>> ALLOWED = Map.of(
            INITIATED, EnumSet.of(RINGING, CANCELLED, FAILED),
            RINGING, EnumSet.of(ACCEPTED, REJECTED, CANCELLED, MISSED, FAILED),
            ACCEPTED, EnumSet.of(IN_PROGRESS, COMPLETED, FAILED),
            IN_PROGRESS, EnumSet.of(COMPLETED, FAILED));

    @ParameterizedTest
    @EnumSource(CallStatus.class)
    void onlyDocumentedTransitionsAreAllowed(CallStatus from) {
        for (CallStatus to : CallStatus.values()) {
            assertThat(from.canTransitionTo(to)).as(from + " -> " + to)
                    .isEqualTo(ALLOWED.getOrDefault(from, Set.of()).contains(to));
        }
    }

    @Test
    void terminalCallCannotChange() {
        Call call = new Call();
        call.finish(CANCELLED, CallEndReason.CANCELLED, Instant.now());
        assertThatThrownBy(() -> call.advance(RINGING, Instant.now())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> call.finish(COMPLETED, CallEndReason.HANGUP, Instant.now()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(call.getCallStatus()).isEqualTo(CANCELLED);
    }

    @Test
    void durationCoversOnlyTheConversation() {
        Instant t = Instant.parse("2026-01-01T10:00:00Z");
        Call call = new Call();
        call.advance(RINGING, t);
        call.advance(ACCEPTED, t.plusSeconds(10));
        call.advance(IN_PROGRESS, t.plusSeconds(12));
        call.finish(COMPLETED, CallEndReason.HANGUP, t.plusSeconds(72));
        assertThat(call.getDurationSeconds()).isEqualTo(60);
    }

    @Test
    void staleDepartureIsIgnoredAfterReconnection() {
        Call call = new Call();
        call.markJoined(ParticipantRole.CALLER, "PA_1");
        call.markJoined(ParticipantRole.CALLER, "PA_2");
        assertThat(call.markLeft(ParticipantRole.CALLER, "PA_1", Instant.now())).isFalse();
        assertThat(call.getCallerLeftAt()).isNull();
        assertThat(call.markLeft(ParticipantRole.CALLER, "PA_2", Instant.now())).isTrue();
    }
}
