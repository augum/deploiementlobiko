package lobiko.com.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lobiko.com.config.ConditionalOnCalls;
import lobiko.com.dtos.AuthResponseDto;
import lobiko.com.dtos.LoginRequestDto;
import lobiko.com.dtos.RegisterRequestDto;
import lobiko.com.services.AuthService;
import lombok.AllArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@ConditionalOnCalls
@AllArgsConstructor
@RequestMapping(path = "/api/auth")
@CrossOrigin("*")
@Tag(name = "Authentification", description = "Connexion et inscription pour les appels")
public class AuthController {
    private AuthService service;

    @PostMapping(path = "/login")
    @Operation(summary = "Se connecter et obtenir un JWT")
    public AuthResponseDto login(@Valid @RequestBody LoginRequestDto requestDto, HttpServletRequest request) {
        return service.login(requestDto, request.getRemoteAddr());
    }

    @PostMapping(path = "/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Créer un compte patient")
    public AuthResponseDto register(@Valid @RequestBody RegisterRequestDto requestDto, HttpServletRequest request) {
        return service.register(requestDto, request.getRemoteAddr());
    }

    @PostMapping(path = "/refresh")
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "Prolonger la session avec un JWT encore valide")
    public AuthResponseDto refresh(Authentication user) {
        return service.refresh(Long.valueOf(user.getName()));
    }
}
