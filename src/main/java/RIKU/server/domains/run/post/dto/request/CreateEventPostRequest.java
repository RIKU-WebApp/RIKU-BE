package RIKU.server.domains.run.post.dto.request;

import RIKU.server.domains.run.post.entity.EventPost;
import RIKU.server.domains.run.post.entity.Post;
import RIKU.server.domains.run.post.entity.PostType;
import RIKU.server.domains.user.entity.User;
import jakarta.annotation.Nullable;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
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
public class CreateEventPostRequest extends RIKU.server.domains.run.recruitment.GroupSettings {
    @jakarta.validation.constraints.Min(1) @jakarta.validation.constraints.Max(1000)
    private Integer capacity;

    @NotBlank(message = "행사 유형은 필수 항목입니다.")
    private String eventType;

    @NotBlank(message = "제목은 필수 항목입니다.")
    @Size(max = 255, min = 1, message = "내용은 최소 1자 이상이어야 합니다.")
    private String title;      // 게시글 제목

    @NotBlank(message = "집합 장소는 필수 항목입니다.")
    @jakarta.validation.constraints.Size(max = 255)
    private String location;    // 집합 장소

    @NotNull(message = "집합 날짜 및 시간은 필수 항목입니다.")
    private LocalDateTime date;     // 집합 날짜 및 시간

    @NotBlank(message = "내용은 필수 항목입니다.")
    private String content;     // 게시글 내용

    private Boolean showFullImage;

    @Nullable
    private MultipartFile postImage;    // 게시글 이미지

    @Nullable
    private List<MultipartFile> attachments;    // 게시글 첨부파일

    public Post toPostEntity(User user, String postImageUrl) {
        Post post = Post.create(
                user,
                this.getTitle(),
                this.getLocation(),
                this.getDate(),
                this.getContent(),
                postImageUrl,
                PostType.EVENT);
        post.setShowFullImage(Boolean.TRUE.equals(showFullImage));
        return post;
    }

    public EventPost toEventPostEntity(Post post, String eventType) {
        return EventPost.create(post, eventType);
    }
}
