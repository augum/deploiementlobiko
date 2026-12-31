package lobiko.com.services;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import lobiko.com.config.ConditionalOnCalls;
import lobiko.com.config.FcmProperties;
import lobiko.com.dtos.CallEventDto;
import lobiko.com.entities.CallDevice;
import lobiko.com.enums.CallEventType;
import lobiko.com.repositories.CallDeviceRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Firebase Cloud Messaging (API HTTP v1). Le message transite par Google/Apple :
 * il ne contient donc que la référence et le type de l'appel, jamais de nom, de
 * jeton LiveKit ni de nom de salle.
 */
@Slf4j
@Service
@ConditionalOnCalls
public class FcmPushServiceImpl implements PushService {
    private static final String SCOPE = "https://www.googleapis.com/auth/firebase.messaging";

    private final FcmProperties properties;
    private final CallDeviceRepository devices;
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    private String accessToken;
    private Instant accessTokenExpiry = Instant.EPOCH;

    public FcmPushServiceImpl(FcmProperties properties, CallDeviceRepository devices, ObjectMapper mapper) {
        this.properties = properties;
        this.devices = devices;
        this.mapper = mapper;
        if (!properties.configured()) {
            log.warn("FCM non configuré : les appels ne sonneront que si l'application est ouverte.");
        }
    }

    @Override
    public void send(Long utilisateurId, CallEventDto event) {
        if (!properties.configured()) {
            return;
        }
        for (CallDevice device : devices.findByUtilisateurId(utilisateurId)) {
            try {
                sendTo(device, event);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                log.warn("Push FCM non envoyé (appel {}) : {}", event.getCallReference(), e.toString());
            }
        }
    }

    private void sendTo(CallDevice device, CallEventDto event) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(properties.baseUrl() + "/v1/projects/"
                        + URLEncoder.encode(properties.projectId(), StandardCharsets.UTF_8) + "/messages:send"))
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer " + accessToken())
                .header("Content-Type", "application/json; charset=UTF-8")
                .POST(HttpRequest.BodyPublishers.ofByteArray(
                        mapper.writeValueAsBytes(Map.of("message", message(device, event)))))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 404) {
            devices.delete(device); // application désinstallée ou jeton remplacé
        } else if (response.statusCode() != 200) {
            throw new IOException("FCM a répondu HTTP " + response.statusCode());
        }
    }

    private Map<String, Object> message(CallDevice device, CallEventDto event) {
        boolean incoming = event.getEvent() == CallEventType.INCOMING_CALL;
        long ttl = event.getRingExpiresAt() == null ? 60
                : Math.max(1, Duration.between(Instant.now(), event.getRingExpiresAt()).getSeconds());

        Map<String, String> data = new LinkedHashMap<>();
        data.put("event", event.getEvent().name());
        data.put("callReference", event.getCallReference());
        data.put("callType", event.getCallType().name());
        if (event.getRingExpiresAt() != null) {
            data.put("ringExpiresAt", event.getRingExpiresAt().toString());
        }

        Map<String, Object> aps = new LinkedHashMap<>();
        aps.put("content-available", 1);
        if (incoming) {
            aps.put("alert", Map.of("title", "Lobiko", "body", "Appel entrant"));
            aps.put("sound", "default");
        }
        return Map.of(
                "token", device.getToken(),
                "data", data,
                "android", Map.of("priority", "HIGH", "ttl", ttl + "s"),
                "apns", Map.of(
                        "headers", Map.of(
                                "apns-priority", incoming ? "10" : "5",
                                "apns-push-type", incoming ? "alert" : "background",
                                "apns-expiration", String.valueOf(Instant.now().getEpochSecond() + ttl)),
                        "payload", Map.of("aps", aps)));
    }

    /** Échange la clé du compte de service contre un jeton OAuth2 court, mis en cache. */
    private synchronized String accessToken() throws Exception {
        Instant now = Instant.now();
        if (now.isBefore(accessTokenExpiry.minusSeconds(60))) {
            return accessToken;
        }
        JsonNode account = mapper.readTree(Files.readAllBytes(Path.of(properties.credentialsFile())));
        String tokenUri = account.path("token_uri").asText("https://oauth2.googleapis.com/token");
        SignedJWT assertion = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), new JWTClaimsSet.Builder()
                .issuer(account.path("client_email").asText())
                .audience(tokenUri)
                .claim("scope", SCOPE)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(3600)))
                .build());
        assertion.sign(new RSASSASigner(privateKey(account.path("private_key").asText())));

        String form = "grant_type=" + URLEncoder.encode("urn:ietf:params:oauth:grant-type:jwt-bearer", StandardCharsets.UTF_8)
                + "&assertion=" + assertion.serialize();
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create(tokenUri))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)).build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("Authentification Google refusée : HTTP " + response.statusCode());
        }
        JsonNode body = mapper.readTree(response.body());
        accessToken = body.path("access_token").asText();
        accessTokenExpiry = now.plusSeconds(body.path("expires_in").asLong(3600));
        return accessToken;
    }

    private static PrivateKey privateKey(String pem) throws Exception {
        String base64 = pem.replaceAll("-----(BEGIN|END) PRIVATE KEY-----", "").replaceAll("\\s", "");
        return KeyFactory.getInstance("RSA")
                .generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64)));
    }
}
