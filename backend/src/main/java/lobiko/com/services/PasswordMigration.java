package lobiko.com.services;

import lobiko.com.config.ConditionalOnCalls;
import lobiko.com.entities.Utilisateur;
import lobiko.com.repositories.UtilisateurRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * Hache au démarrage les mots de passe encore en clair. Irréversible, mais sans effet pour
 * les utilisateurs : ils gardent le même mot de passe. Sans danger à relancer, et la connexion
 * fonctionne pendant la conversion. Limité au module qui sait vérifier les empreintes.
 */
@Slf4j
@Component
@ConditionalOnCalls
@RequiredArgsConstructor
public class PasswordMigration implements ApplicationRunner {
    /** Empreinte BCrypt sans préfixe, d'origine inconnue : la hacher de nouveau la détruirait. */
    private static final Pattern RAW_BCRYPT = Pattern.compile("\\$2[abxy]?\\$\\d\\d\\$.{53}");

    private final UtilisateurRepository users;
    private final PasswordHasher hasher;

    @Override
    public void run(ApplicationArguments args) {
        int converted = 0;
        int skipped = 0;
        for (Utilisateur user : users.findAll()) {
            String stored = user.getPassword();
            if (stored == null || stored.isBlank() || hasher.isHashed(stored)) {
                continue;
            }
            if (hasher.isTooLong(stored) || RAW_BCRYPT.matcher(stored).matches()) {
                log.warn("Mot de passe de l'utilisateur {} non converti : à redéfinir par un administrateur", user.getId());
                skipped++;
                continue;
            }
            try {
                // Sans effet si le mot de passe a changé depuis la lecture.
                converted += users.replacePassword(user.getId(), stored, hasher.hash(stored));
            } catch (RuntimeException e) {
                log.error("Mot de passe de l'utilisateur {} non converti, nouvel essai au prochain démarrage : {}",
                        user.getId(), e.getClass().getSimpleName());
                skipped++;
            }
        }
        if (converted + skipped > 0) {
            log.info("Mots de passe hachés : {}, non convertis : {}", converted, skipped);
        }
    }
}
