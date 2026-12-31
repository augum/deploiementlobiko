package lobiko.com.calls;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import lobiko.com.entities.Utilisateur;
import lobiko.com.enums.CallStatus;
import lobiko.com.enums.CallType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Endpoints REST, JWT et persistance, à travers la vraie chaîne de sécurité. */
@AutoConfigureMockMvc
class CallApiTest extends CallTestBase {
    private static final String SECRET = "test-only-jwt-secret-0123456789abcdef";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    private MockHttpServletRequestBuilder as(Utilisateur user, MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + token(user)).contentType(MediaType.APPLICATION_JSON);
    }

    private JsonNode initiate() throws Exception {
        String json = mvc.perform(as(patient, post("/api/calls/initiate"))
                        .content("{\"receiverId\":" + doctor.getId() + ",\"callType\":\"AUDIO\",\"callerId\":" + stranger.getId() + "}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return mapper.readTree(json);
    }

    @Test
    void fullCallThroughTheApi() throws Exception {
        JsonNode created = initiate();
        String ref = created.get("callReference").asText();
        assertThat(created.get("token").asText()).isEqualTo("jeton-caller");
        assertThat(created.get("livekitUrl").asText()).isEqualTo("ws://localhost:7880");
        assertThat(reload(ref).getCallerId()).as("callerId du client ignoré").isEqualTo(patient.getId());

        mvc.perform(as(doctor, get("/api/calls/active"))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].callReference").value(ref))
                .andExpect(jsonPath("$[0].direction").value("INCOMING"))
                .andExpect(jsonPath("$[0].token").doesNotExist());
        mvc.perform(as(doctor, post("/api/calls/" + ref + "/accept"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.token").value("jeton-receiver"));
        mvc.perform(as(patient, post("/api/calls/" + ref + "/end"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.callStatus").value("COMPLETED"));

        String history = mvc.perform(as(patient, get("/api/calls/history?callType=AUDIO&direction=OUTGOING")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andReturn().getResponse().getContentAsString();
        assertThat(history).doesNotContain("jeton-").doesNotContain("roomName");
    }

    @Test
    void everyCallEndpointRequiresAToken() throws Exception {
        String ref = ring(CallType.AUDIO);
        for (MockHttpServletRequestBuilder request : new MockHttpServletRequestBuilder[]{
                post("/api/calls/initiate"), post("/api/calls/" + ref + "/accept"), post("/api/calls/" + ref + "/reject"),
                post("/api/calls/" + ref + "/cancel"), post("/api/calls/" + ref + "/end"), post("/api/calls/" + ref + "/token"),
                get("/api/calls/" + ref), get("/api/calls/history"), get("/api/calls/active"),
                post("/api/calls/devices"), post("/api/calls/devices/remove"), post("/api/auth/refresh")}) {
            mvc.perform(request).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        }
        assertThat(reload(ref).getCallStatus()).isEqualTo(CallStatus.RINGING);
    }

    @Test
    void forgedAndExpiredTokensAreRefused() throws Exception {
        Instant now = Instant.now();
        String sub = patient.getId().toString();
        for (String bad : new String[]{
                sign("another-secret-0123456789-abcdefghij", "lobiko", sub, now.plusSeconds(60)),
                sign(SECRET, "autre-emetteur", sub, now.plusSeconds(60)),
                sign(SECRET, "lobiko", sub, now.minusSeconds(120)),
                new com.nimbusds.jwt.PlainJWT(new JWTClaimsSet.Builder().issuer("lobiko").subject(sub).build()).serialize(),
                "n'importe-quoi"}) {
            mvc.perform(get("/api/calls/active").header("Authorization", "Bearer " + bad))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        }
        mvc.perform(get("/api/calls/active").header("Authorization", "Bearer "
                + sign(SECRET, "lobiko", sub, now.plusSeconds(60)))).andExpect(status().isOk());
    }

    private static String sign(String secret, String issuer, String subject, Instant expiry) throws Exception {
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), new JWTClaimsSet.Builder()
                .issuer(issuer).subject(subject).expirationTime(Date.from(expiry)).build());
        jwt.sign(new MACSigner(secret));
        return jwt.serialize();
    }

    @Test
    void strangersCannotSeeOrActOnACall() throws Exception {
        String ref = ring(CallType.AUDIO);
        mvc.perform(as(stranger, get("/api/calls/" + ref))).andExpect(status().isNotFound());
        for (String action : new String[]{"accept", "reject", "cancel", "end", "token"}) {
            mvc.perform(as(stranger, post("/api/calls/" + ref + "/" + action))).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("CALL_NOT_FOUND"));
        }
        mvc.perform(as(patient, post("/api/calls/" + ref + "/accept"))).andExpect(status().isForbidden());
    }

    @Test
    void invalidPayloadsAreRefusedWithoutInternalDetails() throws Exception {
        for (String body : new String[]{"{}", "{\"receiverId\":-1,\"callType\":\"AUDIO\"}",
                "{\"receiverId\":1,\"callType\":\"FAX\"}", "pas du json"}) {
            String response = mvc.perform(as(patient, post("/api/calls/initiate")).content(body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(response).doesNotContain("Exception").doesNotContain("lobiko.com");
        }
        mvc.perform(as(patient, get("/api/calls/history?size=1000"))).andExpect(status().isBadRequest());
        mvc.perform(as(patient, get("/api/calls/history?status=NOPE"))).andExpect(status().isBadRequest());
    }

    @Test
    void registrationCreatesAHashedPatientWhateverTheClientAsks() throws Exception {
        String login = "nouveau-" + UUID.randomUUID();
        String body = mapper.writeValueAsString(Map.of("nom", "Neuf", "prenom", "Nina", "login", login,
                "password", "motdepasse-long", "id_role", doctor.getId_role(), "role", "ADMIN"));
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.role").value("PATIENT"))
                .andExpect(jsonPath("$.token").isNotEmpty()).andExpect(jsonPath("$.password").doesNotExist());
        Utilisateur saved = users.findByLoginIgnoreCase(login).get(0);
        assertThat(saved.getPassword()).startsWith("{bcrypt}");
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict());

        login(login, "motdepasse-long", 200);
        login(login, "mauvais", 401);
        login(login, saved.getPassword(), 401); // l'empreinte lue ailleurs ne permet pas de se connecter
        // Les endpoints existants savent toujours lire ce compte
        mvc.perform(as(user("Ada", "ADMIN"), get("/api/utilisateurs/" + saved.getId()))).andExpect(status().isOk());
    }

    @Test
    void existingAccountsCanLogInAndAreNotModified() throws Exception {
        login(doctor.getLogin().toUpperCase(), "motdepasse-clair", 200);
        login(doctor.getLogin(), "Motdepasse-clair", 401);
        login("inconnu", "motdepasse-clair", 401);
        assertThat(users.findById(doctor.getId()).orElseThrow().getPassword()).isEqualTo("motdepasse-clair");
    }

    @Test
    void repeatedLoginFailuresAreLimited() throws Exception {
        for (int i = 0; i < 10; i++) {
            login("cible-force-brute", "x", 401);
        }
        login("cible-force-brute", "x", 429);
    }

    private void login(String login, String password, int expected) throws Exception {
        // Adresse propre à chaque login : le quota par IP ne doit pas lier les tests entre eux
        mvc.perform(post("/api/auth/login").with(r -> {
                    r.setRemoteAddr("ip-" + login.toLowerCase());
                    return r;
                }).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("login", login, "password", password))))
                .andExpect(status().is(expected));
    }

    @Test
    void otherEndpointsStayPublic() throws Exception {
        for (String path : new String[]{"/api/roles", "/api/medecins", "/api/hopitals",
                "/api/banques", "/api/specialites", "/v3/api-docs", "/actuator/health"}) {
            mvc.perform(get(path)).andExpect(status().isOk());
        }
        mvc.perform(get("/actuator/heapdump")).andExpect(status().isNotFound());
    }

    @Test
    void browserPreflightWorks() throws Exception {
        mvc.perform(options("/api/calls/initiate").header("Origin", "https://exemple.org")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "authorization,content-type"))
                .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", "*"));
    }
}
