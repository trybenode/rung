package com.trybenode.rung.auth;

import java.time.Clock;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Single-instance protection; use a shared gateway limiter for multiple
 * instances.
 */
@Component
public class AuthRateLimiter {
    private static final long WINDOW_MS = 60_000;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private final Clock clock = Clock.systemUTC();

    public void check(String operation, String remoteAddress, int limit) {
        long now = clock.millis();
        String key = operation + ":" + remoteAddress;
        if (windows.size() >= 10_000) {
            windows.entrySet().removeIf(e -> e.getValue().expiresAt < now);
            if (windows.size() >= 10_000 && !windows.containsKey(key))
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Authentication capacity exceeded");
        }
        Window result = windows.compute(key, (k, old) -> old == null || old.expiresAt < now
                ? new Window(now + WINDOW_MS, 1)
                : new Window(old.expiresAt, old.count + 1));
        if (result.count > limit)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many authentication attempts");
    }

    private record Window(long expiresAt, int count) {
    }
}
