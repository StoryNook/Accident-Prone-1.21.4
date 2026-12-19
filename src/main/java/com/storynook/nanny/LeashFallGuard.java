package com.storynook.nanny;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;

/**
 * "The leash must never be the cause of fall damage." Every tug and snap-back marks the little; fall
 * damage inside {@link #WINDOW_MS} after the last mark is cancelled by {@link LeashFallListener}.
 * Anything else (mobs, fire, a fall long after the last tug) still hurts. Pure bookkeeping, tested.
 */
public final class LeashFallGuard {
    /** About three seconds after the last tug or snap-back. */
    public static final long WINDOW_MS = 3_000L;

    private final Map<UUID, Long> until = new ConcurrentHashMap<>();

    /** The leash just pulled or placed this little. */
    public void pulled(UUID little, long nowMs) {
        if (little != null) until.put(little, nowMs + WINDOW_MS);
    }

    public void forget(UUID little) {
        if (little != null) until.remove(little);
    }

    /** True inside the window; an expired mark is dropped. */
    public boolean covers(UUID little, long nowMs) {
        if (little == null) return false;
        Long u = until.get(little);
        if (u == null) return false;
        if (nowMs >= u) { until.remove(little, u); return false; }
        return true;
    }

    public int size() { return until.size(); }

    /** The decision: cancel only fall damage, and only while covered. */
    public static boolean cancels(DamageCause cause, boolean covered) {
        return covered && cause == DamageCause.FALL;
    }
}
