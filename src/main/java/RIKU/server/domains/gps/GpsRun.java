package RIKU.server.domains.gps;

import RIKU.server.domains.user.entity.User;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Table(name = "gps_run",
        uniqueConstraints = @UniqueConstraint(name = "uq_gps_owner_client", columnNames = {"user_id", "client_id"}),
        indexes = @Index(name = "ix_gps_owner_time", columnList = "user_id,started_at,id"))
class GpsRun {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User owner;

    @Column(name = "client_id", length = 43, nullable = false)
    private String clientId;
    @Column(name = "started_at", nullable = false)
    private double startedAt;
    @Column(name = "elapsed_ms", nullable = false)
    private double elapsedMs;
    @Column(name = "distance_m", nullable = false)
    private double distanceM;
    @Column(name = "active_ms", nullable = false)
    private double activeMs;
    @Column(nullable = false)
    private long revision;
    @Column(name = "point_count", nullable = false)
    private int pointCount;
    @Lob @Column(columnDefinition = "MEDIUMBLOB")
    private byte[] route;

    protected GpsRun() {}

    GpsRun(User owner, SavedRun run) {
        this.owner = owner;
        clientId = run.id();
        startedAt = run.startedAt();
        elapsedMs = run.elapsedMs();
        distanceM = run.distanceM();
        activeMs = run.activeMs();
        revision = run.revision();
        pointCount = run.pointCount();
        route = run.encodeRoute();
    }

    RunSummary summary() {
        return new RunSummary(clientId, startedAt, elapsedMs, distanceM, activeMs, true, revision, pointCount);
    }

    SavedRun detail() {
        return SavedRun.restore(summary(), route);
    }

    void removeRoute() {
        if (route != null) {
            route = null;
            pointCount = 0;
            revision++;
        }
    }
}
