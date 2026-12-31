package lobiko.com.services;

import lobiko.com.dtos.*;
import lobiko.com.enums.CallDirection;
import lobiko.com.enums.CallStatus;
import lobiko.com.enums.CallType;
import org.springframework.data.domain.Sort;

import java.util.List;

/** userId est toujours l'utilisateur authentifié, jamais une valeur fournie par le client. */
public interface CallService {
    CallTokenResponseDto initiate(Long userId, CallRequestDto requestDto);

    CallTokenResponseDto accept(Long userId, String callReference);

    /** Nouveau jeton pour rejoindre un appel en cours (application relancée, réseau perdu). */
    CallTokenResponseDto renewToken(Long userId, String callReference);

    CallResponseDto reject(Long userId, String callReference);

    CallResponseDto cancel(Long userId, String callReference);

    CallResponseDto end(Long userId, String callReference);

    CallResponseDto getCall(Long userId, String callReference);

    List<CallResponseDto> active(Long userId);

    CallHistoryDto history(Long userId, CallType type, CallStatus status, CallDirection direction,
                           Sort.Direction sort, int page, int size);

    void registerDevice(Long userId, CallDeviceRequestDto requestDto);

    void removeDevice(Long userId, String token);
}
