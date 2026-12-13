package RIKU.server.domains.season;

import RIKU.server.global.util.DateTimeUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Component
public class SeasonProvider {

    @Value("${season.start-date}")
    private LocalDate seasonStartDate;

    // The former September 1 setting must match the official date used by RankHonors.
    private LocalDate officialStart() {
        return LocalDate.of(2026, 9, 1).equals(seasonStartDate) ? LocalDate.of(2026, 8, 31) : seasonStartDate;
    }

    public LocalDateTime seasonStartUtc() {
        return DateTimeUtils.startOfDayUtc(officialStart());
    }

    public LocalDateTime seasonEndUtc() {
        var end = SemesterCalendar.endExclusive(officialStart(), null);
        return end == null ? null : DateTimeUtils.startOfDayUtc(end);
    }

}
