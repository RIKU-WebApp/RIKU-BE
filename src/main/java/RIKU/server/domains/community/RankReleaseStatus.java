package RIKU.server.domains.community;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import RIKU.server.domains.season.SemesterCalendar;
import java.time.LocalDate;

/** Public deployment gate. Contains no member identity, score or private badge data. */
@RestController
public class RankReleaseStatus {
    private final JdbcTemplate db;
    private final BadgeStorage storage;
    public RankReleaseStatus(JdbcTemplate db, BadgeStorage storage) {
        this.db = db; this.storage = storage;
    }
    public record Status(String release, LocalDate endsBefore, boolean settled, int issuedCount) {}

    private Status cached;
    private long expiresAt;

    @org.springframework.transaction.event.TransactionalEventListener
    public synchronized void settled(SemesterReleased event) { cached = null; }

    @GetMapping("/public/releases/2026-autumn-honors")
    public ResponseEntity<Status> status() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(current());
    }

    private synchronized Status current() {
        long now = System.nanoTime();
        if (cached != null && now - expiresAt < 0) return cached;
        var pending = new Status("2026-autumn-honors", SemesterCalendar.AUTUMN_CLOSE, false, 0);
        var result = storage.hasRanks() ? db.query("""
                SELECT p.ends_before,p.settled,COUNT(h.user_id) AS issued
                FROM rank_honor_period p LEFT JOIN rank_honor h ON h.kind=p.kind AND h.starts_on=p.starts_on
                WHERE p.kind='SEMESTER' AND p.starts_on='2026-08-31'
                GROUP BY p.ends_before,p.settled
                """, rs -> rs.next() ? new Status(pending.release(),rs.getDate(1).toLocalDate(),rs.getBoolean(2),rs.getInt(3)) : pending) : pending;
        cached = result;
        expiresAt = now + (result.settled() && result.issuedCount() > 0 ? 30_000_000_000L : 300_000_000L);
        return result;
    }
}

record SemesterReleased() {}
