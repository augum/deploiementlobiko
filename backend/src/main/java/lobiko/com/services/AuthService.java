package lobiko.com.services;

import lobiko.com.dtos.AuthResponseDto;
import lobiko.com.dtos.LoginRequestDto;
import lobiko.com.dtos.RegisterRequestDto;

public interface AuthService {
    String ROLE_PATIENT = "PATIENT";

    AuthResponseDto login(LoginRequestDto requestDto, String clientIp);

    AuthResponseDto register(RegisterRequestDto requestDto, String clientIp);

    AuthResponseDto refresh(Long userId);
}
