package RIKU.server.domains.run.recruitment;

import java.math.BigDecimal;
import java.util.List;
import lombok.Getter;
import lombok.Setter;

/** Multipart forms omit replaceGroups to preserve the existing plans. */
@Getter @Setter
public class GroupSettings {
    private boolean replaceGroups;
    private List<Row> groupPlans = new java.util.ArrayList<>();
    private boolean replacePacers;

    @Getter @Setter
    public static class Row {
        private String name;
        private String pace;
        private BigDecimal distanceKm;
        private Integer capacity;
    }
    public List<RunRecruitment.GroupPlan> plans() {
        if (groupPlans == null || groupPlans.size() > 20 || groupPlans.stream().anyMatch(java.util.Objects::isNull)) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST, "그룹 설정을 확인해주세요.");
        }
        return groupPlans.stream().map(row -> new RunRecruitment.GroupPlan(
                row.name, row.pace, row.distanceKm, row.capacity)).toList();
    }
}
