package lobiko.com.calls;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Sans configuration, l'application démarre ; appels, connexion et gestion des comptes sont refusés. */
@SpringBootTest(properties = {"lobiko.calls.enabled=false", "lobiko.jwt.secret=", "livekit.url=",
        "livekit.api-key=", "livekit.api-secret=", "spring.datasource.url=jdbc:h2:mem:disabled;MODE=MySQL"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CallsDisabledTest {
    @Autowired MockMvc mvc;
    @Autowired ApplicationContext context;

    @Test
    void publicApiWorksAndProtectedRoutesAreDenied() throws Exception {
        assertThat(context.getBeansOfType(CallController.class)).isEmpty();
        // Sans module, aucun jeton ne peut prouver qu'on est administrateur : les comptes sont inaccessibles.
        mvc.perform(get("/api/utilisateurs")).andExpect(status().isForbidden());
        mvc.perform(post("/api/roles")).andExpect(status().isForbidden());
        mvc.perform(get("/api/roles")).andExpect(status().isOk());
        mvc.perform(get("/api/medecins")).andExpect(status().isOk());
        mvc.perform(post("/api/calls/initiate")).andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/login")).andExpect(status().isForbidden());
    }
}
