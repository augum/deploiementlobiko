package lobiko.com.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.lang.annotation.*;

/** Active un composant seulement si le module d'appels est activé (CALLS_ENABLED=true). */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@ConditionalOnProperty(name = "lobiko.calls.enabled", havingValue = "true")
public @interface ConditionalOnCalls {
}
