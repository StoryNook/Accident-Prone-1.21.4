package com.storynook.nanny;

import java.util.UUID;

/**
 * Which bedtime, nap and wake-up lines she says (pure, no Bukkit, unit tested). One line per
 * put-down, one per wake-up, never the same kind to the same little again within a few minutes (a
 * carry that is regrabbed or retried puts them down again), and no good-morning line when the night
 * ended right after the little was put down (the whole server slept and the night was skipped).
 * The written line is the only one for a crib: the AI "carried_to_crib" reaction is not fired on top.
 */
public final class BedLines {

    public enum Kind { BEDTIME, NAP, WAKE_MORNING, WAKE_NAP }

    /** The same kind of line is not said to the same little again within this long. */
    public static final long REPEAT_MS = 5L * 60_000L;
    /** A night that ends within this long of the little being put down gets no good-morning line. */
    public static final long QUICK_NIGHT_MS = 20_000L;

    private final LineGate gate = new LineGate();

    private static String key(UUID little, String what) {
        return little + ":" + what;
    }

    /** Records that the little was put down now (whether or not a line is said), for the quick-night rule. */
    public void putDown(UUID little, long now) {
        gate.mark(key(little, "putdown"), now);
    }

    /** True when she may say the put-down line now (bedtime or nap); records it. */
    public boolean sayPutDown(UUID little, boolean night, long now) {
        return gate.claim(key(little, night ? "bedtime" : "nap"), now, REPEAT_MS);
    }

    /**
     * True when she may say the wake-up line now; records it. False when the little was put down
     * moments ago (the night was skipped), or the same kind was said within the repeat window.
     */
    public boolean sayWake(UUID little, boolean morning, long now) {
        if (gate.since(key(little, "putdown"), now) < QUICK_NIGHT_MS) return false;
        return gate.claim(key(little, morning ? "wake" : "wakenap"), now, REPEAT_MS);
    }
}
