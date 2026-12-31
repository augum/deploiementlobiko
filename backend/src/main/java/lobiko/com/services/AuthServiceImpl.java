package lobiko.com.services;

import lobiko.com.config.JwtProperties;
import lobiko.com.config.SecurityConfig;
import lobiko.com.dtos.AuthResponseDto;
import lobiko.com.dtos.LoginRequestDto;
import lobiko.com.dtos.RegisterRequestDto;
import lobiko.com.entities.Role;
import lobiko.com.entities.Utilisateur;
import lobiko.com.exceptions.CallErrorCode;
import lobiko.com.exceptions.CallException;
import lobiko.com.repositories.RoleRepository;
import lobiko.com.repositories.UtilisateurRepository;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;

/**
 * Connexion des utilisateurs existants et inscription des patients.
 */
@Service
public class AuthServiceImpl implements AuthService {
    private final UtilisateurRepository users;
    private final RoleRepository roles;
    private final TransactionTemplate transaction;
    private final PasswordHasher hasher;
    private final JwtEncoder jwtEncoder;
    private final JwtProperties properties;
    private final RateLimiter rateLimiter = new RateLimiter();
    private final String dummyHash;

    public AuthServiceImpl(UtilisateurRepository users, RoleRepository roles, PlatformTransactionManager transactionManager,
                           PasswordHasher hasher, JwtEncoder jwtEncoder, JwtProperties properties) {
        this.users = users;
        this.roles = roles;
        this.transaction = new TransactionTemplate(transactionManager);
        // Après l'attente du verrou, on doit voir l'inscription validée par l'autre transaction.
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.hasher = hasher;
        this.jwtEncoder = jwtEncoder;
        this.properties = properties;
        this.dummyHash = hasher.hash("compte-inexistant");
    }

    @Override
    public AuthResponseDto login(LoginRequestDto requestDto, String clientIp) {
        String login = requestDto.getLogin().trim();
        limit("login-ip:" + clientIp, 50, Duration.ofMinutes(5));
        limit("login:" + clientIp + ":" + login.toLowerCase(Locale.ROOT), 10, Duration.ofMinutes(5));

        List<Utilisateur> candidates = users.findByLoginIgnoreCase(login);
        if (candidates.isEmpty()) {
            hasher.matches(requestDto.getPassword(), dummyHash); // même durée que pour un compte existant
        }
        // La base n'impose pas l'unicité des logins : on refuse toute ambiguïté.
        List<Utilisateur> matches = candidates.stream()
                .filter(u -> hasher.matches(requestDto.getPassword(), u.getPassword()))
                .toList();
        if (matches.size() != 1) {
            throw new CallException(CallErrorCode.INVALID_CREDENTIALS);
        }
        return issue(matches.get(0));
    }

    @Override
    public AuthResponseDto register(RegisterRequestDto requestDto, String clientIp) {
        limit("register:" + clientIp, 10, Duration.ofHours(1));
        if (hasher.isTooLong(requestDto.getPassword())) {
            throw new CallException(CallErrorCode.INVALID_REQUEST);
        }
        String login = requestDto.getLogin().trim();
        String hash = hasher.hash(requestDto.getPassword());
        Long roleId = patientRoleId();
        Utilisateur saved = transaction.execute(status -> {
            roles.lockById(roleId); // sérialise les inscriptions : pas deux fois le même login
            if (!users.findByLoginIgnoreCase(login).isEmpty()) {
                throw new CallException(CallErrorCode.LOGIN_ALREADY_USED);
            }
            Utilisateur user = new Utilisateur();
            user.setNom(requestDto.getNom().trim());
            user.setPostnom(requestDto.getPostnom() == null ? null : requestDto.getPostnom().trim());
            user.setPrenom(requestDto.getPrenom().trim());
            user.setLogin(login);
            user.setPassword(hash);
            user.setId_role(roleId);
            return users.save(user);
        });
        return issue(saved);
    }

    @Override
    public AuthResponseDto refresh(Long userId) {
        return issue(users.findById(userId).orElseThrow(() -> new CallException(CallErrorCode.UNAUTHENTICATED)));
    }

    private Long patientRoleId() {
        return transaction.execute(status -> {
            List<Role> existing = roles.findByLibelleIgnoreCaseOrderById(ROLE_PATIENT);
            return existing.isEmpty() ? roles.save(new Role(null, ROLE_PATIENT)).getId() : existing.get(0).getId();
        });
    }

    private void limit(String key, int max, Duration window) {
        if (!rateLimiter.tryAcquire(key, max, window)) {
            throw new CallException(CallErrorCode.TOO_MANY_REQUESTS);
        }
    }

    private AuthResponseDto issue(Utilisateur user) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant expiresAt = now.plusSeconds(properties.ttlSeconds());
        String token = jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(),
                JwtClaimsSet.builder()
                        .issuer(SecurityConfig.JWT_ISSUER)
                        .subject(user.getId().toString())
                        .issuedAt(now)
                        .expiresAt(expiresAt)
                        .build())).getTokenValue();
        String role = user.getId_role() == null ? null
                : roles.findById(user.getId_role()).map(Role::getLibelle).orElse(null);
        return new AuthResponseDto(token, expiresAt, user.getId(), user.getNom(), user.getPrenom(), role);
    }
}
