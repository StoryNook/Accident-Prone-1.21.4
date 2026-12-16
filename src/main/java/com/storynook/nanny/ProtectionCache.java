package com.storynook.nanny;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;

/**
 * The remembering part of {@link Protection}, with no server in it so it can be tested.
 *
 * <p>It keeps two things. First, the answers other plugins gave about a block (allowed or
 * refused), for a few minutes, so a claim plugin is asked once per block and not every two
 * seconds. Second, small "has this been said lately" throttles: the spoken refusal sentence
 * (once per Nanny per ten minutes) and the log warning about a broken plugin (once a minute).
 * Time comes from an injectable clock.</p>
 */
public final class ProtectionCache {

    /** How long an answer is kept, allow or deny alike. */
    public static final long ANSWER_TTL_MS = 5L * 60_000L;
    /** How long before the same Nanny says the refusal sentence again. */
    public static final long SAY_EVERY_MS = 10L * 60_000L;
    /** How long between two log warnings about a failing third-party listener. */
    public static final long WARN_EVERY_MS = 60_000L;
    /** Above this many entries, expired ones are swept out. */
    public static final int PRUNE_AT = 2000;

    private record Entry(boolean allow, long until) {}

    private final LongSupplier clock;
    private final Map<UUID, Map<String, Entry>> answers = new HashMap<>();
    private final Map<UUID, Long> lastSaid = new HashMap<>();
    private int size;
    private long lastWarn = Long.MIN_VALUE;

    public ProtectionCache(LongSupplier clock) {
        this.clock = clock;
    }

    /** The remembered answer: TRUE allowed, FALSE refused, null when unknown or expired. */
    public synchronized Boolean get(UUID nanny, String key) {
        Map<String, Entry> m = answers.get(nanny);
        if (m == null) return null;
        Entry e = m.get(key);
        if (e == null) return null;
        if (clock.getAsLong() >= e.until()) {
            m.remove(key);
            size--;
            return null;
        }
        return e.allow();
    }

    /** Remember an answer for {@link #ANSWER_TTL_MS}. */
    public synchronized void put(UUID nanny, String key, boolean allow) {
        if (size > PRUNE_AT) prune();
        Map<String, Entry> m = answers.computeIfAbsent(nanny, k -> new HashMap<>());
        if (m.put(key, new Entry(allow, clock.getAsLong() + ANSWER_TTL_MS)) == null) size++;
    }

    /** Drop everything remembered for this Nanny. */
    public synchronized void forget(UUID nanny) {
        Map<String, Entry> m = answers.remove(nanny);
        if (m != null) size -= m.size();
        lastSaid.remove(nanny);
    }

    /** Number of remembered answers (for tests). */
    public synchronized int size() {
        return size;
    }

    /** True at most once per {@link #SAY_EVERY_MS} for this Nanny. */
    public synchronized boolean sayOnce(UUID nanny) {
        long now = clock.getAsLong();
        Long last = lastSaid.get(nanny);
        if (last != null && now - last < SAY_EVERY_MS) return false;
        lastSaid.put(nanny, now);
        return true;
    }

    /** True at most once per {@link #WARN_EVERY_MS}. */
    public synchronized boolean warnOnce() {
        long now = clock.getAsLong();
        if (lastWarn != Long.MIN_VALUE && now - lastWarn < WARN_EVERY_MS) return false;
        lastWarn = now;
        return true;
    }

    private void prune() {
        long now = clock.getAsLong();
        int left = 0;
        for (Iterator<Map<String, Entry>> it = answers.values().iterator(); it.hasNext();) {
            Map<String, Entry> m = it.next();
            m.values().removeIf(e -> now >= e.until());
            if (m.isEmpty()) it.remove();
            else left += m.size();
        }
        size = left;
    }
}
