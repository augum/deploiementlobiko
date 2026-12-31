package lobiko.com.calls;

import lobiko.com.dtos.LoginRequestDto;
import lobiko.com.dtos.UtilisateurRequestDto;
import lobiko.com.entities.Utilisateur;
import lobiko.com.exceptions.CallErrorCode;
import lobiko.com.services.PasswordMigration;
import lobiko.com.services.UtilsateurService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Aucun mot de passe ne reste en clair, et chacun garde le sien. */
class PasswordMigrationTest extends CallTestBase {
    @Autowired PasswordMigration migration;
    @Autowired UtilsateurService accounts;

    private Utilisateur stored(String password) {
        Utilisateur u = user("Zoe", "USER");
        u.setPassword(password);
        return users.save(u);
    }

    private String password(Utilisateur u) {
        return users.findById(u.getId()).orElseThrow().getPassword();
    }

    private Long login(Utilisateur u, String password) {
        return auth.login(new LoginRequestDto(u.getLogin(), password), "ip-" + u.getId()).getId();
    }

    @Test
    void existingPasswordsAreHashedAndStillWork() {
        Utilisateur accented = stored(" Mot de passé $1 ");
        migration.run(null);
        assertThat(password(doctor)).startsWith("{bcrypt}").doesNotContain("motdepasse");
        assertThat(password(doctor)).as("sel propre à chaque compte").isNotEqualTo(password(patient));
        assertThat(login(doctor, "motdepasse-clair")).isEqualTo(doctor.getId());
        assertThat(login(accented, " Mot de passé $1 ")).isEqualTo(accented.getId());
        assertRefused(CallErrorCode.INVALID_CREDENTIALS, () -> login(doctor, "mauvais"));
        assertRefused(CallErrorCode.INVALID_CREDENTIALS, () -> login(doctor, password(doctor)));
    }

    @Test
    void runningTwiceChangesNothing() {
        migration.run(null);
        String first = password(doctor);
        migration.run(null);
        assertThat(password(doctor)).isEqualTo(first);
    }

    @Test
    void valuesThatCannotBeConvertedAreLeftUntouched() {
        String raw = "$2a$10$" + "a".repeat(53);
        Utilisateur foreignHash = stored(raw);
        Utilisateur tooLong = stored("é".repeat(40));
        Utilisateur none = stored(null);
        migration.run(null);
        assertThat(password(foreignHash)).isEqualTo(raw);
        assertThat(password(tooLong)).isEqualTo("é".repeat(40));
        assertThat(login(tooLong, "é".repeat(40))).isEqualTo(tooLong.getId());
        assertThat(password(none)).isNull();
        assertThat(password(doctor)).startsWith("{bcrypt}");
    }

    @Test
    void aPasswordChangedMeanwhileIsNotOverwritten() {
        assertThat(users.replacePassword(doctor.getId(), "ancien", "{bcrypt}x")).isZero();
        assertThat(password(doctor)).isEqualTo("motdepasse-clair");
    }

    @Test
    void accountsManagedByAnAdministratorAreHashed() {
        UtilisateurRequestDto request = new UtilisateurRequestDto(null, "N", null, "P", "zoe-admin", "premier-mdp",
                doctor.getId_role());
        Utilisateur created = users.findById(accounts.save(request).getId()).orElseThrow();
        assertThat(created.getPassword()).startsWith("{bcrypt}");
        assertThat(login(created, "premier-mdp")).isEqualTo(created.getId());

        request.setPassword("");
        accounts.update(created.getId(), request);
        assertThat(password(created)).as("mot de passe vide : conservé").isEqualTo(created.getPassword());

        request.setPassword("second-mdp");
        accounts.update(created.getId(), request);
        assertThat(password(created)).startsWith("{bcrypt}");
        assertThat(login(created, "second-mdp")).isEqualTo(created.getId());

        request.setPassword("x".repeat(73));
        assertThatThrownBy(() -> accounts.update(created.getId(), request)).isInstanceOf(ResponseStatusException.class);
    }
}
