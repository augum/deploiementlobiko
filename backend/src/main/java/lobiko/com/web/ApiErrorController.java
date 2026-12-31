package lobiko.com.web;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.web.error.ErrorAttributeOptions;
import org.springframework.boot.web.servlet.error.ErrorAttributes;
import org.springframework.boot.web.servlet.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.ServletWebRequest;

import java.util.Map;

/**
 * Remplace la page HTML « Whitelabel » : l'API répond en JSON même à un navigateur.
 * Le message dépend uniquement du statut : aucun détail interne n'est révélé.
 */
@Hidden
@RestController
@RequiredArgsConstructor
public class ApiErrorController implements ErrorController {
    private final ErrorAttributes errorAttributes;

    @RequestMapping("${server.error.path:/error}")
    public ResponseEntity<Map<String, Object>> error(HttpServletRequest request) {
        Map<String, Object> body = errorAttributes.getErrorAttributes(
                new ServletWebRequest(request), ErrorAttributeOptions.defaults());
        HttpStatus status = body.get("status") instanceof Integer code ? HttpStatus.resolve(code) : null;
        if (status == null) { // page ouverte directement, sans erreur
            status = HttpStatus.NOT_FOUND;
            body.put("status", status.value());
            body.put("error", status.getReasonPhrase());
        }
        body.put("message", message(status));
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(body);
    }

    private static String message(HttpStatus status) {
        return switch (status) {
            case UNAUTHORIZED -> "Authentification requise.";
            case FORBIDDEN -> "Vous n'avez pas les droits pour cette action.";
            case NOT_FOUND -> "Ressource introuvable.";
            case METHOD_NOT_ALLOWED -> "Méthode non autorisée.";
            default -> status.is5xxServerError() ? "Erreur interne du serveur." : "Requête invalide.";
        };
    }
}
