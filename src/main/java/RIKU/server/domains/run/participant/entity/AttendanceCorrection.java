package RIKU.server.domains.run.participant.entity;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/** Append-only. Keep the sequence even if the corresponding points are removed. */
@Entity
@Immutable
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "attendance_correction")
public class AttendanceCorrection {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long postId;
    private Long userId;
    private Long actorId;
    @Enumerated(EnumType.STRING) private ParticipantStatus oldStatus;
    @Enumerated(EnumType.STRING) private ParticipantStatus newStatus;
    private LocalDateTime changedAt;

    public record Change(long userId, ParticipantStatus before, ParticipantStatus after) {}

    public static void append(JdbcTemplate db, long postId, long actorId, List<Change> changes) {
        if (changes.isEmpty()) return;
        var now = LocalDateTime.now(ZoneOffset.UTC);
        db.batchUpdate("""
                INSERT INTO attendance_correction(post_id,user_id,actor_id,old_status,new_status,changed_at)
                VALUES (?,?,?,?,?,?)
                """, changes, 250, (ps, change) -> {
            ps.setLong(1, postId);
            ps.setLong(2, change.userId());
            ps.setLong(3, actorId);
            ps.setString(4, change.before().name());
            ps.setString(5, change.after().name());
            ps.setObject(6, now);
        });
    }
}
