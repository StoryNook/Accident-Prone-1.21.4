package com.storynook.nanny;

/**
 * Pure helper for the Nanny's idle behaviour: whether it is night. What she
 * actually does when idle is decided by
 * {@link com.storynook.nanny.idle.IdlePlan}.
 */
public final class IdlePolicy {

    private IdlePolicy() {}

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
}
