package RIKU.server.domains.point.ranking;

import RIKU.server.domains.community.SemesterScores.Score;
import RIKU.server.domains.point.dto.response.ReadUserPointResponse;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class FrozenRankingTest {
    @Test void withdrawalsDoNotPromoteOthersOrExposeDepartedProfiles() {
        var snapshot = new RankingSnapshot(List.of(
                ReadUserPointResponse.of(3L, null, "A", 15),
                ReadUserPointResponse.of(4L, null, "B", 15)), Set.of(), List.of(
                new Score(1, 35, true, false), new Score(2, 22, true, true),
                new Score(3, 15, true, false), new Score(4, 15, true, false),
                new Score(5, 50, false, false)));
        var ranking = snapshot.forUser(3L);
        assertEquals(2, ranking.getUserRanking());
        assertEquals(3, snapshot.activityRank(3L));
        assertEquals(List.of(2,2), ranking.getTop20().stream().map(ReadUserPointResponse::getFinalRank).toList());
        assertNull(snapshot.forUser(1L).getUserPoints());
        assertEquals(-1, snapshot.forUser(1L).getUserRanking());
    }
}
