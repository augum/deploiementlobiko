package lobiko.com.config;

import jakarta.validation.constraints.*;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * @param url           URL publique donnée à l'application mobile (wss://...)
 * @param apiUrl        URL utilisée par le backend ; déduite de {@code url} si vide
 * @param webhookKey    clé LiveKit qui signe les webhooks ; {@code apiKey} si vide
 * @param webhookSecret secret associé à {@code webhookKey} ; {@code apiSecret} si vide
 */
@Validated
@ConfigurationProperties("livekit")
public record LiveKitProperties(
        @NotBlank @Pattern(regexp = "wss?://.+", message = "doit commencer par wss:// (ou ws:// en local)") String url,
        @DefaultValue("") String apiUrl,
        @NotBlank String apiKey,
        @NotNull @Size(min = 32, message = "doit contenir au moins 32 caractères") String apiSecret,
        @DefaultValue("") String webhookKey,
        @DefaultValue("") String webhookSecret,
        @DefaultValue("300") @Min(60) @Max(3600) int tokenTtlSeconds) {

    public LiveKitProperties {
        if (apiUrl == null || apiUrl.isBlank()) {
            apiUrl = url == null ? "" : url.replaceFirst("^ws", "http");
        }
        if (webhookKey == null || webhookKey.isBlank()) {
            webhookKey = apiKey;
        }
        if (webhookSecret == null || webhookSecret.isBlank()) {
            webhookSecret = apiSecret;
        }
    }

    /** Ne jamais exposer les secrets dans les logs. */
    @Override
    public String toString() {
        return "LiveKitProperties[url=" + url + ", apiUrl=" + apiUrl + "]";
    }
}
