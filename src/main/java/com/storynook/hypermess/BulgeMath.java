package com.storynook.hypermess;

/**
 * Pure size and position maths for the hyper mess bulge (no Bukkit types, unit tested).
 * The bulge is one resource-pack model (storynook:bulge, see tools/bulge_model.py): at scale 1 it is
 * 1 block wide, 0.75 high and 1 deep, centred on its entity, front towards +Z.
 * Levels 0..6: it hangs from the waist, behind and under the hips, and the player walks freely with
 * the legs showing below it. Levels 7..10: it rests on the ground and the player sits on top.
 */
public final class BulgeMath {
    private BulgeMath() {}

    public static final int MAX_LEVEL = 10;
    /** From this level the bulge is so big that it lifts the player off the ground. */
    public static final int LIFT_LEVEL = 7;
    /** Height of the waistband above the feet while walking. */
    public static final double WAIST_Y = 0.82;
    /** How far in front of the body centre the front of the diaper sits while walking. */
    public static final double FRONT = 0.17;
    /** How far the seated player sinks into the top once lifted. */
    public static final double SEAT_SINK = 0.22;

    public static int clamp(int level) {
        return Math.max(0, Math.min(MAX_LEVEL, level));
    }

    public static boolean lifted(int level) {
        return clamp(level) >= LIFT_LEVEL;
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    /** 0..1 within the walking levels, or within the lifted levels. */
    private static double t(int level) {
        int l = clamp(level);
        return lifted(l) ? (l - LIFT_LEVEL) / (double) (MAX_LEVEL - LIFT_LEVEL) : l / (double) (LIFT_LEVEL - 1);
    }

    /** Width in blocks (left to right). */
    public static double width(int level) {
        return lifted(level) ? lerp(1.35, 2.0, t(level)) : lerp(0.62, 1.10, t(level));
    }

    /** Height in blocks. */
    public static double height(int level) {
        return lifted(level) ? lerp(0.85, 1.25, t(level)) : lerp(0.36, 0.64, t(level));
    }

    /** Depth in blocks (front to back): it grows backwards most of all. */
    public static double depth(int level) {
        return lifted(level) ? lerp(1.45, 2.1, t(level)) : lerp(0.50, 1.15, t(level));
    }

    /**
     * Name of the resource-pack model for a level ("bulge_0" to "bulge_10"). Every level has its own
     * model, drawn at its real size by tools/bulge_model.py (which repeats the sizes above), so the
     * diaper itself stays the size of the player and only the sag grows. Shown at scale 1.
     */
    public static String modelName(int level) {
        return "bulge_" + clamp(level);
    }

    /** Height of the model's centre above the feet (walking) or the ground (lifted). */
    public static double centreY(int level) {
        return lifted(level) ? height(level) / 2 : WAIST_Y - height(level) / 2;
    }

    /** How far behind the body centre the model's centre sits. */
    public static double back(int level) {
        return lifted(level) ? depth(level) * 0.12 : depth(level) / 2 - FRONT;
    }

    /** Height of the seat above the ground once lifted. */
    public static double seatY(int level) {
        return height(level) - SEAT_SINK;
    }

    /** Mess below this never shows: the diaper is simply not full yet. */
    public static final double MESS_START = 100.0;
    /** Past the threshold the lifted levels come at these multiples of it. */
    static final double[] LIFTED_AT = {1.0, 1.25, 1.5, 2.0};

    /**
     * The mess level for a diaper: -1 below {@link #MESS_START} (nothing to show), 0 at 100, rising
     * evenly to 6 just under {@code threshold}, 7 (lifted) at the threshold, then 8, 9 and 10 at
     * 1.25, 1.5 and 2 times the threshold.
     */
    public static int messLevel(double fullness, int threshold) {
        if (threshold <= 0 || fullness < MESS_START) return -1;
        if (fullness >= threshold) {
            int level = LIFT_LEVEL;
            for (int i = 1; i < LIFTED_AT.length; i++) if (fullness >= threshold * LIFTED_AT[i]) level = LIFT_LEVEL + i;
            return Math.min(MAX_LEVEL, level);
        }
        double span = threshold - MESS_START;
        return Math.max(0, Math.min(LIFT_LEVEL - 1, (int) ((fullness - MESS_START) / span * LIFT_LEVEL)));
    }

    /** The diaper's wet state, as the HUD shows it: 0 dry, 1 damp, 2 wet, 3 soaked and leaking. */
    public static int wetStage(double wetness) {
        if (wetness >= 100) return 3;
        if (wetness > 50) return 2;
        return wetness > 1 ? 1 : 0;
    }

    /** Resource-pack model for a wet stage 1-3 ("bulge_wet_1" to "bulge_wet_3"). */
    public static String wetModelName(int stage) {
        return "bulge_wet_" + Math.max(1, Math.min(3, stage));
    }

    /** The size a wet sag is drawn at: the same as mess levels 0, 1 and 2. Wetness never lifts. */
    public static int wetGeometry(int stage) {
        return Math.max(1, Math.min(3, stage)) - 1;
    }

    /** How far the hips drop, and move back, while the player sneaks (blocks). */
    public static final double SNEAK_DOWN = 0.15;
    public static final double SNEAK_BACK = 0.22;

    /** Furthest the head may turn away from the body, in degrees (the game's own limit). */
    static final float HEAD_TURN_MAX = 50f;

    /**
     * Which way the body faces one tick later, worked out the way the game client does it: while
     * moving the body swings towards the direction of travel (or its opposite when walking
     * backwards), and it never sits more than {@link #HEAD_TURN_MAX} degrees away from the head.
     */
    public static float nextBodyYaw(float body, float head, double dx, double dz) {
        float target = body;
        if (dx * dx + dz * dz > 0.0025) {
            float travel = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
            float off = Math.abs(wrap(head) - travel);
            target = (off > 95f && off < 265f) ? travel - 180f : travel;
        }
        body += wrap(target - body) * 0.3f;
        float turn = wrap(head - body);
        if (Math.abs(turn) > HEAD_TURN_MAX) body += turn - Math.signum(turn) * HEAD_TURN_MAX;
        return wrap(body);
    }

    static float wrap(float degrees) {
        float d = degrees % 360f;
        if (d >= 180f) d -= 360f;
        if (d < -180f) d += 360f;
        return d;
    }

    /**
     * How much of a mess ends up as diaper fullness (1.0 = all of it). A diaper normally takes half
     * and a thick diaper a quarter. With the sagging diaper on they take the whole mess and half
     * of it, so the sag grows at a pace a player can reach: about three Minecraft days to the lift.
     */
    public static double messShare(int underwearType, boolean sagging) {
        if (underwearType >= 3) return sagging ? 0.5 : 0.25;
        if (underwearType == 2) return sagging ? 1.0 : 0.5;
        return 1.0;
    }

    /**
     * Slowness for a player whose diaper may sag (0 = none, 1 = Slowness I ...). It follows the sag
     * so it builds towards being stuck: nothing under half full, I up to level 1, II at levels 2-3,
     * III at 4-5, IV at 6 and above.
     */
    public static int sagSlowness(double fullness, int threshold) {
        if (fullness < 50) return 0;
        int level = messLevel(fullness, threshold);
        if (level <= 1) return 1;
        if (level <= 3) return 2;
        if (level <= 5) return 3;
        return 4;
    }
}
