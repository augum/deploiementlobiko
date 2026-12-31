package lobiko.com.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * @param patientToPatient autorise un PATIENT à appeler un autre PATIENT ; faux par défaut car
 *                         l'inscription est libre (évite le harcèlement entre inconnus)
 */
@Validated
@ConfigurationProperties("lobiko.calls")
public record CallProperties(
        boolean enabled,
        @DefaultValue("45") @Min(5) @Max(300) int ringTimeoutSeconds,
        @DefaultValue("60") @Min(10) @Max(600) int connectTimeoutSeconds,
        @DefaultValue("30") @Min(5) @Max(600) int reconnectGraceSeconds,
        @DefaultValue("7200") @Min(60) @Max(86400) int maxDurationSeconds,
        @DefaultValue("5") @Min(1) @Max(1000) int maxInitiationsPerMinute,
        @DefaultValue("false") boolean patientToPatient) {

    public Duration ringTimeout() {
        return Duration.ofSeconds(ringTimeoutSeconds);
    }
}
