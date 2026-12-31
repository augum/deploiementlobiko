package lobiko.com.dtos;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lobiko.com.enums.CallType;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class CallRequestDto {
    @NotNull
    @Positive
    private Long receiverId;
    @NotNull
    private CallType callType;
}
