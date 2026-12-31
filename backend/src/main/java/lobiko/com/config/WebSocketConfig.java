package lobiko.com.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;

import java.security.Principal;

/**
 * Événements d'appel en STOMP sur /ws/calls. Le JWT est exigé dans la trame
 * CONNECT ; un client ne peut que s'abonner à sa propre file, jamais publier.
 */
@Configuration
@ConditionalOnCalls
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {
    public static final String ENDPOINT = "/ws/calls";
    /** Destination d'envoi côté serveur ; le client s'abonne à /user/queue/calls. */
    public static final String QUEUE = "/queue/calls";
    private static final String CLIENT_DESTINATION = "/user" + QUEUE;

    private final JwtDecoder jwtDecoder;
    private final ThreadPoolTaskScheduler scheduler;

    public WebSocketConfig(JwtDecoder jwtDecoder, ThreadPoolTaskScheduler taskScheduler) {
        this.jwtDecoder = jwtDecoder;
        this.scheduler = taskScheduler;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        // Aucun cookie n'est utilisé : l'origine n'apporte aucune autorité, seul le JWT compte.
        registry.addEndpoint(ENDPOINT).setAllowedOriginPatterns("*");
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/queue")
                .setHeartbeatValue(new long[]{10_000, 10_000})
                .setTaskScheduler(scheduler);
        registry.setUserDestinationPrefix("/user");
    }

    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration registry) {
        registry.setMessageSizeLimit(8 * 1024)
                .setTimeToFirstMessage(10_000);
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
                if (accessor == null || accessor.getCommand() == null) {
                    return message; // heartbeat
                }
                authorize(accessor);
                return message;
            }
        });
    }

    private void authorize(StompHeaderAccessor accessor) {
        StompCommand command = accessor.getCommand();
        switch (command) {
            case CONNECT, STOMP -> accessor.setUser(authenticate(accessor.getFirstNativeHeader("Authorization")));
            case SUBSCRIBE -> {
                if (accessor.getUser() == null || !CLIENT_DESTINATION.equals(accessor.getDestination())) {
                    throw new MessagingException("Abonnement refusé");
                }
            }
            case SEND, BEGIN, COMMIT, ABORT -> throw new MessagingException("Envoi refusé");
            default -> { }
        }
    }

    private Principal authenticate(String header) {
        if (header == null || !header.startsWith("Bearer ")) {
            throw new MessagingException("Authentification requise");
        }
        try {
            return new UserPrincipal(jwtDecoder.decode(header.substring(7)).getSubject());
        } catch (JwtException e) {
            throw new MessagingException("Authentification requise");
        }
    }

    private record UserPrincipal(String name) implements Principal {
        @Override
        public String getName() {
            return name;
        }
    }
}
