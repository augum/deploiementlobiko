package lobiko.com.dtos;

import lobiko.com.exceptions.CallErrorCode;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.time.Instant;

/** Même forme que l'erreur JSON par défaut de Spring Boot, avec un code stable en plus. */
@Data
@AllArgsConstructor
public class CallErrorDto {
    private Instant timestamp;
    private int status;
    private String error;
    private String code;
    private String message;
    private String path;

    public static CallErrorDto of(CallErrorCode code, String path) {
        return of(code, code.message(), path);
    }

    public static CallErrorDto of(CallErrorCode code, String message, String path) {
        return new CallErrorDto(Instant.now(), code.status().value(), code.status().getReasonPhrase(),
                code.name(), message, path);
    }
}
