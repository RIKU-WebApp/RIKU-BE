package RIKU.server.domains.gps;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.List;
import java.util.regex.Pattern;

public record SavedRun(String id, double startedAt, double elapsedMs, double distanceM, double activeMs,
                       boolean finished, long revision, int pointCount, List<Point> points) {
    private static final int MAX_BYTES = 4 * 1024 * 1024;
    private static final int MAX_POINTS = 20_000;
    private static final Pattern ID = Pattern.compile("[0-9]{1,10}(?:-[0-9]{1,10}){3}");
    private static final JsonMapper JSON = JsonMapper.builder(JsonFactory.builder()
                    .streamReadConstraints(StreamReadConstraints.builder()
                            .maxNestingDepth(4).maxNameLength(32).maxNumberLength(64)
                            .maxStringLength(64).maxTokenCount(380_000).build()).build())
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .build();

    public record Point(double lat, double lng, double accuracy, double t, Double speed,
                        int segment, double distanceM, double activeMs) {
        @Override public String toString() { return "[private GPS point]"; }
    }

    @Override public String toString() { return "[private GPS run]"; }

    // Bound chunked uploads too. Do not let Jackson errors containing input values
    // reach the default MVC exception logger or open a transaction while uploading.
    static SavedRun read(String id, HttpServletRequest request) throws IOException {
        requireId(id);
        if (request.getContentLengthLong() > MAX_BYTES) throw tooLarge();
        byte[] bytes = request.getInputStream().readNBytes(MAX_BYTES + 1);
        if (bytes.length > MAX_BYTES) throw tooLarge();
        try {
            SavedRun run = JSON.readValue(bytes, SavedRun.class);
            if (run == null || !id.equals(run.id())) throw invalid();
            run.validate();
            return run;
        } catch (JsonProcessingException malformed) {
            throw invalid();
        }
    }

    static void requireId(String id) {
        if (!ID.matcher(id).matches()) throw invalid();
        for (String part : id.split("-")) {
            if (Long.parseLong(part) > 0xffff_ffffL) throw invalid();
        }
    }

    private void validate() {
        if (pointCount > MAX_POINTS || (points != null && points.size() > MAX_POINTS)) throw tooLarge();
        if (!finished || revision < 1 || revision >= 9_007_199_254_740_991L ||
                points == null || pointCount != points.size() ||
                !timestamp(startedAt) || !between(elapsedMs, 0, 172_800_000) ||
                !between(distanceM, 0, 500_000) || !between(activeMs, 0, elapsedMs + 0.001)) throw invalid();
        double distance = 0;
        double active = 0;
        int segment = 0;
        for (int i = 0; i < points.size(); i++) {
            Point p = points.get(i);
            if (p == null || !between(p.lat, -90, 90) || !between(p.lng, -180, 180) ||
                    !(p.accuracy > 0 && p.accuracy <= 35) || !timestamp(p.t) ||
                    (p.speed != null && !between(p.speed, -1, 150)) ||
                    p.segment < segment || p.segment > segment + 1 || (i == 0 && p.segment != 0) ||
                    !between(p.distanceM, distance, distanceM) || !between(p.activeMs, active, activeMs)) {
                throw invalid();
            }
            // Segment starts never count a jump across a pause or signal loss.
            // Device timestamps can change; the monotonic counters are authoritative.
            if ((i == 0 || p.segment != segment) && (p.distanceM != distance || p.activeMs != active)) {
                throw invalid();
            }
            distance = p.distanceM;
            active = p.activeMs;
            segment = p.segment;
        }
        // A runner may have removed all coordinates on the device before syncing.
        if (!points.isEmpty() && (distance != distanceM || active != activeMs)) throw invalid();
    }

    private static boolean timestamp(double value) {
        return value > 0 && value <= 8_640_000_000_000_000L;
    }

    private static boolean between(double value, double min, double max) {
        return value >= min && value <= max;
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "GPS 러닝 기록 형식이 올바르지 않습니다.");
    }

    private static ResponseStatusException tooLarge() {
        return new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "GPS 러닝 기록이 저장 한도를 초과했습니다.");
    }

    byte[] encodeRoute() {
        if (points.isEmpty()) return null;
        try {
            return JSON.writeValueAsBytes(points);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("GPS 경로를 저장할 수 없습니다.");
        }
    }

    static SavedRun restore(RunSummary s, byte[] route) {
        try {
            List<Point> points = route == null ? List.of() : List.of(JSON.readValue(route, Point[].class));
            return new SavedRun(s.id(), s.startedAt(), s.elapsedMs(), s.distanceM(), s.activeMs(),
                    true, s.revision(), s.pointCount(), points);
        } catch (IOException e) {
            throw new IllegalStateException("GPS 경로를 읽을 수 없습니다.");
        }
    }
}
