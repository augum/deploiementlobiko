package lobiko.com.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lobiko.com.config.ConditionalOnCalls;
import lobiko.com.dtos.CallContactDto;
import lobiko.com.dtos.CallContactLinkRequestDto;
import lobiko.com.enums.CallContactType;
import lobiko.com.services.CallContactService;
import lombok.AllArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Tout ce qui porte sur une fiche précise est réservé aux administrateurs (SecurityConfig). */
@RestController
@ConditionalOnCalls
@AllArgsConstructor
@RequestMapping(path = "/api/calls/contacts")
@CrossOrigin("*")
@Tag(name = "Appels")
@SecurityRequirement(name = "bearerAuth")
public class CallContactController {
    private CallContactService service;

    @GetMapping
    @Operation(summary = "Médecins, hôpitaux et banques de sang joignables par appel")
    public List<CallContactDto> reachable() {
        return service.reachable();
    }

    @GetMapping(path = "/{contactType}/{contactId}")
    @Operation(summary = "Compte qui répond aux appels d'une fiche (administrateurs)")
    public CallContactDto get(@PathVariable CallContactType contactType, @PathVariable Long contactId) {
        return service.get(contactType, contactId);
    }

    @PutMapping(path = "/{contactType}/{contactId}")
    @Operation(summary = "Relier une fiche au compte qui répond à ses appels (administrateurs)")
    public CallContactDto link(@PathVariable CallContactType contactType, @PathVariable Long contactId,
                               @Valid @RequestBody CallContactLinkRequestDto requestDto, Authentication user) {
        return service.link(contactType, contactId, requestDto.getUtilisateurId(), Long.valueOf(user.getName()));
    }

    @DeleteMapping(path = "/{contactType}/{contactId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Rendre une fiche injoignable par appel (administrateurs)")
    public void unlink(@PathVariable CallContactType contactType, @PathVariable Long contactId, Authentication user) {
        service.unlink(contactType, contactId, Long.valueOf(user.getName()));
    }
}
