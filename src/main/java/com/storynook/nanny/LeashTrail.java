package com.storynook.nanny;

/**
 * The Nanny's recent footsteps while someone is leashed to her: a short trail of breadcrumbs so the
 * leash can lead the little through the way SHE walked (a doorway, round a corner, down stairs)
 * instead of straight into the wall beside it. Pure (no Bukkit), unit tested; the engine feeds it her
 * position and keeps one trail per Nanny who has someone leashed.
 *
 * <p>Points have a running number ("seq") that never goes back, so a little's remembered progress along
 * the trail stays valid while old points fall off the end, and a stale number simply clamps to the
 * oldest point. A new point is added when she has moved at least {@link #STEP} blocks from the last
 * one; the newest {@link #MAX_POINTS} are kept. A jump of more than {@link #JUMP} blocks (a teleport)
 * starts the trail over.
 */
public final class LeashTrail {
    public static final int MAX_POINTS = 24;
    /** She must move this far (blocks) from the last point before a new one is added. */
    public static final double STEP = 1.0;
    /** A move this far in one go is a teleport, not a step: the trail starts over. */
    public static final double JUMP = 8.0;

    private final double[] xs = new double[MAX_POINTS];
    private final double[] ys = new double[MAX_POINTS];
    private final double[] zs = new double[MAX_POINTS];
    /** Number of the oldest kept point. */
    private int first;
    private int count;

    public boolean isEmpty() { return count == 0; }
    public int size() { return count; }
    /** Number of the oldest point (meaningful when not empty; a stale number is clamped to this). */
    public int oldest() { return first; }
    /** Number of the newest point, or {@code oldest() - 1} when empty. */
    public int newest() { return first + count - 1; }

    public double x(int seq) { return xs[slot(seq)]; }
    public double y(int seq) { return ys[slot(seq)]; }
    public double z(int seq) { return zs[slot(seq)]; }

    private int slot(int seq) { return Math.floorMod(seq, MAX_POINTS); }

    /** Forget every point. Numbers keep counting, so a remembered number just clamps. */
    public void clear() {
        first += count;
        count = 0;
    }

    /** Clamp a remembered number into the kept range (empty trail: returns {@code oldest()}). */
    public int clamp(int seq) {
        if (count == 0) return first;
        return Math.max(first, Math.min(newest(), seq));
    }

    /**
     * Offer her current position. Adds a point when she moved at least {@link #STEP} from the newest,
     * or starts the trail over after a teleport-sized jump.
     * @return true if a point was added
     */
    public boolean offer(double x, double y, double z) {
        if (count == 0) { put(x, y, z); return true; }
        int n = newest();
        double d = dist(x(n), y(n), z(n), x, y, z);
        if (d >= JUMP) { clear(); put(x, y, z); return true; }
        if (d < STEP) return false;
        if (count == MAX_POINTS) { first++; count--; }
        put(x, y, z);
        return true;
    }

    private void put(double x, double y, double z) {
        int s = first + count;
        xs[slot(s)] = x; ys[slot(s)] = y; zs[slot(s)] = z;
        count++;
    }

    /**
     * Walking distance from point {@code seq} along the trail to her current position (the points in
     * between, then the last leg to where she stands now). Empty trail: the straight distance to her.
     */
    public double pathLengthFrom(int seq, double herX, double herY, double herZ, double fromX, double fromY, double fromZ) {
        if (count == 0) return dist(fromX, fromY, fromZ, herX, herY, herZ);
        int s = clamp(seq);
        double len = 0;
        for (int i = s; i < newest(); i++) len += dist(x(i), y(i), z(i), x(i + 1), y(i + 1), z(i + 1));
        return len + dist(x(newest()), y(newest()), z(newest()), herX, herY, herZ);
    }

    /**
     * The point her path passes about {@code blocks} behind her (counted back along the trail from her
     * current position): the newest point that is at least that far back, else the oldest. -1 if empty.
     */
    public int seqBehind(double blocks, double herX, double herY, double herZ) {
        if (count == 0) return -1;
        double walked = dist(x(newest()), y(newest()), z(newest()), herX, herY, herZ);
        for (int i = newest(); i >= first; i--) {
            if (walked >= blocks) return i;
            if (i > first) walked += dist(x(i), y(i), z(i), x(i - 1), y(i - 1), z(i - 1));
        }
        return first;
    }

    static double dist(double ax, double ay, double az, double bx, double by, double bz) {
        double dx = ax - bx, dy = ay - by, dz = az - bz;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
