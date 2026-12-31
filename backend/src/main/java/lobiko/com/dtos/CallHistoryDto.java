package lobiko.com.dtos;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class CallHistoryDto {
    private List<CallResponseDto> content;
    private int page;
    private int size;
    private long totalElements;
    private int totalPages;
}
