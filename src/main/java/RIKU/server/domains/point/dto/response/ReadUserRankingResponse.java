package RIKU.server.domains.point.dto.response;

import lombok.Getter;

import java.time.LocalDate;
import java.util.List;
@Getter
public class ReadUserRankingResponse {

    private LocalDate startDate;
    private LocalDate endDate;

    public ReadUserRankingResponse withPeriod(LocalDate startDate, LocalDate endDate) {
        this.startDate = startDate;
        this.endDate = endDate;
        return this;
    }

    private List<ReadUserPointResponse> top20;

    private int userRanking; // 사용자 순위

    private ReadUserPointResponse userPoints; // 사용자 정보 및 포인트

    private ReadUserRankingResponse(List<ReadUserPointResponse> topUsers, int userRanking, ReadUserPointResponse userPoints) {
        this.top20 = topUsers;
        this.userRanking = userRanking;
        this.userPoints = userPoints;
    }

    public static ReadUserRankingResponse of(List<ReadUserPointResponse> topUsers, int userRanking, ReadUserPointResponse userPoints) {
        return new ReadUserRankingResponse(topUsers, userRanking, userPoints);
    }
}
