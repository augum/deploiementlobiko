package lobiko.com.services;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

/** Limiteur à fenêtre fixe, en mémoire : le quota s'applique par instance. */
class RateLimiter {
    private static final int MAX_KEYS = 10_000;

    private record Window(long endNanos, int count) {
    }

    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    boolean tryAcquire(String key, int max, Duration duration) {
        long now = System.nanoTime();
        if (windows.size() > MAX_KEYS) {
            windows.values().removeIf(w -> w.endNanos() - now <= 0);
        }
        Window updated = windows.compute(key, (k, w) -> w == null || w.endNanos() - now <= 0
                ? new Window(now + duration.toNanos(), 1)
                : new Window(w.endNanos(), Math.min(w.count() + 1, max + 1)));
        return updated.count() <= max;
    }
}
