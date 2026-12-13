package RIKU.server.domains.season;

import java.time.LocalDate;
import java.util.Map;

/** Official Korean calendar dates. Closing a ranking does not start a new term. */
public final class SemesterCalendar {
    private SemesterCalendar() {}

    public static final LocalDate AUTUMN_CLOSE = LocalDate.of(2026, 12, 16);
    private static final Map<LocalDate, LocalDate> CLOSINGS = Map.of(
            LocalDate.of(2026, 8, 31), AUTUMN_CLOSE);

    public static LocalDate endExclusive(LocalDate start, LocalDate nextStart) {
        return CLOSINGS.getOrDefault(start, nextStart);
    }
}
