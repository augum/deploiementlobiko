package lobiko.com.calls;

import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.SignedJWT;
import lobiko.com.config.CallProperties;
import lobiko.com.config.LiveKitProperties;
import lobiko.com.enums.CallType;
import lobiko.com.enums.ParticipantRole;
import lobiko.com.services.LiveKitService;
import lobiko.com.services.LiveKitServiceImpl;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class LiveKitTokenTest {
    private static final String SECRET = "test-only-livekit-secret-0123456789ab";

    private final LiveKitService service = new LiveKitServiceImpl(null,
            new LiveKitProperties("wss://lk.example", null, "cle", SECRET, null, null, 300),
            new CallProperties(true, 45, 60, 30, 7200, 5, false));

    @Test
    void tokenIsLimitedToOneRoomOneParticipantAndAudio() throws Exception {
        LiveKitService.RoomToken result = service.createToken("call-abc", ParticipantRole.CALLER, CallType.AUDIO);
        SignedJWT jwt = SignedJWT.parse(result.token());

        assertThat(jwt.verify(new MACVerifier(SECRET))).isTrue();
        assertThat(jwt.getJWTClaimsSet().getIssuer()).isEqualTo("cle");
        assertThat(jwt.getJWTClaimsSet().getSubject()).isEqualTo("caller");
        assertThat(jwt.getJWTClaimsSet().getExpirationTime().toInstant())
                .isCloseTo(Instant.now().plusSeconds(300), within(5, ChronoUnit.SECONDS));

        Map<String, Object> video = jwt.getJWTClaimsSet().getJSONObjectClaim("video");
        assertThat(video).containsEntry("room", "call-abc")
                .containsEntry("roomJoin", true)
                .containsEntry("canPublish", true)
                .containsEntry("canSubscribe", true)
                .containsEntry("canPublishData", false)
                .containsEntry("canPublishSources", List.of("microphone"))
                .doesNotContainKeys("roomAdmin", "roomCreate", "roomList", "roomRecord");
    }

    @Test
    void videoTokenAddsOnlyTheCamera() throws Exception {
        String token = service.createToken("call-abc", ParticipantRole.RECEIVER, CallType.VIDEO).token();
        Map<String, Object> video = SignedJWT.parse(token).getJWTClaimsSet().getJSONObjectClaim("video");
        assertThat(video).containsEntry("canPublishSources", List.of("microphone", "camera"));
        assertThat(SignedJWT.parse(token).getJWTClaimsSet().getSubject()).isEqualTo("receiver");
    }

    @Test
    void secretsNeverAppearInToString() {
        LiveKitProperties properties = new LiveKitProperties("wss://lk.example", null, "cle", SECRET, null, null, 300);
        assertThat(properties.toString()).doesNotContain(SECRET);
        assertThat(properties.apiUrl()).isEqualTo("https://lk.example");
        LiveKitService.RoomToken token = service.createToken("r", ParticipantRole.CALLER, CallType.AUDIO);
        assertThat(token.toString()).doesNotContain(token.token());
    }
}
