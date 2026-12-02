package RIKU.server.domains.auth.session;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name="refresh_session")
public class RefreshSession {
    @Id private String id;
    private Long userId;
    private Instant expiresAt;

    protected RefreshSession() {}
    public RefreshSession(String id, Long userId, Instant expiresAt) {
        this.id = id;
        this.userId = userId;
        this.expiresAt = expiresAt;
    }
}
