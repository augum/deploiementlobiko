package lobiko.com.calls;

import com.fasterxml.jackson.databind.ObjectMapper;
import lobiko.com.config.SecurityConfig;
import lobiko.com.entities.Role;
import lobiko.com.entities.Utilisateur;
import lobiko.com.repositories.RoleRepository;
import lobiko.com.repositories.UtilisateurRepository;
import lobiko.com.services.PasswordHasher;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import lobiko.com.web.CallController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Appels désactivés et rien de configuré : connexion et gestion des comptes restent disponibles et protégées. */
@SpringBootTest(properties = {"lobiko.calls.enabled=false", "lobiko.jwt.secret=", "livekit.url=",
        "livekit.api-key=", "livekit.api-secret=", "spring.datasource.url=jdbc:h2:mem:disabled;MODE=MySQL"},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CallsDisabledTest {
    @Autowired MockMvc mvc;
    @Autowired ApplicationContext context;
    @Autowired ObjectMapper mapper;
    @Autowired UtilisateurRepository users;
    @Autowired RoleRepository roles;
    @Autowired PasswordHasher hasher;
    @Autowired JwtEncoder jwtEncoder;
    @Autowired TestRestTemplate http;

    private String login(String role) throws Exception {
        Utilisateur user = new Utilisateur();
        user.setPrenom(role);
        user.setLogin(role + "-" + UUID.randomUUID());
        user.setPassword(hasher.hash("motdepasse"));
        user.setId_role(roles.save(new Role(null, role)).getId());
        users.save(user);
        String json = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("login", user.getLogin(), "password", "motdepasse"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + mapper.readTree(json).get("token").asText();
    }

    @Test
    void accountsStayAvailableToAdministratorsOnly() throws Exception {
        String admin = login("ADMIN");
        mvc.perform(get("/api/utilisateurs").header("Authorization", admin)).andExpect(status().isOk());
        for (String role : new String[]{"USER", "PATIENT"}) {
            mvc.perform(get("/api/utilisateurs").header("Authorization", login(role)))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }
        mvc.perform(get("/api/utilisateurs")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/roles")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/roles")).andExpect(status().isOk());
        mvc.perform(get("/api/medecins")).andExpect(status().isOk());
    }

    @Test
    void invalidAndExpiredTokensAreRefused() throws Exception {
        Instant past = Instant.now().minusSeconds(7200);
        String expired = jwtEncoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),
                JwtClaimsSet.builder().issuer(SecurityConfig.JWT_ISSUER).subject("1")
                        .issuedAt(past).expiresAt(past.plusSeconds(3600)).build())).getTokenValue();
        for (String token : new String[]{expired, "invalide"}) {
            mvc.perform(get("/api/utilisateurs").header("Authorization", "Bearer " + token))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.status").value(401))
                    .andExpect(jsonPath("$.message").isNotEmpty());
        }
    }

    @Test
    void callsAreRefused() throws Exception {
        assertThat(context.getBeansOfType(CallController.class)).isEmpty();
        mvc.perform(post("/api/calls/initiate")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/calls/webhooks/livekit")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/calls/active").header("Authorization", login("ADMIN")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CALLS_DISABLED"));
        mvc.perform(get("/api/calls/availability")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/calls/availability").header("Authorization", login("USER")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.code").value("CALLS_DISABLED"));
        // Sans en-tête CORS, le navigateur cacherait le refus à l'application web.
        mvc.perform(get("/api/calls/history").header("Origin", "https://exemple.org")
                        .header("Authorization", "Bearer invalide"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Access-Control-Allow-Origin", "*"));
        for (String method : new String[]{"GET", "POST", "PUT"}) {
            mvc.perform(options("/api/utilisateurs/1").header("Origin", "https://exemple.org")
                            .header("Access-Control-Request-Method", method)
                            .header("Access-Control-Request-Headers", "authorization,content-type"))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void browsersGetJsonErrorsInsteadOfTheWhitelabelPage() {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.TEXT_HTML));
        for (String path : new String[]{"/api/utilisateurs", "/api/inexistant", "/error"}) {
            ResponseEntity<String> response = http.exchange(path, HttpMethod.GET, new HttpEntity<>(headers), String.class);
            assertThat(response.getStatusCode().value()).isEqualTo(path.endsWith("utilisateurs") ? 401 : 404);
            assertThat(response.getHeaders().getContentType()).matches(MediaType.APPLICATION_JSON::isCompatibleWith);
            assertThat(response.getBody()).contains("\"status\"", "\"message\"").doesNotContain("Whitelabel", "trace");
        }
    }
}
