package lobiko.com.services;

import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Seul endroit où les mots de passe sont hachés et vérifiés. Format en base : {bcrypt}empreinte. */
@Component
@RequiredArgsConstructor
public class PasswordHasher {
    private static final String PREFIX = "{bcrypt}";
    /** Au-delà, BCrypt ignore la fin du mot de passe. */
    private static final int MAX_BYTES = 72;

    private final BCryptPasswordEncoder encoder;

    public boolean isTooLong(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES;
    }

    public String hash(String password) {
        return PREFIX + encoder.encode(password);
    }

    public boolean isHashed(String stored) {
        return stored.startsWith(PREFIX);
    }

    public boolean matches(String given, String stored) {
        if (stored == null || stored.isBlank()) {
            return false;
        }
        if (isHashed(stored)) {
            return encoder.matches(given, stored.substring(PREFIX.length()));
        }
        // Compte pas encore converti par PasswordMigration
        return MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8), stored.getBytes(StandardCharsets.UTF_8));
    }
}
