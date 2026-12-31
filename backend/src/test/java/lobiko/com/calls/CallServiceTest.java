package lobiko.com.calls;

import lobiko.com.dtos.*;
import lobiko.com.entities.Call;
import lobiko.com.entities.Utilisateur;
import lobiko.com.enums.*;
import lobiko.com.exceptions.CallErrorCode;
import lobiko.com.exceptions.CallException;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.*;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CallServiceTest extends CallTestBase {

    // --- Lancement

    @Test
    void initiateCreatesRoomAndRings() {
        CallTokenResponseDto dto = service.initiate(patient.getId(), new CallRequestDto(doctor.getId(), CallType.VIDEO));

        assertThat(dto.getToken()).isEqualTo("jeton-caller");
        assertThat(dto.getRoomName()).isEqualTo("call-" + dto.getCallReference());
        assertThat(dto.getCallStatus()).isEqualTo(CallStatus.RINGING);
        verify(liveKit).createRoom(dto.getRoomName());
        verify(liveKit).createToken(dto.getRoomName(), ParticipantRole.CALLER, CallType.VIDEO);
        verify(push, timeout(2000)).send(eq(doctor.getId()), pushed(CallEventType.INCOMING_CALL));
        Call call = reload(dto.getCallReference());
        assertThat(call.getCallerId()).isEqualTo(patient.getId());
        assertThat(call.getRingingAt()).isNotNull();
        assertThat(call.getCreatedAt()).isNotNull();
    }

    @Test
    void initiateRefusesInvalidReceivers() {
        assertRefused(CallErrorCode.CANNOT_CALL_SELF,
                () -> service.initiate(patient.getId(), new CallRequestDto(patient.getId(), CallType.AUDIO)));
        assertRefused(CallErrorCode.RECEIVER_NOT_FOUND,
                () -> service.initiate(patient.getId(), new CallRequestDto(999_999L, CallType.AUDIO)));
        assertRefused(CallErrorCode.UNAUTHENTICATED,
                () -> service.initiate(999_999L, new CallRequestDto(doctor.getId(), CallType.AUDIO)));
        Utilisateur other = user("Pia", "PATIENT");
        assertRefused(CallErrorCode.RECEIVER_UNAVAILABLE,
                () -> service.initiate(patient.getId(), new CallRequestDto(other.getId(), CallType.AUDIO)));
        verify(liveKit, never()).createRoom(anyString());
    }

    @Test
    void busyParticipantsAreRefused() {
        ring(CallType.AUDIO);
        assertRefused(CallErrorCode.CALLER_BUSY,
                () -> service.initiate(patient.getId(), new CallRequestDto(stranger.getId(), CallType.AUDIO)));
        assertRefused(CallErrorCode.RECEIVER_BUSY,
                () -> service.initiate(stranger.getId(), new CallRequestDto(doctor.getId(), CallType.AUDIO)));
        assertRefused(CallErrorCode.CALLER_BUSY,
                () -> service.initiate(doctor.getId(), new CallRequestDto(stranger.getId(), CallType.AUDIO)));
    }

    @Test
    void initiationIsRateLimited() {
        for (int i = 0; i < properties.maxInitiationsPerMinute(); i++) {
            service.cancel(patient.getId(), ring(CallType.AUDIO));
        }
        assertRefused(CallErrorCode.TOO_MANY_REQUESTS, () -> ring(CallType.AUDIO));
        clock.advance(Duration.ofSeconds(61));
        assertThat(ring(CallType.AUDIO)).isNotBlank();
    }

    @Test
    void liveKitFailureReleasesBothUsersWithoutRinging() {
        doThrow(new CallException(CallErrorCode.LIVEKIT_UNAVAILABLE)).when(liveKit).createRoom(anyString());
        assertRefused(CallErrorCode.LIVEKIT_UNAVAILABLE, () -> ring(CallType.AUDIO));
        assertThat(calls.findAll()).singleElement().satisfies(c -> {
            assertThat(c.getCallStatus()).isEqualTo(CallStatus.FAILED);
            assertThat(c.getEndReason()).isEqualTo(CallEndReason.SERVER_ERROR);
        });
        verify(push, after(200).never()).send(any(), any());
        doNothing().when(liveKit).createRoom(anyString());
        assertThat(ring(CallType.AUDIO)).isNotBlank();
    }

    @Test
    void tokenFailureEndsTheCall() {
        doThrow(new CallException(CallErrorCode.TOKEN_GENERATION_FAILED))
                .when(liveKit).createToken(anyString(), eq(ParticipantRole.RECEIVER), any());
        String ref = ring(CallType.AUDIO);
        assertRefused(CallErrorCode.TOKEN_GENERATION_FAILED, () -> service.accept(doctor.getId(), ref));
        assertStatus(ref, CallStatus.FAILED, CallEndReason.SERVER_ERROR);
    }

    // --- Transitions et autorisations

    @Test
    void receiverAcceptsThenEitherSideHangsUp() {
        String ref = ring(CallType.AUDIO);
        CallTokenResponseDto dto = service.accept(doctor.getId(), ref);
        assertThat(dto.getToken()).isEqualTo("jeton-receiver");
        assertThat(dto.getCallStatus()).isEqualTo(CallStatus.ACCEPTED);
        assertThat(service.end(patient.getId(), ref).getCallStatus()).isEqualTo(CallStatus.COMPLETED);
        verify(liveKit).deleteRoom("call-" + ref);
        assertThat(reload(ref).isRoomClosed()).isTrue();
        assertThat(service.active(patient.getId())).isEmpty();
    }

    @Test
    void rejectAndCancelCloseTheRoom() {
        String rejected = ring(CallType.AUDIO);
        assertThat(service.reject(doctor.getId(), rejected).getCallStatus()).isEqualTo(CallStatus.REJECTED);
        verify(liveKit).deleteRoom("call-" + rejected);
        String cancelled = ring(CallType.AUDIO);
        assertThat(service.cancel(patient.getId(), cancelled).getCallStatus()).isEqualTo(CallStatus.CANCELLED);
        verify(liveKit).deleteRoom("call-" + cancelled);
        verify(push, timeout(2000)).send(eq(doctor.getId()), pushed(CallEventType.CALL_CANCELLED));
    }

    @Test
    void onlyTheRightParticipantCanAct() {
        String ref = ring(CallType.AUDIO);
        assertRefused(CallErrorCode.FORBIDDEN, () -> service.accept(patient.getId(), ref));
        assertRefused(CallErrorCode.FORBIDDEN, () -> service.reject(patient.getId(), ref));
        assertRefused(CallErrorCode.FORBIDDEN, () -> service.cancel(doctor.getId(), ref));
        for (Long id : List.of(stranger.getId())) {
            assertRefused(CallErrorCode.CALL_NOT_FOUND, () -> service.accept(id, ref));
            assertRefused(CallErrorCode.CALL_NOT_FOUND, () -> service.reject(id, ref));
            assertRefused(CallErrorCode.CALL_NOT_FOUND, () -> service.cancel(id, ref));
            assertRefused(CallErrorCode.CALL_NOT_FOUND, () -> service.end(id, ref));
            assertRefused(CallErrorCode.CALL_NOT_FOUND, () -> service.getCall(id, ref));
            assertRefused(CallErrorCode.CALL_NOT_FOUND, () -> service.renewToken(id, ref));
        }
        assertThat(reload(ref).getCallStatus()).isEqualTo(CallStatus.RINGING);
    }

    @Test
    void invalidTransitionsAreRefused() {
        String ref = ring(CallType.AUDIO);
        assertRefused(CallErrorCode.CALL_INVALID_STATE, () -> service.end(patient.getId(), ref));
        service.accept(doctor.getId(), ref);
        assertRefused(CallErrorCode.CALL_ALREADY_ACCEPTED, () -> service.accept(doctor.getId(), ref));
        assertRefused(CallErrorCode.CALL_ALREADY_ACCEPTED, () -> service.reject(doctor.getId(), ref));
        assertRefused(CallErrorCode.CALL_ALREADY_ACCEPTED, () -> service.cancel(patient.getId(), ref));
        service.end(doctor.getId(), ref);
        assertRefused(CallErrorCode.CALL_ALREADY_TERMINATED, () -> service.end(patient.getId(), ref));
        String rejected = ring(CallType.AUDIO);
        service.reject(doctor.getId(), rejected);
        assertRefused(CallErrorCode.CALL_ALREADY_REJECTED, () -> service.accept(doctor.getId(), rejected));
    }

    @Test
    void receiverCannotGetATokenBeforeAccepting() {
        String ref = ring(CallType.AUDIO);
        assertRefused(CallErrorCode.CALL_INVALID_STATE, () -> service.renewToken(doctor.getId(), ref));
        assertThat(service.renewToken(patient.getId(), ref).getToken()).isEqualTo("jeton-caller");
        service.accept(doctor.getId(), ref);
        assertThat(service.renewToken(doctor.getId(), ref).getToken()).isEqualTo("jeton-receiver");
        service.end(doctor.getId(), ref);
        assertRefused(CallErrorCode.CALL_ALREADY_TERMINATED, () -> service.renewToken(doctor.getId(), ref));
    }

    // --- Délais et nettoyage

    @Test
    void unansweredCallIsMissedOnce() {
        String ref = ring(CallType.AUDIO);
        clock.advance(Duration.ofSeconds(40));
        maintenance.expireCalls();
        assertThat(reload(ref).getCallStatus()).isEqualTo(CallStatus.RINGING);
        clock.advance(Duration.ofSeconds(6));
        maintenance.expireCalls();
        maintenance.expireCalls();
        assertStatus(ref, CallStatus.MISSED, CallEndReason.NO_ANSWER);
        verify(liveKit, times(1)).deleteRoom("call-" + ref);
        verify(push, timeout(2000).times(1)).send(eq(doctor.getId()), pushed(CallEventType.CALL_MISSED));
        assertRefused(CallErrorCode.CALL_EXPIRED, () -> service.accept(doctor.getId(), ref));
    }

    @Test
    void expiredCallCannotBeAcceptedEvenBeforeTheSweep() {
        String ref = ring(CallType.AUDIO);
        clock.advance(Duration.ofSeconds(46));
        assertRefused(CallErrorCode.CALL_EXPIRED, () -> service.accept(doctor.getId(), ref));
        assertStatus(ref, CallStatus.MISSED, CallEndReason.NO_ANSWER);
    }

    @Test
    void acceptedCallWithoutMediaFails() {
        String ref = accepted();
        clock.advance(Duration.ofSeconds(61));
        when(liveKit.connectedParticipants(anyString())).thenReturn(Set.of(ParticipantRole.CALLER));
        maintenance.reconcileWithLiveKit();
        assertStatus(ref, CallStatus.FAILED, CallEndReason.CONNECTION_FAILED);
    }

    @Test
    void lostWebhooksAreReconciled() {
        String ref = accepted();
        clock.advance(Duration.ofSeconds(61));
        when(liveKit.connectedParticipants(anyString())).thenReturn(Set.of(ParticipantRole.values()));
        when(liveKit.existingRooms(any())).thenReturn(Set.of("call-" + ref));
        maintenance.reconcileWithLiveKit();
        assertThat(reload(ref).getCallStatus()).isEqualTo(CallStatus.IN_PROGRESS);
        when(liveKit.existingRooms(any())).thenReturn(Set.of());
        maintenance.reconcileWithLiveKit();
        assertStatus(ref, CallStatus.COMPLETED, CallEndReason.ROOM_FINISHED);
    }

    @Test
    void liveKitOutageDoesNotEndCalls() {
        String ref = accepted();
        clock.advance(Duration.ofSeconds(61));
        when(liveKit.connectedParticipants(anyString()))
                .thenThrow(new CallException(CallErrorCode.LIVEKIT_UNAVAILABLE));
        maintenance.reconcileWithLiveKit();
        assertThat(reload(ref).getCallStatus()).isEqualTo(CallStatus.ACCEPTED);
        clock.advance(Duration.ofSeconds(properties.maxDurationSeconds()));
        maintenance.expireCalls();
        assertStatus(ref, CallStatus.FAILED, CallEndReason.MAX_DURATION);
    }

    @Test
    void roomDeletionIsRetriedUntilConfirmed() {
        doThrow(new CallException(CallErrorCode.LIVEKIT_UNAVAILABLE)).when(liveKit).deleteRoom(anyString());
        String ref = ring(CallType.AUDIO);
        service.reject(doctor.getId(), ref);
        assertStatus(ref, CallStatus.REJECTED, CallEndReason.REJECTED);
        assertThat(reload(ref).isRoomClosed()).isFalse();
        doNothing().when(liveKit).deleteRoom(anyString());
        maintenance.reconcileWithLiveKit();
        assertThat(reload(ref).isRoomClosed()).isTrue();
    }

    // --- Concurrence

    @Test
    void simultaneousCallsToTheSameReceiverOnlyOneSucceeds() throws Exception {
        List<Utilisateur> callers = IntStream.range(0, 8).mapToObj(i -> user("Appelant" + i, "PATIENT")).toList();
        List<Object> results = race(callers.stream().<Callable<Object>>map(u -> () ->
                service.initiate(u.getId(), new CallRequestDto(doctor.getId(), CallType.AUDIO))).toList());
        assertThat(results.stream().filter(CallTokenResponseDto.class::isInstance)).hasSize(1);
        assertThat(results.stream().filter(r -> r instanceof CallException e
                && e.getCode() == CallErrorCode.RECEIVER_BUSY)).hasSize(7);
        assertThat(calls.count()).isEqualTo(1);
    }

    @Test
    void crossedCallsOnlyOneSucceeds() throws Exception {
        List<Object> results = race(List.of(
                () -> service.initiate(patient.getId(), new CallRequestDto(doctor.getId(), CallType.AUDIO)),
                () -> service.initiate(doctor.getId(), new CallRequestDto(patient.getId(), CallType.AUDIO))));
        assertThat(results.stream().filter(CallTokenResponseDto.class::isInstance)).hasSize(1);
    }

    @Test
    void concurrentAcceptRejectCancelHaveOneWinner() throws Exception {
        String ref = ring(CallType.AUDIO);
        List<Object> results = race(List.of(
                () -> service.accept(doctor.getId(), ref),
                () -> service.reject(doctor.getId(), ref),
                () -> service.cancel(patient.getId(), ref)));
        assertThat(results.stream().filter(r -> !(r instanceof Throwable))).hasSize(1);
        assertThat(results.stream().filter(Throwable.class::isInstance)).allMatch(CallException.class::isInstance);
    }

    @Test
    void timeoutOnSeveralInstancesNotifiesOnce() throws Exception {
        String ref = ring(CallType.AUDIO);
        clock.advance(Duration.ofSeconds(46));
        Callable<Object> sweep = () -> {
            maintenance.expireCalls();
            return "ok";
        };
        race(List.of(sweep, sweep, sweep, sweep));
        verify(liveKit, times(1)).deleteRoom("call-" + ref);
        verify(push, after(300).times(1)).send(eq(doctor.getId()), pushed(CallEventType.CALL_MISSED));
    }

    private static List<Object> race(List<Callable<Object>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Object>> futures = new ArrayList<>();
            for (Callable<Object> task : tasks) {
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        return task.call();
                    } catch (Exception e) {
                        return e;
                    }
                }));
            }
            start.countDown();
            List<Object> results = new ArrayList<>();
            for (Future<Object> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    // --- Historique et appareils

    @Test
    void historyIsPrivateFilteredAndPaginated() {
        String audio = ring(CallType.AUDIO);
        service.reject(doctor.getId(), audio);
        String video = ring(CallType.VIDEO);
        service.cancel(patient.getId(), video);
        String outgoing = service.initiate(doctor.getId(), new CallRequestDto(patient.getId(), CallType.AUDIO))
                .getCallReference();

        assertThat(refs(history(doctor.getId(), null, null, null))).containsExactly(outgoing, video, audio);
        assertThat(refs(history(doctor.getId(), CallType.VIDEO, null, null))).containsExactly(video);
        assertThat(refs(history(doctor.getId(), null, CallStatus.REJECTED, null))).containsExactly(audio);
        assertThat(refs(history(doctor.getId(), null, null, CallDirection.OUTGOING))).containsExactly(outgoing);
        assertThat(refs(history(doctor.getId(), null, null, CallDirection.INCOMING))).containsExactly(video, audio);
        assertThat(refs(history(stranger.getId(), null, null, null))).isEmpty();

        CallHistoryDto page = service.history(doctor.getId(), null, null, null, Sort.Direction.ASC, 1, 2);
        assertThat(refs(page)).containsExactly(outgoing);
        assertThat(page.getTotalElements()).isEqualTo(3);
        assertThat(page.getTotalPages()).isEqualTo(2);
        assertThat(page.getContent().get(0).getPeerDisplayName()).isEqualTo("Paul Test");
    }

    private CallHistoryDto history(Long userId, CallType type, CallStatus status, CallDirection direction) {
        return service.history(userId, type, status, direction, Sort.Direction.DESC, 0, 20);
    }

    private static List<String> refs(CallHistoryDto dto) {
        return dto.getContent().stream().map(CallResponseDto::getCallReference).toList();
    }

    @Test
    void deviceFollowsTheLastConnectedAccount() {
        CallDeviceRequestDto device = new CallDeviceRequestDto("fcm-1", DevicePlatform.ANDROID);
        service.registerDevice(patient.getId(), device);
        service.registerDevice(doctor.getId(), device);
        assertThat(devices.findByUtilisateurId(patient.getId())).isEmpty();
        assertThat(devices.findByUtilisateurId(doctor.getId())).hasSize(1);
        service.removeDevice(patient.getId(), "fcm-1");
        assertThat(devices.count()).isEqualTo(1);
        service.removeDevice(doctor.getId(), "fcm-1");
        assertThat(devices.count()).isZero();
    }
}
