package lobiko.com.calls;

import lobiko.com.config.CallProperties;
import lobiko.com.dtos.CallEventDto;
import lobiko.com.dtos.CallRequestDto;
import lobiko.com.entities.Call;
import lobiko.com.entities.Role;
import lobiko.com.entities.Utilisateur;
import lobiko.com.enums.*;
import lobiko.com.exceptions.CallErrorCode;
import lobiko.com.exceptions.CallException;
import lobiko.com.repositories.*;
import lobiko.com.services.*;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.context.ActiveProfiles;

import java.time.*;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.when;

/** Application complète sur base en mémoire ; seul le serveur LiveKit et FCM sont simulés. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(CallTestBase.TestClock.class)
abstract class CallTestBase {

    /** Horloge réelle décalable, pour tester les délais sans attendre. */
    static class MutableClock extends Clock {
        private volatile Duration offset = Duration.ZERO;

        void advance(Duration duration) {
            offset = offset.plus(duration);
        }

        void reset() {
            offset = Duration.ZERO;
        }

        @Override
        public Instant instant() {
            return Instant.now().plus(offset);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    @TestConfiguration
    static class TestClock {
        @Bean
        @Primary
        MutableClock mutableClock() {
            return new MutableClock();
        }
    }

    @Autowired MutableClock clock;
    @Autowired CallService service;
    @Autowired CallMaintenanceService maintenance;
    @Autowired CallRepository calls;
    @Autowired CallWebhookEventRepository webhookEvents;
    @Autowired CallDeviceRepository devices;
    @Autowired UtilisateurRepository users;
    @Autowired RoleRepository roles;
    @Autowired AuthService auth;
    @Autowired CallProperties properties;
    @MockBean LiveKitService liveKit;
    @MockBean PushService push;
    @Autowired ThreadPoolTaskExecutor pushExecutor;

    Utilisateur patient;
    Utilisateur doctor;
    Utilisateur stranger;

    @BeforeEach
    void setUpData() throws Exception {
        forgetPreviousPushes();
        clock.reset();
        calls.deleteAll();
        webhookEvents.deleteAll();
        devices.deleteAll();
        users.deleteAll();
        patient = user("Paul", "PATIENT");
        doctor = user("Diane", "USER");
        stranger = user("Eve", "USER");
        when(liveKit.createToken(anyString(), any(), any())).thenAnswer(i -> new LiveKitService.RoomToken(
                "jeton-" + i.getArgument(1, ParticipantRole.class).identity(), Instant.now().plusSeconds(300)));
    }

    /** Les notifications partent en arrière-plan : celles du test précédent ne doivent pas compter dans celui-ci. */
    private void forgetPreviousPushes() throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (pushExecutor.getActiveCount() > 0 || !pushExecutor.getThreadPoolExecutor().getQueue().isEmpty()) {
            if (System.nanoTime() > deadline) {
                throw new IllegalStateException("Notifications du test précédent encore en cours");
            }
            Thread.sleep(5);
        }
        clearInvocations(push);
    }

    Utilisateur user(String prenom, String role) {
        List<Role> found = roles.findByLibelleIgnoreCaseOrderById(role);
        Long roleId = (found.isEmpty() ? roles.save(new Role(null, role)) : found.get(0)).getId();
        Utilisateur u = new Utilisateur();
        u.setPrenom(prenom);
        u.setNom("Test");
        u.setLogin(prenom.toLowerCase() + "-" + UUID.randomUUID());
        u.setPassword("motdepasse-clair");
        u.setId_role(roleId);
        return users.save(u);
    }

    String token(Utilisateur u) {
        return auth.refresh(u.getId()).getToken();
    }

    String ring(CallType type) {
        return service.initiate(patient.getId(), new CallRequestDto(doctor.getId(), type)).getCallReference();
    }

    String accepted() {
        String ref = ring(CallType.AUDIO);
        service.accept(doctor.getId(), ref);
        return ref;
    }

    Call reload(String ref) {
        return calls.findByCallReference(ref).orElseThrow();
    }

    void assertStatus(String ref, CallStatus status, CallEndReason reason) {
        Call call = reload(ref);
        assertThat(call.getCallStatus()).isEqualTo(status);
        assertThat(call.getEndReason()).isEqualTo(reason);
    }

    static void assertRefused(CallErrorCode code, org.assertj.core.api.ThrowableAssert.ThrowingCallable action) {
        CallException e = catchThrowableOfType(action, CallException.class);
        assertThat(e).as("exception attendue " + code).isNotNull();
        assertThat(e.getCode()).isEqualTo(code);
    }

    static CallEventDto pushed(CallEventType type) {
        return org.mockito.ArgumentMatchers.argThat(e -> e != null && e.getEvent() == type);
    }
}
