package lobiko.com.config;

import io.livekit.server.RoomServiceClient;
import io.livekit.server.WebhookReceiver;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ThreadPoolExecutor;

@Configuration
@ConditionalOnCalls
@EnableScheduling
@EnableConfigurationProperties({CallProperties.class, LiveKitProperties.class, JwtProperties.class, FcmProperties.class})
public class CallConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public RoomServiceClient roomServiceClient(LiveKitProperties properties) {
        // logging=false : les en-têtes contiennent des jetons d'administration
        return RoomServiceClient.create(properties.apiUrl(), properties.apiKey(), properties.apiSecret(), false,
                http -> http.connectTimeout(Duration.ofSeconds(3))
                        .readTimeout(Duration.ofSeconds(5))
                        .callTimeout(Duration.ofSeconds(8)));
    }

    @Bean
    public WebhookReceiver webhookReceiver(LiveKitProperties properties) {
        return new WebhookReceiver(properties.webhookKey(), properties.webhookSecret());
    }

    /** Tâches planifiées et heartbeats STOMP. Le nom taskScheduler est celui recherché par @Scheduled. */
    @Bean
    public ThreadPoolTaskScheduler taskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(3);
        scheduler.setThreadNamePrefix("calls-scheduler-");
        return scheduler;
    }

    /** Envoi des push hors du thread HTTP ; en cas de saturation, l'appelant exécute lui-même l'envoi. */
    @Bean
    public ThreadPoolTaskExecutor pushExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(200);
        executor.setThreadNamePrefix("calls-push-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        return executor;
    }
}
