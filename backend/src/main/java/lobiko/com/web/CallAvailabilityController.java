package lobiko.com.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lobiko.com.dtos.CallAvailabilityDto;
import lobiko.com.services.CallAvailabilityService;
import lombok.AllArgsConstructor;
import org.springframework.web.bind.annotation.*;

/** Toujours présent, contrairement à CallController : répond aussi quand les appels sont désactivés. */
@RestController
@AllArgsConstructor
@RequestMapping(path = "/api/calls")
@CrossOrigin("*")
@Tag(name = "Appels")
@SecurityRequirement(name = "bearerAuth")
public class CallAvailabilityController {
    private CallAvailabilityService service;

    @GetMapping(path = "/availability")
    @Operation(summary = "Savoir si les appels sont possibles actuellement")
    public CallAvailabilityDto availability() {
        return service.current();
    }
}
