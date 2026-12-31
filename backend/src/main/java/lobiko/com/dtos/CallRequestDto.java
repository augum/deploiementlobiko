package lobiko.com.dtos;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lobiko.com.enums.CallContactType;
import lobiko.com.enums.CallType;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Destinataire : soit un utilisateur (receiverId), soit une fiche de l'annuaire (contactType et contactId). */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class CallRequestDto {
    @Positive
    private Long receiverId;
    @NotNull
    private CallType callType;
    private CallContactType contactType;
    @Positive
    private Long contactId;

    public CallRequestDto(Long receiverId, CallType callType) {
        this(receiverId, callType, null, null);
    }

    @JsonIgnore
    @AssertTrue(message = "doit être receiverId, ou contactType et contactId")
    public boolean isDestinataire() {
        return receiverId != null
                ? contactType == null && contactId == null
                : contactType != null && contactId != null;
    }
}
