package com.storynook.nanny;


import com.storynook.PlayerStatsManagement.PlayerStats;

/**
 * The one place a change of a player's protection type is reported from: {@code PlayerStats.applyUnderwear}.
 * Whatever changes the type (right-click with an item, the changing table, a command) is seen by the
 * rule from there. Changes that are not the little's own doing wrap themselves in {@link #exempt}: the
 * Nanny's own changes, a caregiver changing someone, a diaper punishment, an admin command.
 * Main thread only (as is everything that touches PlayerStats).
 */
public final class SelfChangeGuard {

    private SelfChangeGuard() {}

    public interface Hook { void typeChanged(PlayerStats stats, int oldType, int newType); }
    private static volatile Hook hook;
    private static int depth;

    public static void setHook(Hook h) { hook = h; }

    /** Runs {@code r} with type changes not counted as the little's own. */
    public static void exempt(Runnable r) {
        depth++;
        try { r.run(); } finally { depth--; }
    }

    public static boolean isExempt() { return depth > 0; }

    /** When each player's type was last changed by somebody else (an exempt change), for the check-up. */
    private static final java.util.Map<java.util.UUID, Long> EXEMPT_AT = new java.util.concurrent.ConcurrentHashMap<>();

    /** The last time something exempt (her, a caregiver, a command) changed this player's protection type; 0 if never. */
    public static long lastExemptChangeAt(java.util.UUID player) {
        Long t = player == null ? null : EXEMPT_AT.get(player);
        return t == null ? 0L : t;
    }

    /** Called by PlayerStats when the type really changed. Never throws. */
    public static void notifyChange(PlayerStats stats, int oldType, int newType) {
        if (depth > 0 && oldType != newType && stats != null && stats.getPlayerUUID() != null) {
            EXEMPT_AT.put(stats.getPlayerUUID(), System.currentTimeMillis());
        }
        Hook h = hook;
        if (h == null || depth > 0 || oldType == newType) return;
        try { h.typeChanged(stats, oldType, newType); } catch (Throwable ignored) { /* never break a stat change */ }
    }
}
