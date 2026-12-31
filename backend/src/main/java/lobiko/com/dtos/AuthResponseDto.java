package lobiko.com.dtos;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

import java.time.Instant;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class AuthResponseDto {
    @ToString.Exclude
    private String token;
    private Instant expiresAt;
    private Long id;
    private String nom;
    private String prenom;
    private String role;
}
