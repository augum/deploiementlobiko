package lobiko.com.config;

import jakarta.validation.constraints.*;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("lobiko.jwt")
public record JwtProperties(
        // Facultatif, mais jamais trop court : voir SecurityConfig.jwtKey
        @Pattern(regexp = "\\s*|.{32,}", message = "doit contenir au moins 32 caractères") String secret,
        @DefaultValue("604800") @Min(300) @Max(2592000) long ttlSeconds) {

    public boolean hasSecret() {
        return secret != null && !secret.isBlank();
    }

    @Override
    public String toString() {
        return "JwtProperties[ttlSeconds=" + ttlSeconds + "]";
    }
}
