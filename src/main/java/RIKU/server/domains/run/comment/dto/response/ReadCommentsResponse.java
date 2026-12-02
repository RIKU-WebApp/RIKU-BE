package RIKU.server.domains.run.comment.dto.response;

import RIKU.server.global.entity.BaseStatus;
import RIKU.server.domains.run.comment.entity.Comment;
import RIKU.server.global.util.ConvertCreatedDate;
import lombok.*;

import java.util.List;

@Getter
@Builder
public class ReadCommentsResponse {

    private Long commentId;

    private Long userId;

    private String userProfileImg;

    private String userName;

    private String content;

    private String createdAt;

    private BaseStatus commentStatus;

    private List<ReadCommentsResponse> replies; // 대댓글 리스트

    public static ReadCommentsResponse of(Comment comment, List<ReadCommentsResponse> replies) {
        if (comment.getStatus() != BaseStatus.ACTIVE) {
            return ReadCommentsResponse.builder().commentId(comment.getId()).commentStatus(comment.getStatus())
                    .content("삭제된 댓글입니다.").replies(replies).build();
        }
        return ReadCommentsResponse.builder()
                .commentId(comment.getId())
                .userId(comment.getUser().getId())
                .userProfileImg(comment.getUser().getProfileImageUrl())
                .userName(comment.getUser().getName())
                .content(comment.getContent())
                .createdAt(ConvertCreatedDate.setCreatedDate(comment.getCreatedAt()))
                .commentStatus(comment.getStatus())
                .replies(replies)
                .build();
    }
}
