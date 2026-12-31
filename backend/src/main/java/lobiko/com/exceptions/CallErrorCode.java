package lobiko.com.exceptions;

import org.springframework.http.HttpStatus;

/** Codes d'erreur stables renvoyés à l'application mobile. */
public enum CallErrorCode {
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "Requête invalide."),
    CANNOT_CALL_SELF(HttpStatus.BAD_REQUEST, "Vous ne pouvez pas vous appeler vous-même."),
    UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "Authentification requise."),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "Login ou mot de passe incorrect."),
    INVALID_WEBHOOK_SIGNATURE(HttpStatus.UNAUTHORIZED, "Signature du webhook invalide."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "Vous n'avez pas les droits pour cette action."),
    CALLS_DISABLED(HttpStatus.FORBIDDEN, "Les appels ne sont pas activés sur ce serveur."),
    RECEIVER_UNAVAILABLE(HttpStatus.FORBIDDEN, "Ce correspondant ne peut pas recevoir votre appel."),
    RECEIVER_NOT_FOUND(HttpStatus.NOT_FOUND, "Correspondant introuvable."),
    CALL_NOT_FOUND(HttpStatus.NOT_FOUND, "Appel introuvable."),
    LOGIN_ALREADY_USED(HttpStatus.CONFLICT, "Ce login est déjà utilisé."),
    CALLER_BUSY(HttpStatus.CONFLICT, "Vous avez déjà un appel en cours."),
    RECEIVER_BUSY(HttpStatus.CONFLICT, "Le correspondant est déjà en appel."),
    CALL_ALREADY_ACCEPTED(HttpStatus.CONFLICT, "Cet appel a déjà été accepté."),
    CALL_ALREADY_REJECTED(HttpStatus.CONFLICT, "Cet appel a déjà été refusé."),
    CALL_ALREADY_TERMINATED(HttpStatus.CONFLICT, "Cet appel est déjà terminé."),
    CALL_INVALID_STATE(HttpStatus.CONFLICT, "Action impossible dans l'état actuel de l'appel."),
    CALL_EXPIRED(HttpStatus.GONE, "Cet appel a expiré."),
    PAYLOAD_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "Requête trop volumineuse."),
    TOO_MANY_REQUESTS(HttpStatus.TOO_MANY_REQUESTS, "Trop de tentatives. Réessayez dans un instant."),
    TOKEN_GENERATION_FAILED(HttpStatus.INTERNAL_SERVER_ERROR, "Impossible de préparer l'appel."),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Erreur interne du serveur."),
    TEMPORARILY_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "Service occupé. Réessayez dans un instant."),
    LIVEKIT_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "Le service d'appel est momentanément indisponible.");

    private final HttpStatus status;
    private final String message;

    CallErrorCode(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    public HttpStatus status() {
        return status;
    }

    public String message() {
        return message;
    }
}
