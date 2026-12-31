package lobiko.com.services;

import lobiko.com.enums.CallType;
import lobiko.com.enums.ParticipantRole;

import java.time.Instant;
import java.util.Collection;
import java.util.Set;

/** Accès au serveur LiveKit. Toute panne réseau devient une CallException LIVEKIT_UNAVAILABLE. */
public interface LiveKitService {
    record RoomToken(String token, Instant expiresAt) {
        @Override
        public String toString() {
            return "RoomToken[expiresAt=" + expiresAt + "]";
        }
    }

    void createRoom(String roomName);

    /** Supprime la salle et déconnecte ses participants ; sans effet si elle n'existe plus. */
    void deleteRoom(String roomName);

    /** @return les participants actuellement présents (vide si la salle n'existe pas) */
    Set<ParticipantRole> connectedParticipants(String roomName);

    /** @return parmi les noms donnés, les salles qui existent encore */
    Set<String> existingRooms(Collection<String> roomNames);

    /** Jeton limité à une salle, un participant et aux seuls médias du type d'appel. */
    RoomToken createToken(String roomName, ParticipantRole role, CallType callType);
}
