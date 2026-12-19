package com.storynook.nanny.tasks.carry;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;

/**
 * Pure bookkeeping for "this little is in a Nanny's arms, so the carry itself must not hurt them".
 *
 * <p>A passenger of a player-shaped entity rides at head height, so under a low ceiling, in a
 * doorway or on stairs the little's head ends up inside blocks. The damage that causes (and the
 * bump when she sets them down) is not the little's fault and is not something a mob did, so it is
 * cancelled while they are carried and for a short grace period afterwards. Mobs, fire, drowning,
 * the void and players still hurt as usual: only the causes in {@link #cancels} are covered.
 *
 * <p>One map, little id to the time the cover ends. A carry mark is refreshed on every carry tick
 * and also ends by itself after {@link #CARRY_MARK_MS}, so a carry that dies without telling us
 * cannot leave anybody covered for ever. No Bukkit entities here, so it is unit tested directly.
 */
public final class CarryDamageShield {

    /** How long the cover lasts after the little is set down (about two seconds). */
    public static final long GRACE_MS = 2_000L;
    /** A carry mark that is not refreshed ends by itself after this long. */
    public static final long CARRY_MARK_MS = 20_000L;

    private final Map<UUID, Long> coveredUntil = new ConcurrentHashMap<>();

    /** The little is being carried right now (call on pick-up and again on every carry tick). */
    public void carried(UUID little, long nowMs) {
        if (little != null) coveredUntil.put(little, nowMs + CARRY_MARK_MS);
    }

    /** The little was set down or got away: cover them for the grace period only. Ignored if not marked. */
    public void released(UUID little, long nowMs) {
        if (little == null) return;
        coveredUntil.computeIfPresent(little, (id, until) -> Math.min(until, nowMs + GRACE_MS));
    }

    /** Drop the mark at once (quit, death). */
    public void forget(UUID little) {
        if (little != null) coveredUntil.remove(little);
    }

    /** True while the little is carried or inside the grace period. Expired marks are dropped. */
    public boolean covers(UUID little, long nowMs) {
        if (little == null) return false;
        Long until = coveredUntil.get(little);
        if (until == null) return false;
        if (nowMs >= until) {
            coveredUntil.remove(little, until);
            return false;
        }
        return true;
    }

    /** How many littles are marked (tests and diagnostics). */
    public int size() { return coveredUntil.size(); }

    /** The damage the carry itself causes. Everything else (mobs, fire, drowning, void, players) still counts. */
    public static boolean cancels(DamageCause cause) {
        if (cause == null) return false;
        switch (cause) {
            case SUFFOCATION:     // head inside a block
            case CONTACT:         // cactus or berry bush passed through
            case FLY_INTO_WALL:   // speed of the carry against a wall
            case CRAMMING:        // too many entities in one spot
            case FALL:            // the drop when set down
                return true;
            default:
                return false;
        }
    }
}
