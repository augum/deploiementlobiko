package lobiko.com.calls;

import lobiko.com.entities.Banque;
import lobiko.com.entities.Hopital;
import lobiko.com.entities.Role;
import lobiko.com.entities.Utilisateur;
import lobiko.com.repositories.BanqueRepository;
import lobiko.com.repositories.HopitalRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Gestion des comptes réservée aux administrateurs, et modification des banques et photos. */
@AutoConfigureMockMvc
class AdminAccessTest extends CallTestBase {
    private static final String NEW_USER =
            "{\"nom\":\"N\",\"prenom\":\"P\",\"login\":\"nouveau\",\"password\":\"motdepasse\",\"id_role\":%d}";

    @Autowired MockMvc mvc;
    @Autowired BanqueRepository banques;
    @Autowired HopitalRepository hopitaux;

    private MockHttpServletRequestBuilder as(Utilisateur user, MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + token(user));
    }

    private MockHttpServletRequestBuilder[] adminRequests() {
        String user = NEW_USER.formatted(doctor.getId_role());
        String role = "{\"libelle\":\"ADMIN\"}";
        return new MockHttpServletRequestBuilder[]{
                get("/api/utilisateurs"),
                get("/api/utilisateurs/" + doctor.getId()),
                post("/api/utilisateurs").contentType(MediaType.APPLICATION_JSON).content(user),
                put("/api/utilisateurs/" + doctor.getId()).contentType(MediaType.APPLICATION_JSON).content(user),
                post("/api/roles").contentType(MediaType.APPLICATION_JSON).content(role),
                put("/api/roles/" + patient.getId_role()).contentType(MediaType.APPLICATION_JSON).content(role)};
    }

    @Test
    void accountsAndRoleChangesAreRefusedToOthers() throws Exception {
        long before = users.count();
        for (MockHttpServletRequestBuilder request : adminRequests()) {
            mvc.perform(request).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        }
        for (Utilisateur user : new Utilisateur[]{patient, doctor}) {
            for (MockHttpServletRequestBuilder request : adminRequests()) {
                mvc.perform(as(user, request)).andExpect(status().isForbidden())
                        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
            }
        }
        assertThat(users.count()).isEqualTo(before);
        assertThat(roles.findById(patient.getId_role()).map(Role::getLibelle)).contains("PATIENT");
    }

    @Test
    void administratorsManageAccountsWithoutSeeingPasswords() throws Exception {
        Utilisateur admin = user("Ada", "ADMIN");
        for (MockHttpServletRequestBuilder request : new MockHttpServletRequestBuilder[]{
                get("/api/utilisateurs"), get("/api/utilisateurs/" + doctor.getId()),
                post("/api/utilisateurs").contentType(MediaType.APPLICATION_JSON)
                        .content(NEW_USER.formatted(doctor.getId_role()))}) {
            String json = mvc.perform(as(admin, request)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(json).contains("login").doesNotContain("password").doesNotContain("motdepasse");
        }
    }

    @Test
    void aRemovedRoleTakesEffectImmediately() throws Exception {
        Utilisateur admin = user("Ada", "ADMIN");
        String token = token(admin);
        admin.setId_role(patient.getId_role());
        users.save(admin);
        mvc.perform(get("/api/utilisateurs").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden());
    }

    @Test
    void updatingABloodBankKeepsNameAndMailApart() throws Exception {
        Long id = banques.save(new Banque(null, "Ancien", 1, 2, "a", "+243", "ancien@x.cd", "Limete")).getId();
        mvc.perform(put("/api/banques/" + id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nom\":\"Nouveau\",\"mail\":\"nouveau@x.cd\",\"adresse\":\"b\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nom").value("Nouveau"))
                .andExpect(jsonPath("$.mail").value("nouveau@x.cd"));
        Banque saved = banques.findById(id).orElseThrow();
        assertThat(saved.getMail()).isEqualTo("nouveau@x.cd");
        assertThat(saved.getLocalisation()).isEqualTo("Limete");
    }

    @Test
    void uploadingAPhotoKeepsTheCommune(@TempDir Path directory) throws Exception {
        Long banque = banques.save(new Banque(null, "B", 1, 2, "a", "+243", "b@x.cd", "Limete")).getId();
        Long hopital = hopitaux.save(new Hopital(null, "H", 1, 2, "a", "+243", "h@x.cd", "Ndjili", "d")).getId();
        MockMultipartFile file = new MockMultipartFile("file", "p.jpeg", "image/jpeg", new byte[]{1, 2, 3});
        // Les services écrivent dans user.dir/uploads : ne pas écraser les vraies photos du projet.
        String previous = System.setProperty("user.dir", directory.toString());
        try {
            mvc.perform(multipart("/api/banques/" + banque).file(file)).andExpect(status().isOk());
            mvc.perform(multipart("/api/hopitals/" + hopital).file(file)).andExpect(status().isOk());
            mvc.perform(get("/api/hopitalsphoto/" + hopital)).andExpect(content().bytes(new byte[]{1, 2, 3}));
        } finally {
            System.setProperty("user.dir", previous);
        }
        assertThat(Files.exists(directory.resolve("uploads/banque" + banque + ".jpeg"))).isTrue();
        assertThat(banques.findById(banque).orElseThrow().getLocalisation()).isEqualTo("Limete");
        assertThat(hopitaux.findById(hopital).orElseThrow().getLocalisation()).isEqualTo("Ndjili");
    }
}
