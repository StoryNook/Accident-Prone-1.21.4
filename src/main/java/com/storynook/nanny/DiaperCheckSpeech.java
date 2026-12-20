package com.storynook.nanny;

import java.util.HashMap;
import java.util.Map;

/**
 * Whether she says the result of a diaper check aloud (pure Java, unit tested). The check always
 * happens and is logged; she only stays silent when she already said the same result to the same
 * little a short while ago, unless the little asked for the check or the result is worse.
 */
public final class DiaperCheckSpeech {

    /** The same result is not said again within this time. */
    public static final long QUIET_MS = 10L * 60_000L;

    private record Last(DiaperCheckResult.Result result, long at) {}

    private final Map<String, Last> lastSpoken = new HashMap<>();

    /** dry < wet little < wet lot < messy < leaking (underwear results sit beside their diaper kin). */
    static int rank(DiaperCheckResult.Result r) {
        switch (r) {
            case DRY: case UNDERWEAR_DRY: return 0;
            case WET_LITTLE: case UNDERWEAR_ACCIDENT: return 1;
            case WET_LOT: return 2;
            case MESSY: return 3;
            default: return 4;
        }
    }

    /** Pure decision. */
    static boolean shouldSpeak(DiaperCheckResult.Result last, long lastAt, DiaperCheckResult.Result now, long nowAt, boolean asked) {
        if (asked || last == null) return true;
        if (nowAt - lastAt >= QUIET_MS) return true;
        if (rank(now) > rank(last)) return true;
        return now != last;
    }

    /** Decides and, when she may speak, remembers it. {@code key} is nanny + little. */
    public synchronized boolean claim(String key, DiaperCheckResult.Result result, long now, boolean asked) {
        Last l = lastSpoken.get(key);
        boolean speak = shouldSpeak(l == null ? null : l.result(), l == null ? 0 : l.at(), result, now, asked);
        if (speak) lastSpoken.put(key, new Last(result, now));
        return speak;
    }
}
