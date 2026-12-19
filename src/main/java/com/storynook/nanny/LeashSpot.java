package com.storynook.nanny;

import java.util.function.IntFunction;

/**
 * Picks the spot a snapped-back little is placed at. Candidates come in order of preference (where she
 * just walked, known safe, first; then spots beside her); the first GOOD one wins, else the first
 * EDGE one (standing next to a big drop), else none. Candidates are evaluated lazily, so a good first
 * choice costs one check. Pure.
 */
public final class LeashSpot {
    private LeashSpot() {}

    public enum Quality {
        /** Not usable: no floor, no headroom, in a door, in lava or fire. */
        BAD,
        /** Usable, but a drop of more than 3 blocks is right next to it. */
        EDGE,
        /** Solid ground, two blocks of headroom, not in a doorway, no big drop beside it. */
        GOOD
    }

    /** @return index of the chosen candidate, or -1 when none is usable */
    public static int choose(int candidates, IntFunction<Quality> quality) {
        int edge = -1;
        for (int i = 0; i < candidates; i++) {
            Quality q = quality.apply(i);
            if (q == Quality.GOOD) return i;
            if (q == Quality.EDGE && edge < 0) edge = i;
        }
        return edge;
    }
}
