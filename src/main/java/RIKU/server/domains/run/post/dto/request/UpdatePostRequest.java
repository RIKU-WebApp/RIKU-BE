package RIKU.server.domains.run.post.dto.request;

import RIKU.server.domains.run.pacer.dto.request.UpdatePacerRequest;

import jakarta.annotation.Nullable;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
public class UpdatePostRequest extends RIKU.server.domains.run.recruitment.GroupSettings {

    @jakarta.validation.constraints.Min(1)
    @jakarta.validation.constraints.Max(1000)
    private Integer capacity;
    private boolean clearCapacity;
    private boolean clearAttachments;
    private Boolean showFullImage;

    @Nullable
    private String eventType;

    @Nullable
    private String trainingType;

    @Nullable
    @Size(min = 1, max = 255, message = "내용은 최소 1자 이상이어야 합니다.")
    @jakarta.validation.constraints.Pattern(regexp = "(?s).*\\S.*", message = "공백만 입력할 수 없습니다.")
    private String title;      // 게시글 제목

    @Nullable
    @jakarta.validation.constraints.Pattern(regexp = "(?s).*\\S.*", message = "공백만 입력할 수 없습니다.")
    @Size(max = 255)
    private String location;    // 집합 장소

    @Nullable
    private LocalDateTime date;     // 집합 날짜 및 시간

    @Nullable
    private List<UpdatePacerRequest> pacers;

    @Nullable
    @jakarta.validation.constraints.Pattern(regexp = "(?s).*\\S.*", message = "공백만 입력할 수 없습니다.")
    private String content;     // 게시글 내용

    @Nullable
    private MultipartFile postImage;    // 게시글 이미지

    @Nullable
    private List<MultipartFile> attachments;    // 게시글 첨부파일
}
