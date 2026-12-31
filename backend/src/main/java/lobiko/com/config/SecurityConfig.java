package lobiko.com.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lobiko.com.dtos.CallErrorDto;
import lobiko.com.entities.Role;
import lobiko.com.entities.Utilisateur;
import lobiko.com.exceptions.CallErrorCode;
import lobiko.com.repositories.RoleRepository;
import lobiko.com.repositories.UtilisateurRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

/**
 * Connexion et gestion des comptes fonctionnent même quand les appels sont désactivés.
 * Protège /api/calls, /api/auth, la gestion des comptes (/api/utilisateurs) et la
 * modification des rôles, réservées aux administrateurs. Aucune chaîne ne correspond
 * aux autres URL, qui restent publiques.
 */
@Slf4j
@Configuration
@EnableConfigurationProperties(JwtProperties.class)
public class SecurityConfig {
    public static final String JWT_ISSUER = "lobiko";
    private static final DefaultBearerTokenResolver BEARER = new DefaultBearerTokenResolver();
    private static final String[] PROTECTED_PATHS = {"/api/calls", "/api/calls/**", "/api/auth/**",
            "/api/utilisateurs", "/api/utilisateurs/**", "/api/roles", "/api/roles/**"};
    private static final String[] CALL_PATHS = {"/api/calls", "/api/calls/**"};
    private static final String ROLE_ADMIN = "ADMIN";

    private final boolean callsEnabled;

    public SecurityConfig(@Value("${lobiko.calls.enabled:false}") String callsEnabled) {
        this.callsEnabled = "true".equalsIgnoreCase(callsEnabled); // même règle que @ConditionalOnCalls
    }

    @Bean
    public SecurityFilterChain apiSecurity(HttpSecurity http, ObjectMapper mapper,
                                           UtilisateurRepository users, RoleRepository roles) throws Exception {
        if (!callsEnabled) {
            http.authorizeHttpRequests(a -> a
                    .requestMatchers(HttpMethod.GET, "/api/calls/availability").authenticated()
                    .requestMatchers(CALL_PATHS).denyAll());
        }
        return http
                .securityMatcher(PROTECTED_PATHS)
                .csrf(AbstractHttpConfigurer::disable) // API sans cookie ni session
                .cors(c -> c.configurationSource(request -> cors()))
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers(HttpMethod.POST, "/api/auth/login", "/api/auth/register").permitAll()
                        // Authentifié par la signature LiveKit dans le contrôleur
                        .requestMatchers(HttpMethod.POST, "/api/calls/webhooks/livekit").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/roles").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/calls/contacts").authenticated()
                        // Les droits dépendent du libellé du rôle : le modifier revient à attribuer des droits.
                        .requestMatchers("/api/utilisateurs", "/api/utilisateurs/**", "/api/roles", "/api/roles/**",
                                "/api/calls/contacts/**")
                        .access((user, context) -> new AuthorizationDecision(isAdmin(user.get(), users, roles)))
                        .anyRequest().authenticated())
                // Le webhook porte un jeton LiveKit, pas un jeton Lobiko : le filtre JWT doit l'ignorer.
                .oauth2ResourceServer(o -> o
                        .bearerTokenResolver(SecurityConfig::resolveToken)
                        .jwt(Customizer.withDefaults())
                        .authenticationEntryPoint((req, res, e) -> write(mapper, req, res, CallErrorCode.UNAUTHENTICATED)))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> write(mapper, req, res, CallErrorCode.UNAUTHENTICATED))
                        .accessDeniedHandler((req, res, ex) -> write(mapper, req, res,
                                !callsEnabled && req.getRequestURI().startsWith("/api/calls")
                                        ? CallErrorCode.CALLS_DISABLED : CallErrorCode.FORBIDDEN)))
                .build();
    }

    /**
     * Clé de signature des sessions. Sans JWT_SECRET, une clé aléatoire est créée à chaque
     * démarrage : tout aussi sûre, mais les utilisateurs doivent se reconnecter après un redémarrage.
     */
    @Bean
    public SecretKey jwtKey(JwtProperties properties) {
        byte[] key;
        if (properties.hasSecret()) {
            key = properties.secret().getBytes(StandardCharsets.UTF_8);
        } else if (callsEnabled) {
            throw new IllegalStateException("JWT_SECRET est obligatoire quand CALLS_ENABLED=true");
        } else {
            log.warn("JWT_SECRET absent : les sessions seront perdues à chaque redémarrage");
            key = new byte[32];
            new SecureRandom().nextBytes(key);
        }
        return new SecretKeySpec(key, "HmacSHA256");
    }

    @Bean
    public JwtEncoder jwtEncoder(SecretKey jwtKey) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(jwtKey));
    }

    @Bean
    public JwtDecoder jwtDecoder(SecretKey jwtKey) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(jwtKey)
                .macAlgorithm(MacAlgorithm.HS256).build();
        OAuth2TokenValidator<Jwt> validator = JwtValidators.createDefaultWithIssuer(JWT_ISSUER);
        decoder.setJwtValidator(validator);
        return decoder;
    }

    @Bean
    public BCryptPasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /** Rôle relu en base à chaque requête : un droit retiré cesse aussitôt, sans attendre la fin du jeton. */
    private static boolean isAdmin(Authentication user, UtilisateurRepository users, RoleRepository roles) {
        if (!(user instanceof JwtAuthenticationToken) || !user.isAuthenticated()) {
            return false;
        }
        return users.findById(Long.valueOf(user.getName()))
                .map(Utilisateur::getId_role)
                .flatMap(roles::findById)
                .map(Role::getLibelle)
                .map(libelle -> ROLE_ADMIN.equalsIgnoreCase(libelle.trim().replaceFirst("(?i)^ROLE_", "").trim()))
                .orElse(false);
    }

    /**
     * Même politique que les contrôleurs (@CrossOrigin("*")), sans cookies. Déclarée ici pour que
     * le navigateur puisse lire un refus même quand le contrôleur est désactivé.
     */
    private static CorsConfiguration cors() {
        CorsConfiguration cors = new CorsConfiguration().applyPermitDefaultValues();
        cors.addAllowedMethod(HttpMethod.PUT);
        cors.addAllowedMethod(HttpMethod.DELETE);
        return cors;
    }

    private static String resolveToken(HttpServletRequest request) {
        String path = request.getRequestURI();
        boolean isPublic = path.endsWith("/api/calls/webhooks/livekit")
                || path.endsWith("/api/auth/login") || path.endsWith("/api/auth/register");
        return isPublic ? null : BEARER.resolve(request);
    }

    private static void write(ObjectMapper mapper, HttpServletRequest request, HttpServletResponse response,
                              CallErrorCode code) throws IOException {
        response.setStatus(code.status().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        mapper.writeValue(response.getWriter(), CallErrorDto.of(code, request.getRequestURI()));
    }
}
