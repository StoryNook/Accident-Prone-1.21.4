package com.storynook.effects;

import java.util.UUID;

import org.bukkit.entity.BlockDisplay;

/** One puddle display in the world, with its owner and timers. */
final class PuddleInstance implements EffectMath.Spot {
    final UUID owner;
    final BlockDisplay display;
    final double x;
    final double y;
    final double z;
    double width;
    long expiresAtMs;
    long removeAtMs;
    boolean shrinking;

    PuddleInstance(UUID owner, BlockDisplay display, double x, double y, double z, double width, long expiresAtMs) {
        this.owner = owner;
        this.display = display;
        this.x = x;
        this.y = y;
        this.z = z;
        this.width = width;
        this.expiresAtMs = expiresAtMs;
    }

    @Override public double x() { return x; }
    @Override public double y() { return y; }
    @Override public double z() { return z; }
}
