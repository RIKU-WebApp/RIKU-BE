package RIKU.server.domains.gps;

import RIKU.server.global.response.BaseResponse;
import RIKU.server.security.AuthMember;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/user/gps-runs")
@RequiredArgsConstructor
public class GpsRunController {
    private final GpsRunService service;

    // The shared envelope suppresses empty lists. Here an empty history is a
    // successful sync and clients must be able to distinguish it from no result.
    static final class History extends BaseResponse<List<RunSummary>> {
        History(List<RunSummary> summaries) { super(summaries); }
        @Override @JsonInclude(JsonInclude.Include.ALWAYS)
        public List<RunSummary> getResult() { return super.getResult(); }
    }

    @GetMapping
    public BaseResponse<List<RunSummary>> list(@AuthenticationPrincipal AuthMember member) {
        return new History(service.list(member.getId()));
    }

    @GetMapping("/{id}")
    public BaseResponse<SavedRun> detail(@AuthenticationPrincipal AuthMember member, @PathVariable String id) {
        return new BaseResponse<>(service.get(member.getId(), id));
    }

    @PutMapping(value = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public BaseResponse<RunSummary> save(@AuthenticationPrincipal AuthMember member, @PathVariable String id,
                                         HttpServletRequest request) throws IOException {
        return new BaseResponse<>(service.save(member.getId(), SavedRun.read(id, request)));
    }

    @DeleteMapping("/{id}/route")
    public BaseResponse<RunSummary> removeRoute(@AuthenticationPrincipal AuthMember member, @PathVariable String id) {
        return new BaseResponse<>(service.removeRoute(member.getId(), id));
    }

    @DeleteMapping("/{id}")
    public BaseResponse<Map<String, Boolean>> delete(@AuthenticationPrincipal AuthMember member, @PathVariable String id) {
        service.delete(member.getId(), id);
        return new BaseResponse<>(Map.of("deleted", true));
    }
}
