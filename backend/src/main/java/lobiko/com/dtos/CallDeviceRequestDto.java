package lobiko.com.dtos;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lobiko.com.enums.DevicePlatform;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class CallDeviceRequestDto {
    @NotBlank
    @Size(max = 512)
    @ToString.Exclude
    private String token;
    @NotNull
    private DevicePlatform platform;
}
