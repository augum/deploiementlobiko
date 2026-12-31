package lobiko.com.calls;

import lobiko.com.dtos.CallAvailabilityDto;
import lobiko.com.exceptions.CallErrorCode;
import lobiko.com.exceptions.CallException;
import lobiko.com.services.CallAvailabilityService;
import lobiko.com.services.LiveKitService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** La disponibilité annoncée suit la réponse de LiveKit, sans le solliciter à chaque demande. */
class CallAvailabilityTest {
    private final LiveKitService liveKit = mock(LiveKitService.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<LiveKitService> provider = mock(ObjectProvider.class);
    private final CallAvailabilityService service = new CallAvailabilityService(provider);

    @Test
    void availableWhenLiveKitAnswersAndCheckedOnce() {
        when(provider.getIfAvailable()).thenReturn(liveKit);
        when(liveKit.existingRooms(any())).thenReturn(Set.of());
        assertThat(service.current()).isEqualTo(CallAvailabilityDto.AVAILABLE);
        service.current();
        verify(liveKit, times(1)).existingRooms(any());
    }

    @Test
    void unavailableWhenLiveKitFails() {
        when(provider.getIfAvailable()).thenReturn(liveKit);
        when(liveKit.existingRooms(any())).thenThrow(new CallException(CallErrorCode.LIVEKIT_UNAVAILABLE));
        assertThat(service.current().available()).isFalse();
        assertThat(service.current().code()).isEqualTo("LIVEKIT_UNAVAILABLE");
    }

    @Test
    void disabledWithoutTheModule() {
        assertThat(service.current().code()).isEqualTo("CALLS_DISABLED");
    }
}
