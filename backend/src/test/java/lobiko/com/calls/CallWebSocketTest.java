package lobiko.com.calls;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lobiko.com.enums.CallType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.messaging.simp.stomp.*;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CallWebSocketTest extends CallTestBase {
    @LocalServerPort int port;

    private final ObjectMapper mapper = new ObjectMapper();
    private final List<WebSocketStompClient> clients = new ArrayList<>();

    /** File des événements reçus ; "FERMÉ" signale une connexion coupée par le serveur. */
    private static class Client extends StompSessionHandlerAdapter {
        final BlockingQueue<String> received = new LinkedBlockingQueue<>();

        @Override
        public Type getPayloadType(StompHeaders headers) {
            return byte[].class;
        }

        @Override
        public void handleFrame(StompHeaders headers, Object payload) {
            if (headers.getDestination() != null) {
                received.add(new String((byte[]) payload, java.nio.charset.StandardCharsets.UTF_8));
            }
        }

        @Override
        public void handleTransportError(StompSession session, Throwable exception) {
            received.add("FERMÉ");
        }
    }

    private StompSession connect(String token, Client handler) throws Exception {
        WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
        clients.add(client);
        StompHeaders headers = new StompHeaders();
        if (token != null) {
            headers.add("Authorization", "Bearer " + token);
        }
        return client.connectAsync("ws://localhost:" + port + "/ws/calls", new WebSocketHttpHeaders(), headers, handler)
                .get(5, TimeUnit.SECONDS);
    }

    private Client subscribe(lobiko.com.entities.Utilisateur user) throws Exception {
        Client handler = new Client();
        connect(token(user), handler).subscribe("/user/queue/calls", handler);
        Thread.sleep(300); // l'abonnement STOMP n'a pas d'accusé de réception
        return handler;
    }

    private JsonNode next(Client client) throws Exception {
        String json = client.received.poll(5, TimeUnit.SECONDS);
        assertThat(json).as("événement attendu").isNotNull();
        return mapper.readTree(json);
    }

    @AfterEach
    void stopClients() {
        clients.forEach(WebSocketStompClient::stop);
    }

    @Test
    void eachUserReceivesOnlyTheirEvents() throws Exception {
        Client caller = subscribe(patient);
        Client receiver = subscribe(doctor);
        Client outsider = subscribe(stranger);

        String ref = ring(CallType.VIDEO);
        JsonNode incoming = next(receiver);
        assertThat(incoming.get("event").asText()).isEqualTo("INCOMING_CALL");
        assertThat(incoming.get("callReference").asText()).isEqualTo(ref);
        assertThat(incoming.get("callerId").asLong()).isEqualTo(patient.getId());
        assertThat(incoming.get("callerDisplayName").asText()).isEqualTo("Paul Test");
        assertThat(incoming.get("callType").asText()).isEqualTo("VIDEO");
        assertThat(incoming.get("timestamp").asText()).contains("T");
        assertThat(incoming.toString()).doesNotContain("jeton");

        service.accept(doctor.getId(), ref);
        assertThat(next(caller).get("event").asText()).isEqualTo("CALL_ACCEPTED");
        service.end(doctor.getId(), ref);
        JsonNode ended = next(caller);
        assertThat(ended.get("event").asText()).isEqualTo("CALL_ENDED");
        assertThat(ended.get("endReason").asText()).isEqualTo("HANGUP");
        assertThat(outsider.received.poll(500, TimeUnit.MILLISECONDS)).isNull();
    }

    @Test
    void connectionWithoutValidTokenIsRefused() {
        for (String bad : new String[]{null, "faux.jeton.jwt"}) {
            assertThatThrownBy(() -> connect(bad, new Client())).isInstanceOf(ExecutionException.class);
        }
    }

    @Test
    void otherDestinationsAndPublishingAreRefused() throws Exception {
        for (String destination : new String[]{"/queue/calls", "/user/" + doctor.getId() + "/queue/calls", "/queue/**"}) {
            Client spy = new Client();
            connect(token(stranger), spy).subscribe(destination, spy);
            assertThat(spy.received.poll(5, TimeUnit.SECONDS)).as(destination).isEqualTo("FERMÉ");
        }
        Client victim = subscribe(doctor);
        Client attacker = new Client();
        connect(token(stranger), attacker).send("/user/" + doctor.getId() + "/queue/calls", "faux".getBytes());
        assertThat(attacker.received.poll(5, TimeUnit.SECONDS)).isEqualTo("FERMÉ");
        assertThat(victim.received.poll(500, TimeUnit.MILLISECONDS)).isNull();
    }
}
