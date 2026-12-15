package com.storynook.nanny;

/**
 * Pure decision: what does the Nanny do with herself at home when nothing else
 * needs her? No Bukkit imports so it is unit-testable directly.
 *
 * <p>The inputs are gathered by {@link com.storynook.nanny.tasks.IdleTask}
 * (is it night, are the littles in bed, does she know a bed, is there a
 * container she has not looked into for a while, how far away is the little)
 * plus a {@code roll} that only ever increases, so two Nannies do not make the
 * same choices in step.
 */
public final class IdlePolicy {

    private IdlePolicy() {}

    /** What she decides to do. */
    public enum Choice {
        /** Lie down in a bed. */
        SLEEP,
        /** Walk over to a container she has not looked into for a while. */
        CHECK_STORAGE,
        /** Go and stand with the little. */
        KEEP_COMPANY,
        /** Potter about the house. */
        POTTER,
        /** Stand still where she is. */
        STAY
    }

    /**
     * Whether the given world time counts as night: a Minecraft day is 24000
     * ticks and night runs from 13000 to 22999.
     *
     * @param worldTime {@code World#getFullTime()}
     */
    public static boolean isNight(long worldTime) {
        long tick = Math.floorMod(worldTime, 24000L);
        return tick >= 13000L && tick <= 22999L;
    }

    /**
     * The one decision.
     *
     * @param night            whether it is night in her world
     * @param littlesSettled   whether every little (and the owner) nearby is in bed
     * @param hasBed           whether she knows a bed at home
     * @param hasStaleStorage  whether a container has gone unlooked-into for a while
     * @param distanceToLittle distance to the little, or a negative number when
     *                         there is no little around
     * @param roll             a counter that only ever increases
     */
    public static Choice choose(boolean night, boolean littlesSettled, boolean hasBed,
                                boolean hasStaleStorage, double distanceToLittle, int roll) {
        if (night && littlesSettled && hasBed) return Choice.SLEEP;
        if (hasStaleStorage && roll % 3 != 0) return Choice.CHECK_STORAGE;
        if (distanceToLittle > 10.0) return Choice.KEEP_COMPANY;
        if (roll % 2 == 0) return Choice.POTTER;
        return Choice.STAY;
    }

    /**
     * How long she stays put after arriving before choosing again.
     *
     * @param choice what she just did
     * @param roll   the same counter used for {@link #choose}
     */
    public static long pauseMs(Choice choice, int roll) {
        if (choice == Choice.SLEEP) return 0L;
        if (choice == Choice.STAY) return 20_000L;
        return 15_000L + (Math.floorMod(roll, 20) * 1000L);
    }
}