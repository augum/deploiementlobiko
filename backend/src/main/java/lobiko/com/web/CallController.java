package lobiko.com.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lobiko.com.config.ConditionalOnCalls;
import lobiko.com.dtos.*;
import lobiko.com.enums.CallDirection;
import lobiko.com.enums.CallStatus;
import lobiko.com.enums.CallType;
import lobiko.com.exceptions.CallErrorCode;
import lobiko.com.exceptions.CallException;
import lobiko.com.services.CallService;
import lombok.AllArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@ConditionalOnCalls
@AllArgsConstructor
@RequestMapping(path = "/api/calls")
@CrossOrigin("*")
@Tag(name = "Appels", description = "Appels audio et vidéo entre utilisateurs")
@SecurityRequirement(name = "bearerAuth")
public class CallController {
    private static final int MAX_PAGE_SIZE = 100;

    private CallService service;

    @PostMapping(path = "/initiate")
    @Operation(summary = "Lancer un appel")
    public CallTokenResponseDto initiate(@Valid @RequestBody CallRequestDto requestDto, Authentication user) {
        return service.initiate(id(user), requestDto);
    }

    @PostMapping(path = "/{callReference}/accept")
    @Operation(summary = "Accepter un appel entrant")
    public CallTokenResponseDto accept(@PathVariable String callReference, Authentication user) {
        return service.accept(id(user), callReference);
    }

    @PostMapping(path = "/{callReference}/token")
    @Operation(summary = "Obtenir un nouveau jeton pour rejoindre un appel en cours")
    public CallTokenResponseDto renewToken(@PathVariable String callReference, Authentication user) {
        return service.renewToken(id(user), callReference);
    }

    @PostMapping(path = "/{callReference}/reject")
    @Operation(summary = "Refuser un appel entrant")
    public CallResponseDto reject(@PathVariable String callReference, Authentication user) {
        return service.reject(id(user), callReference);
    }

    @PostMapping(path = "/{callReference}/cancel")
    @Operation(summary = "Annuler un appel avant qu'il soit accepté")
    public CallResponseDto cancel(@PathVariable String callReference, Authentication user) {
        return service.cancel(id(user), callReference);
    }

    @PostMapping(path = "/{callReference}/end")
    @Operation(summary = "Raccrocher")
    public CallResponseDto end(@PathVariable String callReference, Authentication user) {
        return service.end(id(user), callReference);
    }

    @GetMapping(path = "/history")
    @Operation(summary = "Historique des appels de l'utilisateur connecté")
    public CallHistoryDto history(@RequestParam(required = false) CallType callType,
                                  @RequestParam(required = false) CallStatus status,
                                  @RequestParam(required = false) CallDirection direction,
                                  @RequestParam(defaultValue = "DESC") Sort.Direction sort,
                                  @RequestParam(defaultValue = "0") int page,
                                  @RequestParam(defaultValue = "20") int size,
                                  Authentication user) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new CallException(CallErrorCode.INVALID_REQUEST);
        }
        return service.history(id(user), callType, status, direction, sort, page, size);
    }

    @GetMapping(path = "/active")
    @Operation(summary = "Appels actifs de l'utilisateur connecté")
    public List<CallResponseDto> active(Authentication user) {
        return service.active(id(user));
    }

    @GetMapping(path = "/{callReference}")
    @Operation(summary = "Détails d'un appel (participants uniquement)")
    public CallResponseDto getOne(@PathVariable String callReference, Authentication user) {
        return service.getCall(id(user), callReference);
    }

    @PostMapping(path = "/devices")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Enregistrer l'appareil pour les notifications push")
    public void registerDevice(@Valid @RequestBody CallDeviceRequestDto requestDto, Authentication user) {
        service.registerDevice(id(user), requestDto);
    }

    /** POST et non DELETE : le jeton de l'appareil reste hors de l'URL et donc des journaux d'accès. */
    @PostMapping(path = "/devices/remove")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Retirer l'appareil (à la déconnexion)")
    public void removeDevice(@Valid @RequestBody CallDeviceRequestDto requestDto, Authentication user) {
        service.removeDevice(id(user), requestDto.getToken());
    }

    /** L'identité vient uniquement du JWT vérifié. */
    private static Long id(Authentication user) {
        return Long.valueOf(user.getName());
    }
}
