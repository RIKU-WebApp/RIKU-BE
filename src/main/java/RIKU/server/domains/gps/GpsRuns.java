package RIKU.server.domains.gps;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

interface GpsRuns extends Repository<GpsRun, Long> {
    // Never fetch route blobs for the history view.
    @Query("""
            select new RIKU.server.domains.gps.RunSummary(
                r.clientId, r.startedAt, r.elapsedMs, r.distanceM, r.activeMs, true, r.revision, r.pointCount)
            from GpsRun r where r.owner.id = :ownerId order by r.startedAt desc, r.id desc
            """)
    List<RunSummary> summaries(@Param("ownerId") Long ownerId);

    Optional<GpsRun> findByOwnerIdAndClientId(Long ownerId, String clientId);
    GpsRun save(GpsRun run);
    void delete(GpsRun run);
}
