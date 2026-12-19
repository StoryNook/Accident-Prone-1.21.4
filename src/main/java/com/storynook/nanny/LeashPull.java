package com.storynook.nanny;

/**
 * The decision for the Nanny's leash: what to do about a leashed little at this distance from her.
 * Pure rules (no Bukkit) so they are unit-tested; {@code NannyCareEngine} does the pulling.
 *
 * <p>Like a vanilla lead: free movement inside the length, a smooth tug toward her just past it
 * (stronger the farther past), and a snap back to her side when the tug cannot work or the little is
 * far beyond it, in another world, or stuck.
 */
public final class LeashPull {
    private LeashPull() {}

    public enum Action { NONE, TUG, SNAP_BACK }

    /** @param strength blocks per tick of horizontal velocity toward her (TUG only, else 0). */
    public record Decision(Action action, double strength) {
        static final Decision NONE = new Decision(Action.NONE, 0);
        static final Decision SNAP = new Decision(Action.SNAP_BACK, 0);
    }

    /** Tug speed just past the length (a walking player moves about 0.22 blocks per tick). */
    public static final double TUG_BASE = 0.12;
    /** Extra tug speed per block past the length. */
    public static final double TUG_PER_BLOCK = 0.08;
    /** The tug never exceeds this (blocks per tick); a sprint-jump is about 0.35. */
    public static final double TUG_CAP = 0.5;
    /** Beyond this many lengths she snaps the little back instead of tugging. */
    public static final double SNAP_FACTOR = 2.0;
    /** The particle line is drawn only within this many lengths. */
    public static final double LINE_FACTOR = 2.0;
    /** The most points one drawn line uses. */
    public static final int LINE_MAX_POINTS = 24;
    /** Ticks of tugging that made no progress before the little counts as stuck. */
    public static final int STUCK_TICKS = 80;
    /** The little must have moved at least this far (blocks) within STUCK_TICKS of tugging. */
    public static final double STUCK_MIN_MOVE = 1.5;

    /**
     * @param held      the little is seated, contained, carried or in a placement (crib, table, chair, trap):
     *                  the leash must not fight that
     * @param sameWorld little and Nanny are in the same world
     * @param distance  straight-line distance in blocks (ignored when not in the same world)
     * @param length    the leash length in blocks
     */
    public static Decision decide(boolean held, boolean sameWorld, double distance, double length) {
        if (held) return Decision.NONE;
        if (length < 1) length = 1;
        if (!sameWorld) return Decision.SNAP;
        if (distance <= length) return Decision.NONE;
        if (distance > length * SNAP_FACTOR) return Decision.SNAP;
        return new Decision(Action.TUG, tugStrength(distance - length));
    }

    /** Beyond this many lengths of walking path (round a corner, through a doorway) she snaps the little back. */
    public static final double PATH_SNAP_FACTOR = 3.0;

    /**
     * Like {@link #decide(boolean, boolean, double, double)} but with the distance measured along her
     * trail when she is out of sight. The rule: {@code straight} is the straight-line distance and
     * {@code effective} is what counts as "how far": the straight line when she is in view, the walking
     * path (little to a trail point, then along her footsteps to her) when she is not. The tug starts
     * when {@code effective} passes the length (so a wall between them never counts as close, and a
     * bend in the path only counts for the extra walking it really is). The snap uses the straight
     * line beyond twice the length, or the path beyond three lengths.
     */
    public static Decision decide(boolean held, boolean sameWorld, double straight, double effective, double length) {
        if (held) return Decision.NONE;
        if (length < 1) length = 1;
        if (!sameWorld) return Decision.SNAP;
        if (effective < straight) effective = straight;
        if (effective <= length) return Decision.NONE;
        if (straight > length * SNAP_FACTOR || effective > length * PATH_SNAP_FACTOR) return Decision.SNAP;
        return new Decision(Action.TUG, tugStrength(effective - length));
    }

    /** Tug speed for this many blocks past the length, capped. */
    public static double tugStrength(double excess) {
        if (excess <= 0) return 0;
        return Math.min(TUG_CAP, TUG_BASE + TUG_PER_BLOCK * excess);
    }

    /** Whether the visible line is drawn at all: both in one world, close enough, nobody held. */
    public static boolean drawLine(boolean held, boolean sameWorld, double distance, double length) {
        return !held && sameWorld && distance > 1.0 && distance <= Math.max(1, length) * LINE_FACTOR;
    }

    /** Points on the line: about one per block, at least 2, capped. */
    public static int linePoints(double distance) {
        return Math.max(2, Math.min(LINE_MAX_POINTS, (int) Math.ceil(distance)));
    }

    /**
     * Notices a tug that does not get anywhere (a wall, a fence, a hole). Feed it each leash step;
     * it reports "stuck" once the little has been tugged for {@link #STUCK_TICKS} and moved less than
     * {@link #STUCK_MIN_MOVE} blocks meanwhile. Walking along behind her keeps moving, so it never trips.
     */
    public static final class Stuck {
        private int ticks;
        private int dropTicks;
        private double ax, ay, az;

        /** Call when the decision was not a TUG (or after a snap). */
        public void reset() { ticks = 0; dropTicks = 0; }

        /**
         * The tug was held back at an edge with a big drop. Returns true once that has gone on for
         * {@link LeashGround#DROP_HOLD_TICKS}: the little should be placed beside her now.
         */
        public boolean heldAtEdge(int dtTicks) {
            dropTicks += Math.max(1, dtTicks);
            if (dropTicks < LeashGround.DROP_HOLD_TICKS) return false;
            dropTicks = 0;
            return true;
        }

        /** The tug is going ahead again (no edge in the way). */
        public void edgeClear() { dropTicks = 0; }

        /**
         * @param dtTicks ticks since the last call
         * @return true when the little should be snapped to her instead
         */
        public boolean tugged(double x, double y, double z, int dtTicks) {
            if (ticks == 0) { ax = x; ay = y; az = z; }
            ticks += Math.max(1, dtTicks);
            if (ticks < STUCK_TICKS) return false;
            double dx = x - ax, dy = y - ay, dz = z - az;
            boolean stuck = dx * dx + dy * dy + dz * dz < STUCK_MIN_MOVE * STUCK_MIN_MOVE;
            ticks = 0;
            return stuck;
        }
    }
}
