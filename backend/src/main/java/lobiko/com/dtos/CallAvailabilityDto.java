package lobiko.com.dtos;

import lobiko.com.exceptions.CallErrorCode;

/**
 * Les appels sont-ils possibles maintenant ?
 *
 * @param code    null si oui ; sinon CALLS_DISABLED (configuration) ou LIVEKIT_UNAVAILABLE (panne)
 * @param message explication destinée à l'utilisateur, null si disponible
 */
public record CallAvailabilityDto(boolean available, String code, String message) {
    public static final CallAvailabilityDto AVAILABLE = new CallAvailabilityDto(true, null, null);

    public static CallAvailabilityDto unavailable(CallErrorCode code) {
        return new CallAvailabilityDto(false, code.name(), code.message());
    }
}
