package com.storynook.nanny;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Pure-Java gate that decides whether an arm swing (or damage event) should be
 * treated as a real punch on a Nanny NPC.
 *
 * <p>The arm swings for many non-attack actions (placing the Nanny Egg,
 * right-clicking with an item, placing a block, dropping/throwing an item),
 * so callers mark those via {@link #markNonAttack(UUID, long)} and the punch
 * paths consult {@link #allowPunch(UUID, UUID, long)}. It also deduplicates a
 * single hit that arrives both as a swing and as an {@code EntityDamageByEntityEvent}.
 *
 * <p>No Bukkit classes are used here so the logic is unit-testable.
 */
public final class PunchGate {

    /** A punch within this many ms after a non-attack mark is not a punch. */
    static final long NON_ATTACK_WINDOW_MS = 400L;
    /** Two allowed punches on the same nanny closer than this are duplicates. */
    static final long REPEAT_WINDOW_MS = 600L;

    /** Last non-attack mark per player. */
    private final Map<UUID, Long> lastNonAttack = new HashMap<>();
    /** Last allowed punch per (player, nanny). */
    private final Map<UUID, Map<UUID, Long>> lastPunch = new HashMap<>();

    /** Remember that this player just did something that swings the arm but is not an attack. */
    public void markNonAttack(UUID player, long nowMs) {
        if (player == null) return;
        lastNonAttack.put(player, nowMs);
    }

    /**
     * Decide whether this punch should be counted.
     *
     * @return false if the player just did a non-attack action, or if this
     *         player already had an allowed punch on this same nanny within
     *         {@link #REPEAT_WINDOW_MS}; otherwise records the punch time and
     *         returns true. Null player or nanny returns false.
     */
    public boolean allowPunch(UUID player, UUID nanny, long nowMs) {
        if (player == null || nanny == null) return false;
        Long lastNon = lastNonAttack.get(player);
        if (lastNon != null && (nowMs - lastNon) < NON_ATTACK_WINDOW_MS) return false;
        Map<UUID, Long> perNanny = lastPunch.get(player);
        if (perNanny != null) {
            Long last = perNanny.get(nanny);
            if (last != null && (nowMs - last) < REPEAT_WINDOW_MS) return false;
        }
        lastPunch.computeIfAbsent(player, k -> new HashMap<>()).put(nanny, nowMs);
        return true;
    }

    /** Drop all entries for this player (called on quit). */
    public void forget(UUID player) {
        if (player == null) return;
        lastNonAttack.remove(player);
        lastPunch.remove(player);
    }
}