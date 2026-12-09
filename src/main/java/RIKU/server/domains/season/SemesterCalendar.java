package RIKU.server.domains.season;

import java.time.LocalDate;
import java.util.Map;

/** Official Korean calendar dates. Closing a ranking does not start a new term. */
public final class SemesterCalendar {
    private SemesterCalendar() {}

    private static final Map<LocalDate, LocalDate> CLOSINGS = Map.of(
            LocalDate.of(2026, 8, 31), LocalDate.of(2026, 12, 18));

    public static LocalDate endExclusive(LocalDate start, LocalDate nextStart) {
        return CLOSINGS.getOrDefault(start, nextStart);
    }
}
