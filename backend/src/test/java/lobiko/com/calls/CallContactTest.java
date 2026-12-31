package lobiko.com.calls;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lobiko.com.entities.*;
import lobiko.com.enums.CallContactType;
import lobiko.com.enums.CallStatus;
import lobiko.com.repositories.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Appel d'une fiche (médecin, hôpital, banque de sang) sans jamais révéler son numéro. */
@AutoConfigureMockMvc
class CallContactTest extends CallTestBase {
    private static final String TEL = "+243890013777";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired CallContactRepository links;
    @Autowired MedecinRepository medecins;
    @Autowired HopitalRepository hopitaux;
    @Autowired BanqueRepository banques;
    @Autowired SpecialiteRepository specialites;
    @Autowired MedecinSpecialisationRepository medecinSpecialites;
    @Autowired HopitalSpecialisationRepository hopitalSpecialites;

    Utilisateur admin;
    Map<CallContactType, Long> ids;
    static final Map<CallContactType, String> NAMES = Map.of(CallContactType.MEDECIN, "Dr Jean Kasa",
            CallContactType.HOPITAL, "Saint Joseph", CallContactType.BANQUE, "Banque Limete");

    @BeforeEach
    void setUpContacts() {
        links.deleteAll();
        admin = user("Ada", "ADMIN");
        Medecin m = new Medecin();
        m.setPrenom("Jean");
        m.setNom("Kasa");
        m.setTel(TEL);
        ids = Map.of(CallContactType.MEDECIN, medecins.save(m).getId(),
                CallContactType.HOPITAL, hopitaux.save(
                        new Hopital(null, "Saint Joseph", 1, 2, "a", TEL, "h@x.cd", "Limete", "d")).getId(),
                CallContactType.BANQUE, banques.save(
                        new Banque(null, "Banque Limete", 1, 2, "a", TEL, "b@x.cd", "Limete")).getId());
    }

    private ResultActions as(Utilisateur user, MockHttpServletRequestBuilder request, String body) throws Exception {
        request.header("Authorization", "Bearer " + token(user)).contentType(MediaType.APPLICATION_JSON);
        return mvc.perform(body == null ? request : request.content(body));
    }

    private String path(CallContactType type) {
        return "/api/calls/contacts/" + type + "/" + ids.get(type);
    }

    private void link(CallContactType type, Utilisateur account) throws Exception {
        as(admin, put(path(type)), "{\"utilisateurId\":" + account.getId() + "}").andExpect(status().isOk());
    }

    private ResultActions call(CallContactType type, Long id) throws Exception {
        return as(patient, post("/api/calls/initiate"),
                "{\"contactType\":\"" + type + "\",\"contactId\":" + id + ",\"callType\":\"AUDIO\"}");
    }

    @ParameterizedTest
    @EnumSource(CallContactType.class)
    void aPatientCallsAContactWithoutKnowingWhoAnswers(CallContactType type) throws Exception {
        link(type, doctor);
        JsonNode access = mapper.readTree(call(type, ids.get(type)).andExpect(status().isOk())
                .andExpect(jsonPath("$.callStatus").value("RINGING")).andReturn().getResponse().getContentAsString());
        String ref = access.get("callReference").asText();
        assertThat(reload(ref).getReceiverId()).isEqualTo(doctor.getId());

        as(doctor, get("/api/calls/active"), null).andExpect(jsonPath("$[0].direction").value("INCOMING"))
                .andExpect(jsonPath("$[0].peerDisplayName").value("Paul Test"));
        as(doctor, post("/api/calls/" + ref + "/accept"), null).andExpect(status().isOk());
        as(patient, post("/api/calls/" + ref + "/end"), null).andExpect(status().isOk());

        String history = as(patient, get("/api/calls/history"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].peerDisplayName").value(NAMES.get(type)))
                .andExpect(jsonPath("$.content[0].contactType").value(type.name()))
                .andExpect(jsonPath("$.content[0].contactId").value(ids.get(type)))
                .andReturn().getResponse().getContentAsString();
        assertThat(history).doesNotContain(TEL).doesNotContain("\"tel\"").doesNotContain("Diane");
    }

    @ParameterizedTest
    @EnumSource(CallContactType.class)
    void unlinkedAndUnknownContactsAreRefusedWithoutCreatingACall(CallContactType type) throws Exception {
        call(type, ids.get(type)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("RECEIVER_UNAVAILABLE"));
        call(type, 999_999L).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RECEIVER_NOT_FOUND"));
        assertThat(calls.count()).isZero();
    }

    @Test
    void existingRulesStillApplyToContacts() throws Exception {
        link(CallContactType.HOPITAL, patient);
        call(CallContactType.HOPITAL, ids.get(CallContactType.HOPITAL)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CANNOT_CALL_SELF"));
        link(CallContactType.HOPITAL, user("Pia", "PATIENT"));
        call(CallContactType.HOPITAL, ids.get(CallContactType.HOPITAL)).andExpect(status().isForbidden());
        link(CallContactType.HOPITAL, doctor);
        link(CallContactType.BANQUE, doctor);
        call(CallContactType.HOPITAL, ids.get(CallContactType.HOPITAL)).andExpect(status().isOk());
        as(stranger, post("/api/calls/initiate"), "{\"contactType\":\"BANQUE\",\"contactId\":"
                + ids.get(CallContactType.BANQUE) + ",\"callType\":\"AUDIO\"}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RECEIVER_BUSY"));
        assertThat(calls.findAll()).hasSize(1).allMatch(c -> c.getCallStatus() == CallStatus.RINGING);
    }

    @Test
    void theDestinationMustBeUnambiguous() throws Exception {
        for (String target : new String[]{"\"contactType\":\"MEDECIN\"", "\"contactId\":1",
                "\"receiverId\":1,\"contactType\":\"MEDECIN\",\"contactId\":1", "\"receiverId\":1,\"contactId\":1",
                "\"contactType\":\"PHARMACIE\",\"contactId\":1", "\"contactType\":\"MEDECIN\",\"contactId\":-1"}) {
            as(patient, post("/api/calls/initiate"), "{\"callType\":\"AUDIO\"," + target + "}")
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
    }

    @Test
    void onlyAdministratorsManageLinks() throws Exception {
        String body = "{\"utilisateurId\":" + stranger.getId() + "}";
        String path = path(CallContactType.MEDECIN);
        mvc.perform(get("/api/calls/contacts")).andExpect(status().isUnauthorized());
        mvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isUnauthorized());
        for (Utilisateur user : new Utilisateur[]{patient, doctor}) {
            as(user, put(path), body).andExpect(status().isForbidden());
            as(user, get(path), null).andExpect(status().isForbidden());
            as(user, delete(path), null).andExpect(status().isForbidden());
        }
        assertThat(links.count()).isZero();

        as(admin, put(path), "{\"utilisateurId\":999999}").andExpect(status().isNotFound());
        as(admin, put(path), "{}").andExpect(status().isBadRequest());
        as(admin, put("/api/calls/contacts/MEDECIN/999999"), body).andExpect(status().isNotFound());
        as(admin, put("/api/calls/contacts/AUTRE/1"), body).andExpect(status().isBadRequest());
        link(CallContactType.MEDECIN, stranger);
        link(CallContactType.MEDECIN, doctor); // remplace, sans doublon
        as(admin, get(path), null).andExpect(jsonPath("$.utilisateurId").value(doctor.getId()));

        as(patient, get("/api/calls/contacts"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].contactType").value("MEDECIN"))
                .andExpect(jsonPath("$[0].contactId").value(ids.get(CallContactType.MEDECIN)))
                .andExpect(jsonPath("$[0].utilisateurId").doesNotExist());
        as(admin, delete(path), null).andExpect(status().isNoContent());
        as(patient, get("/api/calls/contacts"), null).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void phoneNumbersAreNeverReturnedByTheDirectory() throws Exception {
        Specialite s = specialites.save(new Specialite(null, "Cardiologie"));
        medecinSpecialites.save(new MedecinSpecialite(null, ids.get(CallContactType.MEDECIN), s.getId(), null, null));
        hopitalSpecialites.save(new HopitalSpecialisation(null, ids.get(CallContactType.HOPITAL), s.getId(), null, null));
        for (String path : new String[]{"/api/medecins", "/api/hopitals", "/api/banques",
                "/api/hopitals/" + ids.get(CallContactType.HOPITAL),
                "/api/medecinspecialites", "/api/medecinspecialites/" + s.getId(),
                "/api/hopitalspecialites", "/api/hopitalspecialites/" + s.getId()}) {
            String json = mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(json).as(path).contains("\"nom\"").doesNotContain("\"tel\"").doesNotContain("890013777");
        }
        assertThat(medecins.findById(ids.get(CallContactType.MEDECIN)).orElseThrow().toString()).doesNotContain(TEL);
        assertThat(hopitaux.findAll().toString() + banques.findAll()).doesNotContain(TEL);
    }

    @Test
    void savingAProfileWithoutItsNumberKeepsTheStoredOne() throws Exception {
        Long medecin = ids.get(CallContactType.MEDECIN);
        Long hopital = ids.get(CallContactType.HOPITAL);
        for (String tel : new String[]{"", ",\"tel\":null", ",\"tel\":\" \""}) {
            for (String path : new String[]{"/api/medecins/" + medecin, "/api/hopitals/" + hopital}) {
                mvc.perform(put(path).contentType(MediaType.APPLICATION_JSON).content("{\"nom\":\"N\"" + tel + "}"))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.tel").doesNotExist());
            }
        }
        assertThat(medecins.findById(medecin).orElseThrow().getTel()).isEqualTo(TEL);
        assertThat(hopitaux.findById(hopital).orElseThrow().getTel()).isEqualTo(TEL);

        mvc.perform(put("/api/medecins/" + medecin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nom\":\"N\",\"tel\":\"+243811111111\"}")).andExpect(status().isOk());
        assertThat(medecins.findById(medecin).orElseThrow().getTel()).isEqualTo("+243811111111");
        mvc.perform(post("/api/banques").contentType(MediaType.APPLICATION_JSON)
                .content("{\"nom\":\"Neuve\",\"tel\":\"+243822222222\"}")).andExpect(status().isOk());
        assertThat(banques.findAll()).anyMatch(b -> "+243822222222".equals(b.getTel()));
    }
}
