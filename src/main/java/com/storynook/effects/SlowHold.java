package com.storynook.effects;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * One owner for the plugin's Slowness effect (pure, no Bukkit types, unit tested).
 * Every system that wants a player slowed (diaper fullness, rash, the Nanny's leash) registers a
 * reason with an amplifier; the effect is the highest of the active reasons. {@link #reconcile} says
 * what to do to the potion effect: nothing when it already matches (so it never blinks or re-zooms the
 * view), apply when it is missing, weaker or about to lapse, remove only when no reason is left and
 * the effect on the player is the one we put there (never a vanilla or other plugin's slowness).
 */
public final class SlowHold {
    /** Length of each application. Short, so a lapse after a logout or restart clears itself quickly. */
    public static final int DURATION_TICKS = 100;
    /** Refresh (same level, so no visual change) when this little is left. */
    public static final int REFRESH_BELOW_TICKS = 40;

    public enum Kind { NONE, APPLY, REMOVE }

    public static final class Action {
        public final Kind kind;
        public final int amplifier;
        Action(Kind kind, int amplifier) { this.kind = kind; this.amplifier = amplifier; }
        @Override public String toString() { return kind + (kind == Kind.APPLY ? "(" + amplifier + ")" : ""); }
    }

    private static final Action NONE = new Action(Kind.NONE, -1);

    private final Map<UUID, Map<String, Integer>> reasons = new HashMap<>();
    private final Map<UUID, Integer> owned = new HashMap<>();

    /** Registers or changes a reason. Amplifier 0 is Slowness I; a negative amplifier clears the reason. */
    public void set(UUID player, String reason, int amplifier) {
        if (amplifier < 0) { clear(player, reason); return; }
        reasons.computeIfAbsent(player, k -> new HashMap<>()).put(reason, amplifier);
    }

    public void clear(UUID player, String reason) {
        Map<String, Integer> m = reasons.get(player);
        if (m == null) return;
        m.remove(reason);
        if (m.isEmpty()) reasons.remove(player);
    }

    /** Highest active amplifier, or -1 for none. */
    public int desired(UUID player) {
        Map<String, Integer> m = reasons.get(player);
        int best = -1;
        if (m != null) for (int v : m.values()) best = Math.max(best, v);
        return best;
    }

    /** Forgets everything about a player (on quit). An effect still on them lapses by itself. */
    public void forget(UUID player) {
        reasons.remove(player);
        owned.remove(player);
    }

    /**
     * @param currentAmp       amplifier of the Slowness on the player now, or null when there is none
     * @param remainingTicks   its remaining duration (ignored when currentAmp is null)
     */
    public Action reconcile(UUID player, Integer currentAmp, int remainingTicks) {
        int want = desired(player);
        Integer ours = owned.get(player);
        boolean currentIsOurs = currentAmp != null && ours != null && currentAmp.intValue() == ours.intValue();
        if (want < 0) {
            owned.remove(player);
            return currentIsOurs ? new Action(Kind.REMOVE, -1) : NONE;
        }
        if (currentAmp == null) return apply(player, want);
        if (currentIsOurs) {
            if (ours.intValue() != want || remainingTicks < REFRESH_BELOW_TICKS) return apply(player, want);
            return NONE;
        }
        // Someone else's slowness: leave it when it is as strong as we need, otherwise raise it.
        if (currentAmp.intValue() >= want) { owned.remove(player); return NONE; }
        return apply(player, want);
    }

    private Action apply(UUID player, int amplifier) {
        owned.put(player, amplifier);
        return new Action(Kind.APPLY, amplifier);
    }
}
