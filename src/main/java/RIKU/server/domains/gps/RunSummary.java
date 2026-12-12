package RIKU.server.domains.gps;

public record RunSummary(String id, double startedAt, double elapsedMs, double distanceM,
                         double activeMs, boolean finished, long revision, int pointCount) {
}
