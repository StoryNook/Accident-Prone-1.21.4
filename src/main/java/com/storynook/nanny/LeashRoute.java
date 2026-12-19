package com.storynook.nanny;

import java.util.function.BooleanSupplier;
import java.util.function.IntPredicate;

/**
 * Where the leash pulls the little: straight at her when she is in plain view, otherwise toward the
 * farthest point of HER trail (see {@link LeashTrail}) the little has a clear line to, so a doorway
 * is passed like following her footsteps. Pure: the engine supplies the line-of-sight answers.
 *
 * <p>Cost control: at most {@link #BUDGET} trail points are tested per step (newest first, then
 * three evenly spaced points toward the little's remembered progress), and the remembered progress
 * ({@code cached}) only moves forward. If nothing tested is visible the little is led to the
 * remembered point, which was visible when it was chosen; that fallback is reported so the engine can
 * treat the little as stuck if it never gets anywhere.
 */
public final class LeashRoute {
    private LeashRoute() {}

    /** Most trail points tested for line of sight in one step. */
    public static final int BUDGET = 3;
    /** The little counts as having reached a point inside this horizontal distance. */
    public static final double REACHED = 1.0;

    public enum Kind {
        /** She is in view (or the trail is empty): pull straight at her. */
        HER,
        /** Pull toward {@link Choice#seq()}, a trail point the little can see. */
        POINT,
        /** Nothing tested was visible: pull toward the remembered point; the little may be stuck. */
        FALLBACK
    }

    /** @param seq trail point number (POINT/FALLBACK), the new remembered progress. -1 for HER with no trail. */
    public record Choice(Kind kind, int seq) {}

    /**
     * @param cached the little's remembered progress (a point number; stale values are clamped)
     * @param lx,ly,lz the little's feet
     * @param herVisible asked at most once, and only if needed
     * @param pointVisible whether the little has a clear line to a trail point (asked at most {@link #BUDGET} times)
     */
    public static Choice choose(LeashTrail trail, int cached, double lx, double ly, double lz,
                                BooleanSupplier herVisible, IntPredicate pointVisible) {
        if (herVisible.getAsBoolean()) {
            return new Choice(Kind.HER, trail.isEmpty() ? -1 : trail.clamp(cached));
        }
        if (trail.isEmpty()) return new Choice(Kind.HER, -1);

        int c = trail.clamp(cached);
        int newest = trail.newest();
        // Already standing on the remembered point: move on to the next one.
        while (c < newest && reached(trail, c, lx, ly, lz)) c++;

        int tested = 0;
        int last = Integer.MIN_VALUE;
        for (int k = 0; k <= 3 && tested < BUDGET; k++) {
            int cand = k == 0 ? newest : c + (newest - c) * (4 - k) / 4;
            if (cand <= c || cand == last) continue;
            last = cand;
            tested++;
            if (pointVisible.test(cand)) return new Choice(Kind.POINT, cand);
        }
        return new Choice(Kind.FALLBACK, c);
    }

    private static boolean reached(LeashTrail t, int seq, double lx, double ly, double lz) {
        double dx = t.x(seq) - lx, dz = t.z(seq) - lz;
        return Math.sqrt(dx * dx + dz * dz) < REACHED && Math.abs(t.y(seq) - ly) < 2.0;
    }
}
