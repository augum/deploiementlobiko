package lobiko.com.services;

import io.livekit.server.*;
import livekit.LivekitModels;
import lobiko.com.config.CallProperties;
import lobiko.com.config.ConditionalOnCalls;
import lobiko.com.config.LiveKitProperties;
import lobiko.com.enums.CallType;
import lobiko.com.enums.ParticipantRole;
import lobiko.com.exceptions.CallErrorCode;
import lobiko.com.exceptions.CallException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import retrofit2.Call;
import retrofit2.Response;

import java.io.IOException;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Service
@ConditionalOnCalls
@RequiredArgsConstructor
public class LiveKitServiceImpl implements LiveKitService {
    private static final int MAX_PARTICIPANTS = 2;
    private static final int NOT_FOUND = 404;

    private final RoomServiceClient client;
    private final LiveKitProperties properties;
    private final CallProperties callProperties;

    @Override
    public void createRoom(String roomName) {
        // La salle doit survivre à la sonnerie puis à la connexion des participants.
        int emptyTimeout = callProperties.ringTimeoutSeconds() + callProperties.connectTimeoutSeconds() + 30;
        execute(client.createRoom(roomName, emptyTimeout, MAX_PARTICIPANTS, null, null, null, null, null,
                callProperties.reconnectGraceSeconds()), false);
    }

    @Override
    public void deleteRoom(String roomName) {
        execute(client.deleteRoom(roomName), true);
    }

    @Override
    public Set<ParticipantRole> connectedParticipants(String roomName) {
        List<LivekitModels.ParticipantInfo> participants = execute(client.listParticipants(roomName), true);
        if (participants == null) {
            return Set.of();
        }
        return participants.stream()
                .filter(p -> p.getState() == LivekitModels.ParticipantInfo.State.ACTIVE)
                .map(p -> ParticipantRole.fromIdentity(p.getIdentity()))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    @Override
    public Set<String> existingRooms(Collection<String> roomNames) {
        List<LivekitModels.Room> rooms = execute(client.listRooms(List.copyOf(roomNames)), false);
        return rooms == null ? Set.of()
                : rooms.stream().map(LivekitModels.Room::getName).collect(Collectors.toSet());
    }

    @Override
    public RoomToken createToken(String roomName, ParticipantRole role, CallType callType) {
        try {
            List<String> sources = callType == CallType.VIDEO
                    ? List.of("microphone", "camera") : List.of("microphone");
            Instant expiresAt = Instant.now().plusSeconds(properties.tokenTtlSeconds());
            AccessToken token = new AccessToken(properties.apiKey(), properties.apiSecret());
            token.setIdentity(role.identity());
            token.setExpiration(Date.from(expiresAt));
            token.addGrants(new RoomJoin(true), new RoomName(roomName),
                    new CanPublish(true), new CanPublishSources(sources),
                    new CanSubscribe(true), new CanPublishData(false));
            return new RoomToken(token.toJwt(), expiresAt);
        } catch (RuntimeException e) {
            throw new CallException(CallErrorCode.TOKEN_GENERATION_FAILED, e);
        }
    }

    private <T> T execute(Call<T> call, boolean notFoundIsOk) {
        try {
            Response<T> response = call.execute();
            if (response.isSuccessful()) {
                return response.body();
            }
            if (notFoundIsOk && response.code() == NOT_FOUND) {
                return null;
            }
            throw new CallException(CallErrorCode.LIVEKIT_UNAVAILABLE,
                    new IOException("LiveKit a répondu HTTP " + response.code()));
        } catch (IOException e) {
            throw new CallException(CallErrorCode.LIVEKIT_UNAVAILABLE, e);
        }
    }
}
