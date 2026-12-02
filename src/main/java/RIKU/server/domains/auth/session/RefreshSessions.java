package RIKU.server.domains.auth.session;

import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface RefreshSessions extends JpaRepository<RefreshSession, String> {
    @Modifying
    @Query("delete from RefreshSession s where s.id=:id and s.userId=:userId and s.expiresAt>:now")
    int consume(String id, Long userId, Instant now);

    @Modifying
    @Query("delete from RefreshSession s where s.expiresAt<=:now")
    int purge(Instant now);
}
