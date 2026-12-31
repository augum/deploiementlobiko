package lobiko.com.dtos;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

/** Inscription d'un patient. Le rôle n'est volontairement pas accepté. */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class RegisterRequestDto {
    @NotBlank
    @Size(max = 100)
    private String nom;
    @Size(max = 100)
    private String postnom;
    @NotBlank
    @Size(max = 100)
    private String prenom;
    @NotBlank
    @Size(min = 3, max = 100)
    private String login;
    /** 72 octets au maximum : limite de BCrypt, vérifiée aussi dans le service. */
    @NotBlank
    @Size(min = 8, max = 72)
    @ToString.Exclude
    private String password;
}
