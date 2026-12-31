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
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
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

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Protège /api/calls, /api/auth, la gestion des comptes (/api/utilisateurs) et la
 * modification des rôles, réservées aux administrateurs. Aucune chaîne ne correspond
 * aux autres URL, qui restent publiques.
 */
@Configuration
public class SecurityConfig {
    public static final String JWT_ISSUER = "lobiko";
    private static final DefaultBearerTokenResolver BEARER = new DefaultBearerTokenResolver();
    private static final String[] PROTECTED_PATHS = {"/api/calls", "/api/calls/**", "/api/auth/**",
            "/api/utilisateurs", "/api/utilisateurs/**", "/api/roles", "/api/roles/**"};
    private static final String ROLE_ADMIN = "ADMIN";

    @Bean
    @ConditionalOnCalls
    public SecurityFilterChain callsSecurity(HttpSecurity http, ObjectMapper mapper,
                                             UtilisateurRepository users, RoleRepository roles) throws Exception {
        return http
                .securityMatcher(PROTECTED_PATHS)
                .csrf(AbstractHttpConfigurer::disable) // API sans cookie ni session
                .cors(Customizer.withDefaults())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers(HttpMethod.POST, "/api/auth/login", "/api/auth/register").permitAll()
                        // Authentifié par la signature LiveKit dans le contrôleur
                        .requestMatchers(HttpMethod.POST, "/api/calls/webhooks/livekit").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/roles").permitAll()
                        // Les droits dépendent du libellé du rôle : le modifier revient à attribuer des droits.
                        .requestMatchers("/api/utilisateurs", "/api/utilisateurs/**", "/api/roles", "/api/roles/**")
                        .access((user, context) -> new AuthorizationDecision(isAdmin(user.get(), users, roles)))
                        .anyRequest().authenticated())
                // Le webhook porte un jeton LiveKit, pas un jeton Lobiko : le filtre JWT doit l'ignorer.
                .oauth2ResourceServer(o -> o
                        .bearerTokenResolver(SecurityConfig::resolveToken)
                        .jwt(Customizer.withDefaults())
                        .authenticationEntryPoint((req, res, e) -> write(mapper, req, res, CallErrorCode.UNAUTHENTICATED)))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> write(mapper, req, res, CallErrorCode.UNAUTHENTICATED))
                        .accessDeniedHandler((req, res, ex) -> write(mapper, req, res, CallErrorCode.FORBIDDEN)))
                .build();
    }

    /** Module désactivé : tout est refusé. Évite aussi que Spring Boot verrouille l'API existante. */
    @Bean
    @ConditionalOnProperty(
            name = "lobiko.calls.enabled", havingValue = "false", matchIfMissing = true)
    public SecurityFilterChain callsDisabledSecurity(HttpSecurity http) throws Exception {
        return http
                .securityMatcher(PROTECTED_PATHS)
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .authorizeHttpRequests(a -> a
                        .requestMatchers(HttpMethod.GET, "/api/roles").permitAll()
                        .anyRequest().denyAll())
                .build();
    }

    @Bean
    @ConditionalOnCalls
    public JwtEncoder jwtEncoder(JwtProperties properties) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key(properties)));
    }

    @Bean
    @ConditionalOnCalls
    public JwtDecoder jwtDecoder(JwtProperties properties) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key(properties))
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

    private static SecretKey key(JwtProperties properties) {
        return new SecretKeySpec(properties.secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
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
