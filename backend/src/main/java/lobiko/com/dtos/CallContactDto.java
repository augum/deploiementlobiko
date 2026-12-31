package lobiko.com.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import lobiko.com.enums.CallContactType;

/**
 * Fiche joignable par appel Lobiko. Ne contient jamais de numéro de téléphone.
 *
 * @param utilisateurId compte qui répond ; renseigné uniquement pour les administrateurs
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CallContactDto(CallContactType contactType, Long contactId, Long utilisateurId) {
}
