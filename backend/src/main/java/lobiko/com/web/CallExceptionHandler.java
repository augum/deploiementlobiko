package lobiko.com.web;

import jakarta.servlet.http.HttpServletRequest;
import lobiko.com.dtos.CallErrorDto;
import lobiko.com.exceptions.CallErrorCode;
import lobiko.com.exceptions.CallException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.stream.Collectors;

/** Limité aux contrôleurs d'appel : les autres endpoints gardent leurs réponses d'erreur actuelles. */
@Slf4j
@RestControllerAdvice(assignableTypes = {CallController.class, CallContactController.class,
        CallWebhookController.class, AuthController.class})
public class CallExceptionHandler {

    @ExceptionHandler(CallException.class)
    public ResponseEntity<CallErrorDto> handle(CallException e, HttpServletRequest request) {
        if (e.getCode().status().is5xxServerError()) {
            log.error("{} : {}", e.getCode(), e.getCause() == null ? "" : e.getCause().toString());
        }
        return response(e.getCode(), e.getCode().message(), request);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<CallErrorDto> handle(MethodArgumentNotValidException e, HttpServletRequest request) {
        String fields = e.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getField() + " " + f.getDefaultMessage())
                .sorted().collect(Collectors.joining(", "));
        return response(CallErrorCode.INVALID_REQUEST, "Requête invalide : " + fields, request);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<CallErrorDto> handleMalformed(Exception e, HttpServletRequest request) {
        return response(CallErrorCode.INVALID_REQUEST, CallErrorCode.INVALID_REQUEST.message(), request);
    }

    /** Verrou non obtenu à temps ou insertion concurrente : le client peut réessayer. */
    @ExceptionHandler({ConcurrencyFailureException.class, DataIntegrityViolationException.class})
    public ResponseEntity<CallErrorDto> handleConcurrency(Exception e, HttpServletRequest request) {
        log.warn("Conflit d'accès concurrent : {}", e.toString());
        return response(CallErrorCode.TEMPORARILY_UNAVAILABLE, CallErrorCode.TEMPORARILY_UNAVAILABLE.message(), request);
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<CallErrorDto> handleUnexpected(RuntimeException e, HttpServletRequest request) {
        log.error("Erreur inattendue sur {}", request.getRequestURI(), e);
        return response(CallErrorCode.INTERNAL_ERROR, CallErrorCode.INTERNAL_ERROR.message(), request);
    }

    private static ResponseEntity<CallErrorDto> response(CallErrorCode code, String message, HttpServletRequest request) {
        return ResponseEntity.status(code.status()).body(CallErrorDto.of(code, message, request.getRequestURI()));
    }
}
