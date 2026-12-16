package com.storynook.hypermess;

/**
 * Pure shape maths for the hyper mess bulge prototype (no Bukkit types, unit tested).
 * The bulge is a flattened ball built from stacked slices. It grows with the level (0..10).
 * Below LIFT_LEVEL it hangs behind the hips and the player walks freely; from LIFT_LEVEL on
 * it rests on the ground and the player sits on top of it, lifted off the floor.
 */
public final class BulgeMath {
    private BulgeMath() {}

    public static final int MAX_LEVEL = 10;
    /** From this level the bulge is so big that it lifts the player off the ground. */
    public static final int LIFT_LEVEL = 7;
    /** Slices from bottom to top. Each slice is two boxes (one turned 45 degrees), so it looks round from above. */
    public static final int SLICES = 6;
    /** Hip height above the feet of a standing player. */
    public static final double HIP_Y = 0.70;
    /** How far the seated player sinks into the top of the bulge. */
    public static final double SEAT_SINK = 0.30;
    /** Box side as a share of the slice diameter (two crossed boxes of this size make an octagon). */
    public static final double BOX_SHARE = 0.92;

    public static int clamp(int level) {
        return Math.max(0, Math.min(MAX_LEVEL, level));
    }

    private static double f(int level) {
        return clamp(level) / (double) MAX_LEVEL;
    }

    /** Horizontal radius of the bulge. */
    public static double radius(int level) {
        return 0.30 + 0.80 * f(level);
    }

    /** Half of the bulge's height. */
    public static double halfHeight(int level) {
        return 0.22 + 0.48 * f(level);
    }

    public static boolean lifted(int level) {
        return clamp(level) >= LIFT_LEVEL;
    }

    /** Height of the bulge's centre above the ground (lifted) or above the player's feet (walking). */
    public static double centreY(int level) {
        double h = halfHeight(level);
        if (lifted(level)) return h;
        return Math.max(h + 0.02, HIP_Y - 0.35 * h);
    }

    /** How far behind the body centre the bulge's centre sits. */
    public static double back(int level) {
        return lifted(level) ? 0.10 : 0.12 + 0.20 * f(level);
    }

    /** Height of the seat above the ground once lifted. */
    public static double seatY(int level) {
        return 2 * halfHeight(level) - SEAT_SINK;
    }

    /** Vertical position of slice i within the ball, from -1 (bottom) to 1 (top). */
    public static double sliceT(int i) {
        return -1.0 + (2 * i + 1) / (double) SLICES;
    }

    /** Side length of the boxes of slice i. */
    public static double sliceWidth(int level, int i) {
        double t = sliceT(i);
        return 2 * radius(level) * Math.sqrt(1 - t * t) * BOX_SHARE;
    }

    public static double sliceThickness(int level) {
        return 2 * halfHeight(level) / SLICES;
    }

    /** Height of the centre of slice i above the ground or feet (see centreY). */
    public static double sliceCentreY(int level, int i) {
        return centreY(level) + sliceT(i) * halfHeight(level);
    }
}
