package com.storynook.nanny;

import java.util.HashMap;
import java.util.Map;

/**
 * A small reusable rate limiter for things she says (pure, no Bukkit, unit tested). A line is
 * identified by a key (for example "<little>:bedtime"); it may be said again only once its window
 * has passed. {@link #claim} both asks and records, {@link #quiet} only asks. Not thread-safe on
 * its own: callers use it from the main thread, as the rest of the Nanny speech does.
 *
 * <p>{@link Protection#sayRefusedOnce} uses a fixed ten minutes per Nanny, and
 * {@code NannyChatEngine.speakIfNearby} throttles per category for the AI and written lines of
 * events; neither can express "this exact line to this little, not again for a few minutes"
 * for lines a task says itself, so this does.
 */
public final class LineGate {

    private final Map<String, Long> last = new HashMap<>();

    /** True (and recorded) when the key has not been claimed within {@code windowMs}. */
    public boolean claim(String key, long now, long windowMs) {
        if (!quiet(key, now, windowMs)) return false;
        last.put(key, now);
        if (last.size() > 4000) last.values().removeIf(t -> now - t > 3_600_000L);
        return true;
    }

    /** True when the key has not been claimed within {@code windowMs}. Records nothing. */
    public boolean quiet(String key, long now, long windowMs) {
        Long t = last.get(key);
        return t == null || now - t >= windowMs;
    }

    /** Records the moment without asking (something happened that the key should remember). */
    public void mark(String key, long now) {
        last.put(key, now);
    }

    /** Milliseconds since the key was last claimed or marked; Long.MAX_VALUE when never. */
    public long since(String key, long now) {
        Long t = last.get(key);
        return t == null ? Long.MAX_VALUE : now - t;
    }

    public void forget(String key) {
        last.remove(key);
    }
}
