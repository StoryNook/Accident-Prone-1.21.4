package com.storynook.nanny;

/**
 * Where she can stand to reach a container, as a pure search over a small block neighbourhood (no
 * Bukkit, so it is unit-testable). A player standing on the floor beside a stack of chests can open
 * one two or three blocks above his head, so the spot is not required to be at the chest's own
 * level: any floor spot within a few blocks of it, from which the chest is within reach of the
 * eyes, will do. The search is bounded ({@value #RADIUS} blocks sideways, {@value #DEPTH} down) and
 * the caller caches the answer per container.
 */
public final class StandSpots {

    /** What the search needs to know about the world. */
    public interface Terrain {
        /** True when a body can be in this block (air, a torch, a carpet; not stone, not a chest). */
        boolean passable(int x, int y, int z);

        /** True when the block is water or lava. */
        boolean liquid(int x, int y, int z);
    }

    /** How far to either side of the container the spot may be. */
    public static final int RADIUS = 2;
    /** How many blocks below the container's own level the spot's feet may be. */
    public static final int DEPTH = 4;
    /** Reach from the eyes to the middle of the container (vanilla allows 4.5; a little less is safe). */
    public static final double REACH = 4.0;
    /** Eye height above the feet. */
    public static final double EYE = 1.62;

    private StandSpots() {
    }

    /**
     * The feet block {@code {x, y, z}} of the best free spot to stand at to use the container at
     * {@code bx,by,bz}, or null when there is none. Best is: close sideways first (next to it before
     * diagonal or two away), then the smallest drop below the container's level.
     */
    public static int[] find(Terrain t, int bx, int by, int bz) {
        int[] best = null;
        int bestCost = Integer.MAX_VALUE;
        for (int dz = -RADIUS; dz <= RADIUS; dz++) {
            for (int dx = -RADIUS; dx <= RADIUS; dx++) {
                if (dx == 0 && dz == 0) continue;
                int side = Math.abs(dx) + Math.abs(dz);
                for (int drop = 0; drop <= DEPTH; drop++) {
                    int x = bx + dx;
                    int y = by - drop;
                    int z = bz + dz;
                    int cost = side * 8 + drop;
                    if (cost >= bestCost) continue;
                    if (!standable(t, x, y, z) || !inReach(x, y, z, bx, by, bz)) continue;
                    best = new int[] {x, y, z};
                    bestCost = cost;
                }
            }
        }
        return best;
    }

    private static boolean standable(Terrain t, int x, int y, int z) {
        if (!t.passable(x, y, z) || t.liquid(x, y, z)) return false;
        if (!t.passable(x, y + 1, z)) return false;
        return !t.passable(x, y - 1, z) && !t.liquid(x, y - 1, z);
    }

    /** True when the middle of the block is within {@link #REACH} of the eyes of someone standing at the feet block. */
    static boolean inReach(int x, int y, int z, int bx, int by, int bz) {
        double dx = (bx + 0.5) - (x + 0.5);
        double dy = (by + 0.5) - (y + EYE);
        double dz = (bz + 0.5) - (z + 0.5);
        return dx * dx + dy * dy + dz * dz <= REACH * REACH;
    }
}
