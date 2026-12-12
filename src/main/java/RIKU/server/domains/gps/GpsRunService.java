package RIKU.server.domains.gps;

import RIKU.server.domains.user.entity.User;
import RIKU.server.domains.user.repository.UserRepository;
import RIKU.server.global.entity.BaseStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class GpsRunService {
    private final GpsRuns runs;
    private final UserRepository users;

    public List<RunSummary> list(Long ownerId) {
        return runs.summaries(ownerId);
    }

    public SavedRun get(Long ownerId, String id) {
        return requireRun(ownerId, id).detail();
    }

    @Transactional
    public RunSummary save(Long ownerId, SavedRun input) {
        User owner = lockOwner(ownerId);
        var existing = runs.findByOwnerIdAndClientId(ownerId, input.id());
        if (existing.isEmpty()) return runs.save(new GpsRun(owner, input)).summary();
        if (!existing.get().detail().equals(input)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "같은 ID의 다른 러닝 기록이 있습니다.");
        }
        return existing.get().summary();
    }

    @Transactional
    public RunSummary removeRoute(Long ownerId, String id) {
        lockOwner(ownerId);
        GpsRun run = requireRun(ownerId, id);
        run.removeRoute();
        return run.summary();
    }

    @Transactional
    public void delete(Long ownerId, String id) {
        lockOwner(ownerId);
        runs.delete(requireRun(ownerId, id));
    }

    // Serialize the first insert and subsequent mutations even when there is
    // no run row yet. The database also enforces the composite unique key.
    private User lockOwner(Long ownerId) {
        return users.findForUpdate(ownerId)
                .filter(user -> user.getStatus() == BaseStatus.ACTIVE)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    private GpsRun requireRun(Long ownerId, String id) {
        SavedRun.requireId(id);
        return runs.findByOwnerIdAndClientId(ownerId, id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "GPS 러닝 기록을 찾을 수 없습니다."));
    }
}
