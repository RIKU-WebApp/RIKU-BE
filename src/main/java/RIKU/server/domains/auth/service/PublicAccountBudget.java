package RIKU.server.domains.auth.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class PublicAccountBudget {
    private record Key(String action, String account) {}
    private final Cache<Key, AtomicInteger> attempts = Caffeine.newBuilder()
            .maximumSize(20_000).expireAfterWrite(Duration.ofMinutes(1)).build();

    public void check(String action, String account) {
        if (account == null || account.isBlank() || account.length() > 255) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "학번을 확인해주세요.");
        }
        var key = new Key(action, account.strip().toLowerCase(Locale.ROOT));
        if (attempts.get(key, ignored -> new AtomicInteger()).incrementAndGet() > 15) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "잠시 후 다시 시도해주세요.");
        }
    }
}
