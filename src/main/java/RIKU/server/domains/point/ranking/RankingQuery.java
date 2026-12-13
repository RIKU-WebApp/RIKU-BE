package RIKU.server.domains.point.ranking;

import RIKU.server.domains.point.entity.PointType;
import RIKU.server.global.util.DateTimeUtils;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.Set;

/** Seasons include all point types, even when they have an explicit closing date. */
public record RankingQuery(LocalDateTime start, LocalDateTime endExclusive, Set<PointType> pointTypes, boolean season) {
    public RankingQuery {
        pointTypes = Set.copyOf(pointTypes);
    }

    public RankingQuery(LocalDateTime start, LocalDateTime endExclusive, Set<PointType> pointTypes) {
        this(start, endExclusive, pointTypes, false);
    }

    public static RankingQuery season(LocalDateTime start) {
        return season(start, null);
    }

    public static RankingQuery season(LocalDateTime start, LocalDateTime endExclusive) {
        return new RankingQuery(start, endExclusive, Set.of(), true);
    }

    public static RankingQuery month(YearMonth month) {
        // Both leaderboards include all point types and use the same bounded aggregate.
        return season(DateTimeUtils.startOfDayUtc(month.atDay(1)),
                DateTimeUtils.startOfDayUtc(month.plusMonths(1).atDay(1)));
    }

    public boolean includes(LocalDateTime createdAt, PointType type) {
        // Match the aggregate SQL, including its treatment of historical null timestamps/types.
        return createdAt != null && !createdAt.isBefore(start)
                && (endExclusive == null || createdAt.isBefore(endExclusive))
                && (season || (type != null && pointTypes.contains(type)));
    }
}
