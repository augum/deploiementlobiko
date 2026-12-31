package lobiko.com.calls;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import lobiko.com.entities.Call;
import lobiko.com.enums.CallEndReason;
import lobiko.com.enums.CallStatus;
import lobiko.com.enums.CallType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;

import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** Webhooks envoyés en HTTP et signés comme le fait LiveKit (JWT HS256 + empreinte du corps). */
class CallWebhookTest extends CallTestBase {
    private static final String KEY = "testwebhook";
    private static final String SECRET = "test-only-webhook-secret-0123456789ab";

    @Autowired TestRestTemplate http;

    private static String event(String id, String type, String ref, String identity, String sid) {
        String participant = identity == null ? "" :
                ",\"participant\":{\"sid\":\"" + sid + "\",\"identity\":\"" + identity + "\"}";
        return "{\"event\":\"" + type + "\",\"id\":\"" + id + "\",\"createdAt\":\"1767000000\",\"champInconnu\":1,"
                + "\"room\":{\"sid\":\"RM_1\",\"name\":\"call-" + ref + "\"}" + participant + "}";
    }

    private static String sign(String body, String key, String secret) throws Exception {
        String hash = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(body.getBytes("UTF-8")));
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), new JWTClaimsSet.Builder()
                .issuer(key).expirationTime(Date.from(Instant.now().plusSeconds(300))).claim("sha256", hash).build());
        jwt.sign(new MACSigner(secret));
        return jwt.serialize();
    }

    private int post(String body, String authorization) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("Content-Type", "application/webhook+json");
        if (authorization != null) {
            headers.set("Authorization", authorization);
        }
        return http.exchange("/api/calls/webhooks/livekit", HttpMethod.POST, new HttpEntity<>(body, headers), String.class)
                .getStatusCode().value();
    }

    private void send(String type, String ref, String identity, String sid) throws Exception {
        String body = event(UUID.randomUUID().toString(), type, ref, identity, sid);
        assertThat(post(body, sign(body, KEY, SECRET))).isEqualTo(200);
    }

    private String inProgress() throws Exception {
        String ref = ring(CallType.AUDIO);
        send("room_started", ref, null, null);
        send("participant_joined", ref, "caller", "PA_c1");
        assertThat(reload(ref).getCallStatus()).isEqualTo(CallStatus.RINGING);
        service.accept(doctor.getId(), ref);
        send("participant_joined", ref, "receiver", "PA_r1");
        assertThat(reload(ref).getCallStatus()).isEqualTo(CallStatus.IN_PROGRESS);
        return ref;
    }

    @Test
    void invalidSignaturesAreRefusedAndChangeNothing() throws Exception {
        String ref = accepted();
        String body = event("evt-x", "room_finished", ref, null, null);
        assertThat(post(body, null)).isEqualTo(401);
        assertThat(post(body, "n'importe-quoi")).isEqualTo(401);
        assertThat(post(body, sign(body, KEY, "wrong-secret-0123456789-0123456789ab"))).isEqualTo(401);
        assertThat(post(body, sign(body + " ", KEY, SECRET))).as("corps modifié").isEqualTo(401);
        assertThat(post(body, token(patient))).as("JWT utilisateur").isEqualTo(401);
        assertThat(reload(ref).getCallStatus()).isEqualTo(CallStatus.ACCEPTED);
        assertThat(webhookEvents.count()).isZero();
    }

    @Test
    void conversationIsMeasuredFromBothJoinsToTheHangup() throws Exception {
        String ref = inProgress();
        clock.advance(Duration.ofSeconds(90));
        assertThat(service.end(patient.getId(), ref).getDurationSeconds()).isBetween(90L, 95L);
    }

    @Test
    void duplicatesAreIgnored() throws Exception {
        String ref = inProgress();
        String body = event("evt-dup", "participant_left", ref, "caller", "PA_c1");
        assertThat(post(body, sign(body, KEY, SECRET))).isEqualTo(200);
        Instant left = reload(ref).getCallerLeftAt();
        clock.advance(Duration.ofSeconds(10));
        assertThat(post(body, sign(body, KEY, SECRET))).isEqualTo(200);
        assertThat(reload(ref).getCallerLeftAt()).isEqualTo(left);
    }

    @Test
    void oldEventIdsArePurged() throws Exception {
        send("room_started", accepted(), null, null);
        maintenance.purgeWebhookEvents();
        assertThat(webhookEvents.count()).isEqualTo(1);
        clock.advance(Duration.ofDays(8));
        maintenance.purgeWebhookEvents();
        assertThat(webhookEvents.count()).isZero();
    }

    @Test
    void reconnectionWithinTheGracePeriodKeepsTheCall() throws Exception {
        String ref = inProgress();
        send("participant_left", ref, "caller", "PA_c1");
        clock.advance(Duration.ofSeconds(20));
        maintenance.expireCalls();
        send("participant_joined", ref, "caller", "PA_c2");
        send("participant_left", ref, "caller", "PA_c1"); // ancien départ reçu en retard
        clock.advance(Duration.ofSeconds(60));
        maintenance.expireCalls();
        assertThat(reload(ref).getCallStatus()).isEqualTo(CallStatus.IN_PROGRESS);
    }

    @Test
    void absenceBeyondTheGracePeriodEndsTheCallAtTheDeparture() throws Exception {
        String ref = inProgress();
        clock.advance(Duration.ofSeconds(60));
        send("participant_left", ref, "receiver", "PA_r1");
        clock.advance(Duration.ofSeconds(40));
        maintenance.expireCalls();
        assertStatus(ref, CallStatus.COMPLETED, CallEndReason.PARTICIPANT_LEFT);
        assertThat(reload(ref).getDurationSeconds()).isBetween(60L, 65L);
    }

    @Test
    void roomFinishedCompletesTheCall() throws Exception {
        String ref = inProgress();
        send("room_finished", ref, null, null);
        assertStatus(ref, CallStatus.COMPLETED, CallEndReason.ROOM_FINISHED);
        verify(liveKit, never()).deleteRoom("call-" + ref);
    }

    @Test
    void terminalStatusIsNeverOverwritten() throws Exception {
        String ref = ring(CallType.AUDIO);
        service.reject(doctor.getId(), ref);
        Call before = reload(ref);
        send("participant_joined", ref, "caller", "PA_c1");
        send("participant_left", ref, "caller", "PA_c1");
        send("room_finished", ref, null, null);
        Call after = reload(ref);
        assertThat(after.getCallStatus()).isEqualTo(CallStatus.REJECTED);
        assertThat(after.getEndedAt()).isEqualTo(before.getEndedAt());
        assertThat(after.getDurationSeconds()).isEqualTo(before.getDurationSeconds());
    }

    @Test
    void unknownRoomsAndParticipantsAreIgnored() throws Exception {
        send("room_finished", "inconnu", null, null);
        String ref = accepted();
        send("participant_joined", ref, "intrus", "PA_x");
        assertThat(reload(ref).getCallStatus()).isEqualTo(CallStatus.ACCEPTED);
    }
}
