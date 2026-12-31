package lobiko.com.services;

import lobiko.com.dtos.CallEventDto;

/** Réveille l'application mobile lorsqu'elle n'est pas connectée au WebSocket. */
public interface PushService {
    void send(Long utilisateurId, CallEventDto event);
}
