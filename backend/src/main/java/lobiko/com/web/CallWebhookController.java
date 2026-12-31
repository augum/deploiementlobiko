package lobiko.com.web;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.http.HttpServletRequest;
import lobiko.com.config.ConditionalOnCalls;
import lobiko.com.exceptions.CallErrorCode;
import lobiko.com.exceptions.CallException;
import lobiko.com.services.CallWebhookService;
import lombok.AllArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Appelé par le serveur LiveKit uniquement ; authentifié par signature. */
@Hidden
@RestController
@ConditionalOnCalls
@AllArgsConstructor
@RequestMapping(path = "/api/calls/webhooks")
public class CallWebhookController {
    private static final int MAX_BODY = 256 * 1024;

    private CallWebhookService service;

    @PostMapping(path = "/livekit")
    public void receive(HttpServletRequest request,
                        @RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) String authorization)
            throws IOException {
        byte[] body = request.getInputStream().readNBytes(MAX_BODY + 1);
        if (body.length > MAX_BODY) {
            throw new CallException(CallErrorCode.PAYLOAD_TOO_LARGE);
        }
        service.receive(new String(body, StandardCharsets.UTF_8), authorization);
    }
}
