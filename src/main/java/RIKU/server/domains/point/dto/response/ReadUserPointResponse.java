package RIKU.server.domains.point.dto.response;

import RIKU.server.domains.user.entity.User;
import lombok.Getter;

@Getter
public class ReadUserPointResponse {

    private Long userId;

    private String userProfileImg;

    private String userName;

    private int totalPoints;

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private Integer finalRank;

    public ReadUserPointResponse withFinalRank(int rank) {
        var row = new ReadUserPointResponse(userId, userProfileImg, userName, totalPoints);
        row.finalRank = rank;
        return row;
    }

    private ReadUserPointResponse(Long userId, String userProfileImg, String userName, int totalPoints) {
        this.userId = userId;
        this.userProfileImg = userProfileImg;
        this.userName = userName;
        this.totalPoints = totalPoints;
    }

    public static ReadUserPointResponse of(User user, int totalPoints) {
        return new ReadUserPointResponse(
                user.getId(),
                user.getProfileImageUrl(),
                user.getName(),
                totalPoints
        );
    }

    public static ReadUserPointResponse of(Long userId, String profileImageUrl, String name, int totalPoints) {
        return new ReadUserPointResponse(userId, profileImageUrl, name, totalPoints);
    }
}
