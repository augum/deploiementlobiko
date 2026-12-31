package lobiko.com.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Firebase Cloud Messaging ; inactif tant que les deux premières valeurs ne sont pas fournies. */
@ConfigurationProperties("lobiko.fcm")
public record FcmProperties(
        @DefaultValue("") String projectId,
        @DefaultValue("") String credentialsFile,
        @DefaultValue("https://fcm.googleapis.com") String baseUrl) {

    public boolean configured() {
        return !projectId.isBlank() && !credentialsFile.isBlank();
    }
}
