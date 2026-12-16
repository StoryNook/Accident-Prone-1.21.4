package com.storynook.effects;

import org.bukkit.entity.BlockDisplay;

/** Per-player effect state. Exists only while the player has an effect active (or forced by /debug fx). */
final class PlayerFx {
    // Forced on by /debug fx; ignores config, stats and the player setting.
    boolean forcedDrops;
    boolean forcedStink;
    long forcedUntilMs;

    // Leak drop
    BlockDisplay drop;
    boolean dropIsPassenger;
    double dropYaw = Double.NaN;
    long nextFallTick;
    long hiddenUntilTick;

    // Stink lines
    long startMs = System.currentTimeMillis();

    boolean forcedActive(long nowMs) {
        return nowMs < forcedUntilMs;
    }
}
