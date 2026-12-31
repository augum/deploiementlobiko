package lobiko.com.calls;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import lobiko.com.config.FcmProperties;
import lobiko.com.dtos.CallEventDto;
import lobiko.com.entities.CallDevice;
import lobiko.com.enums.CallEventType;
import lobiko.com.enums.CallType;
import lobiko.com.enums.DevicePlatform;
import lobiko.com.repositories.CallDeviceRepository;
import lobiko.com.services.FcmPushServiceImpl;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** Vérifie le protocole FCM contre un faux serveur Google local. */
class FcmPushServiceTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final CallDeviceRepository devices = mock(CallDeviceRepository.class);
    private final Queue<String> messages = new ConcurrentLinkedQueue<>();
    private final Queue<String> tokenRequests = new ConcurrentLinkedQueue<>();
    private volatile int sendStatus = 200;
    private HttpServer google;
    private FcmPushServiceImpl push;

    @BeforeEach
    void start(@TempDir Path dir) throws Exception {
        google = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        String base = "http://localhost:" + google.getAddress().getPort();
        google.createContext("/token", ex -> {
            tokenRequests.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = "{\"access_token\":\"acces\",\"expires_in\":3600}".getBytes();
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        google.createContext("/v1/projects/lobiko-test/messages:send", ex -> {
            assertThat(ex.getRequestHeaders().getFirst("Authorization")).isEqualTo("Bearer acces");
            messages.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            ex.sendResponseHeaders(sendStatus, -1);
            ex.close();
        });
        google.start();

        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keys = generator.generateKeyPair();
        String pem = "-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder(64, "\n".getBytes())
                .encodeToString(keys.getPrivate().getEncoded()) + "\n-----END PRIVATE KEY-----\n";
        Path credentials = dir.resolve("compte.json");
        Files.write(credentials, mapper.writeValueAsBytes(Map.of("client_email", "svc@test", "private_key", pem,
                "token_uri", base + "/token")));
        push = new FcmPushServiceImpl(new FcmProperties("lobiko-test", credentials.toString(), base), devices, mapper);

        CallDevice device = new CallDevice();
        device.setToken("appareil-1");
        device.setPlatform(DevicePlatform.ANDROID);
        when(devices.findByUtilisateurId(7L)).thenReturn(List.of(device));
    }

    @AfterEach
    void stop() {
        google.stop(0);
    }

    private static CallEventDto incoming() {
        return CallEventDto.builder().event(CallEventType.INCOMING_CALL).callReference("ref-1").callType(CallType.AUDIO)
                .callerId(3L).callerDisplayName("Paul Test").roomName("call-ref-1")
                .ringExpiresAt(Instant.now().plusSeconds(45)).timestamp(Instant.now()).build();
    }

    @Test
    void incomingCallIsHighPriorityAndContainsNoPersonalData() throws Exception {
        push.send(7L, incoming());
        push.send(7L, incoming());
        assertThat(messages).hasSize(2);
        assertThat(tokenRequests).as("jeton OAuth mis en cache").hasSize(1);
        String raw = messages.peek();
        assertThat(raw).doesNotContain("Paul").doesNotContain("call-ref-1");
        JsonNode message = mapper.readTree(raw).get("message");
        assertThat(message.get("token").asText()).isEqualTo("appareil-1");
        assertThat(message.at("/data/event").asText()).isEqualTo("INCOMING_CALL");
        assertThat(message.at("/data/callReference").asText()).isEqualTo("ref-1");
        assertThat(message.at("/android/priority").asText()).isEqualTo("HIGH");
        assertThat(message.at("/apns/headers/apns-push-type").asText()).isEqualTo("alert");
    }

    @Test
    void unregisteredDeviceIsRemovedAndErrorsAreSwallowed() {
        sendStatus = 500;
        push.send(7L, incoming());
        verify(devices, never()).delete(any());
        sendStatus = 404;
        push.send(7L, incoming());
        verify(devices).delete(any());
    }
}
