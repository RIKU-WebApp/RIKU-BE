package RIKU.server.domains.community;

import RIKU.server.global.util.DateTimeUtils;
import java.time.Clock;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.OptionalInt;

@Component
public class SemesterScores {
    private final JdbcTemplate db;
    private final BadgeStorage storage;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public SemesterScores(JdbcTemplate db, BadgeStorage storage) {
        this(db, storage, Clock.systemUTC());
    }
    SemesterScores(JdbcTemplate db, BadgeStorage storage, Clock clock) {
        this.db=db;
        this.storage=storage;
        this.clock=clock;
    }

    public record Score(long userId, long points, boolean eligible, boolean hidden) {}

    private boolean closed(LocalDateTime end) {
        return end != null && storage.hasScores() && !LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).isBefore(end);
    }

    public List<Score> read(LocalDateTime start, LocalDateTime end) {
        if (!closed(end)) return List.of();
        return db.query("""
                SELECT user_id,points,eligible,tab_hidden FROM semester_score
                WHERE starts_on=? AND ends_before=?
                """, (rs,n) -> new Score(rs.getLong(1),rs.getLong(2),rs.getBoolean(3),rs.getBoolean(4)),
                DateTimeUtils.toUserLocalDate(start), DateTimeUtils.toUserLocalDate(end));
    }

    public OptionalInt points(long member, LocalDateTime start, LocalDateTime end) {
        if (!closed(end)) return OptionalInt.empty();
        var from = DateTimeUtils.toUserLocalDate(start);
        var until = DateTimeUtils.toUserLocalDate(end);
        // Members who joined after settlement have no score for this period.
        Integer score = db.queryForObject("""
                SELECT IF(EXISTS(SELECT 1 FROM semester_score WHERE starts_on=? AND ends_before=?),
                   COALESCE((SELECT points FROM semester_score WHERE starts_on=? AND user_id=?),0), NULL)
                """, Integer.class, from, until, from, member);
        return score == null ? OptionalInt.empty() : OptionalInt.of(score);
    }
}
