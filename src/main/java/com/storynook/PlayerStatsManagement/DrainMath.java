package com.storynook.PlayerStatsManagement;

/**
 * How much faster the food bar and the thirst bar go down while a laxative or a diuretic works
 * (pure Java, unit tested). A multiplier of 1.0 means off.
 */
public final class DrainMath {

    private DrainMath() {}

    public static final double DEFAULT_HUNGER_MULTIPLIER = 1.5;
    public static final double DEFAULT_THIRST_MULTIPLIER = 1.5;

    /**
     * Vanilla exhaustion that stands for natural drain over one update (2 seconds): 0.1 per update is
     * 0.05 per second, one food point about every 80 seconds (4 exhaustion = 1 point) for a player who
     * is on the move. A multiplier of 1.5 therefore adds half of that on top.
     */
    public static final double BASE_EXHAUSTION_PER_UPDATE = 0.1;
    /** Below this food level no extra exhaustion is added: it can never push a player into starving or out of sprinting for good. */
    public static final int FOOD_FLOOR = 6;
    /** The activity multiplier is trusted only up to this much. */
    public static final double MAX_ACTIVITY = 3.0;

    /** True while an effect is working: started (no wait left) and time remains. */
    public static boolean working(int delayUnits, int durationUnits) {
        return delayUnits <= 0 && durationUnits > 0;
    }

    /** A configured multiplier made safe: below 1 or not a number means 1 (off). */
    public static double sane(double configured) {
        if (Double.isNaN(configured) || Double.isInfinite(configured)) return 1.0;
        return Math.min(10.0, Math.max(1.0, configured));
    }

    /**
     * Extra vanilla exhaustion to add this update while the laxative works, or 0.
     *
     * @param working    the laxative has started and still has time
     * @param multiplier Laxative.Hunger_Drain_Multiplier
     * @param activity   the player's activity multiplier (1 = idle)
     * @param foodLevel  current food level
     * @param hungerApplies false in creative, spectator, peaceful difficulty, or anywhere else vanilla hunger does not run
     */
    public static double extraExhaustion(boolean working, double multiplier, double activity, int foodLevel, boolean hungerApplies) {
        if (!working || !hungerApplies) return 0.0;
        if (foodLevel <= FOOD_FLOOR) return 0.0;
        double m = sane(multiplier);
        if (m <= 1.0) return 0.0;
        double a = Double.isNaN(activity) ? 1.0 : Math.max(1.0, Math.min(MAX_ACTIVITY, activity));
        return BASE_EXHAUSTION_PER_UPDATE * (m - 1.0) * a;
    }

    /** The hydration to take off this update, with the thirst multiplier applied while the diuretic works. */
    public static double thirst(double baseDecrease, boolean working, double multiplier) {
        if (!working) return baseDecrease;
        return baseDecrease * sane(multiplier);
    }
}
