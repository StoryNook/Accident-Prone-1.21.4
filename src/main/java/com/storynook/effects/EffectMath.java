package com.storynook.effects;

import java.util.List;

/**
 * Pure maths for the visual effects (no Bukkit types, so it can be unit tested without a server).
 * Yaw follows the Minecraft convention: yaw 0 faces +Z, yaw 90 faces -X.
 */
public final class EffectMath {
    private EffectMath() {}

    // ---- stink lines ----
    /** Distance behind the player the lines start. */
    public static final double STINK_BEHIND = 0.35;
    /** How far each line climbs before it restarts. */
    public static final double STINK_RISE = 0.9;
    /** Seconds one climb takes. */
    public static final double STINK_PERIOD = 1.2;
    /** Sideways wobble amplitude. */
    public static final double STINK_WOBBLE = 0.08;
    /** Sideways offset of each of the three lines across the back (positive = player's right). */
    public static final double[] STINK_SIDE = {-0.18, 0.0, 0.18};
    public static final int STINK_LINES = STINK_SIDE.length;

    // ---- puddles ----
    public static final double PUDDLE_BASE_WIDTH = 0.9;
    public static final double PUDDLE_MAX_WIDTH = 1.8;
    public static final double PUDDLE_GROW_STEP = 0.3;
    public static final double PUDDLE_MERGE_RADIUS = 1.2;
    public static final int PUDDLES_PER_PLAYER = 3;
    public static final int PUDDLES_PER_SERVER = 150;

    /** Horizontal offset {dx, dz} that lies {@code dist} blocks behind a body facing {@code yawDeg}. */
    public static double[] behind(double yawDeg, double dist) {
        double r = Math.toRadians(yawDeg);
        return new double[] {Math.sin(r) * dist, -Math.cos(r) * dist};
    }

    /** Horizontal offset {dx, dz} that lies {@code dist} blocks to the right of a body facing {@code yawDeg}. */
    public static double[] right(double yawDeg, double dist) {
        double r = Math.toRadians(yawDeg);
        return new double[] {-Math.cos(r) * dist, -Math.sin(r) * dist};
    }

    /** Position in the climb of one line, 0 (just started) up to but excluding 1. Lines are staggered in time. */
    public static double stinkProgress(int line, double tSeconds) {
        double t = tSeconds + line * 0.4;
        double m = ((t % STINK_PERIOD) + STINK_PERIOD) % STINK_PERIOD;
        return m / STINK_PERIOD;
    }

    /** Height above the base point for a line at time t. */
    public static double stinkHeight(int line, double tSeconds) {
        return stinkProgress(line, tSeconds) * STINK_RISE;
    }

    /**
     * Offset {dx, dy, dz} from the player's feet for a stink-line particle.
     * dy starts at {@code baseHeight} and climbs; the sideways wobble makes the trail an S shape.
     */
    public static double[] stinkOffset(int line, double tSeconds, double yawDeg, double baseHeight) {
        double p = stinkProgress(line, tSeconds);
        double wobble = STINK_WOBBLE * Math.sin(2 * Math.PI * p * 1.5 + line * 2 * Math.PI / STINK_LINES);
        double side = STINK_SIDE[line] + wobble;
        double[] b = behind(yawDeg, STINK_BEHIND);
        double[] r = right(yawDeg, side);
        return new double[] {b[0] + r[0], baseHeight + p * STINK_RISE, b[1] + r[1]};
    }

    /** Something with a position in the world (a puddle). */
    public interface Spot {
        double x();
        double y();
        double z();
    }

    /** Index of the nearest spot within the merge radius (and about the same height), or -1. */
    public static int findMerge(List<? extends Spot> spots, double x, double y, double z) {
        int best = -1;
        double bestD = PUDDLE_MERGE_RADIUS * PUDDLE_MERGE_RADIUS;
        for (int i = 0; i < spots.size(); i++) {
            Spot s = spots.get(i);
            if (Math.abs(s.y() - y) > 1.0) continue;
            double dx = s.x() - x;
            double dz = s.z() - z;
            double d = dx * dx + dz * dz;
            if (d <= bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    /** New width of a puddle that absorbs another leak. */
    public static double mergedWidth(double width) {
        return Math.min(PUDDLE_MAX_WIDTH, width + PUDDLE_GROW_STEP);
    }

    /** How many of the oldest entries must go so that one more fits under {@code cap}. */
    public static int evictCount(int size, int cap) {
        return Math.max(0, size - cap + 1);
    }
}
