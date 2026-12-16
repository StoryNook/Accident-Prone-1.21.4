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
    /** A new leak this close (horizontally) to the player's own puddle grows it; further away makes a new one. */
    public static final double PUDDLE_GROW_RADIUS = 0.45;
    /** Puddles count as being on the same floor level when their heights differ by no more than this. */
    public static final double PUDDLE_SAME_LEVEL = 0.5;
    /** Overlapping flat displays flicker, so each puddle gets its own tiny height step above the floor. */
    public static final int PUDDLE_HEIGHT_STEPS = 8;
    public static final double PUDDLE_HEIGHT_STEP = 0.002;
    public static final int PUDDLES_PER_PLAYER = 5;
    public static final int PUDDLES_PER_SERVER = 150;

    // ---- stink lines, "lines" style (one wavy character per line, see PlayerEffects.STINK_GLYPH) ----
    /** Life of one line in ticks (about 1.6 s). */
    public static final int LINE_LIFE_TICKS = 32;
    /** A new line is due this many ticks after the previous one. */
    public static final int LINE_SPAWN_INTERVAL = 8;
    /** Age (ticks) at which the fade starts, about 60% of the life. */
    public static final int LINE_FADE_START = 20;
    /** Ticks each fade step lasts. */
    public static final int LINE_FADE_STEP_TICKS = 4;
    /** Text opacity per stage. Never goes to 0: values below 26 can read as fully opaque. */
    public static final int[] LINE_OPACITY = {255, 170, 90, 30};
    public static final int LINE_MAX_PER_PLAYER = 6;
    /** Sideways drift of the end position (alternates left/right per line). */
    public static final double LINE_SWAY = 0.08;

    /** Which of the three sideways offsets the n-th line uses (cycles 0, 1, 2). */
    public static int lineSideIndex(long n) {
        return (int) Math.floorMod(n, (long) STINK_LINES);
    }

    /** Sideways offset (positive = player's right) of the n-th line. */
    public static double lineSide(long n) {
        return STINK_SIDE[lineSideIndex(n)];
    }

    /** Sideways drift of the n-th line's end position: +/-LINE_SWAY alternating. */
    public static double lineSway(long n) {
        return Math.floorMod(n, 2L) == 0 ? LINE_SWAY : -LINE_SWAY;
    }

    /** Tick at which the line after one spawned at {@code lastSpawnTick} is due. */
    public static long nextLineDue(long lastSpawnTick) {
        return lastSpawnTick + LINE_SPAWN_INTERVAL;
    }

    /** Text opacity (0-255) of a line of the given age in ticks, or -1 when it should be removed. */
    public static int lineOpacity(long ageTicks) {
        if (ageTicks >= LINE_LIFE_TICKS) return -1;
        if (ageTicks < LINE_FADE_START) return LINE_OPACITY[0];
        int step = (int) ((ageTicks - LINE_FADE_START) / LINE_FADE_STEP_TICKS) + 1;
        return LINE_OPACITY[Math.min(step, LINE_OPACITY.length - 1)];
    }

    // ---- leak drop ----
    /** Horizontal movement (blocks) over the last 6 ticks below which a player counts as standing still. */
    public static final double STILL_DISTANCE = 0.03;

    /** True when the player moved less than STILL_DISTANCE and is on the ground. */
    public static boolean isStill(double movedBlocks, boolean onGround) {
        return onGround && movedBlocks < STILL_DISTANCE;
    }

    /** Height above the floor for the n-th puddle created: cycles 0.002 .. 0.016. */
    public static double puddleHeightOffset(long n) {
        return (Math.floorMod(n, (long) PUDDLE_HEIGHT_STEPS) + 1) * PUDDLE_HEIGHT_STEP;
    }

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

    // ---- puddles: rain and sponges ----
    /** Width a puddle loses each weather check (every 2 s) while rain falls on it. */
    public static final double RAIN_SHRINK_STEP = 0.06;
    /** Below this width the rain has washed the puddle away. */
    public static final double RAIN_MIN_WIDTH = 0.3;
    /** A placed sponge soaks up puddles this far away horizontally and vertically. */
    public static final double SPONGE_RADIUS = 2.5;
    public static final double SPONGE_HEIGHT = 2.0;

    /**
     * True when rain falls on a puddle: a storm, nothing above the floor block ({@code highestBlockY} is the
     * y of the top-most block in that column, {@code floorTopY} the top of the puddle's floor), and a
     * biome where it rains (not snow below 0.15, not dry above 0.95).
     */
    public static boolean rainReaches(boolean storm, int highestBlockY, double floorTopY, double temperature) {
        return storm && highestBlockY < floorTopY && temperature >= 0.15 && temperature <= 0.95;
    }

    /** Width after one weather check in the rain, or -1 when the puddle is gone. */
    public static double rainedWidth(double width) {
        double next = width - RAIN_SHRINK_STEP;
        return next < RAIN_MIN_WIDTH ? -1 : next;
    }

    /** True when a sponge block centred at (sx, sz) with its base at sy soaks up a puddle at (px, py, pz). */
    public static boolean spongeReaches(double sx, double sy, double sz, double px, double py, double pz) {
        double dx = sx - px;
        double dz = sz - pz;
        return Math.abs(py - sy) <= SPONGE_HEIGHT && dx * dx + dz * dz <= SPONGE_RADIUS * SPONGE_RADIUS;
    }

    /** Something with a position in the world (a puddle). */
    public interface Spot {
        double x();
        double y();
        double z();
    }

    /** Index of the nearest spot within the grow radius (and on the same floor level), or -1. */
    public static int findMerge(List<? extends Spot> spots, double x, double y, double z) {
        int best = -1;
        double bestD = PUDDLE_GROW_RADIUS * PUDDLE_GROW_RADIUS;
        for (int i = 0; i < spots.size(); i++) {
            Spot s = spots.get(i);
            if (Math.abs(s.y() - y) > PUDDLE_SAME_LEVEL) continue;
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
