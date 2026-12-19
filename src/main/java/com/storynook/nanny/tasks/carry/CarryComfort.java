package com.storynook.nanny.tasks.carry;

/**
 * The carry's "head in a block" rule, as plain decisions.
 *
 * <p>Why it exists: a Nanny is a player-shaped NPC, and whoever rides on her sits at her head
 * height (about 2.7 blocks above her feet for a little of size 0.75). Under a normal 3 block
 * ceiling that is fine, but in a doorway or on stairs the little's head is inside blocks. When the
 * little's head cell stays solid for {@link #HEAD_BLOCKED_LIMIT_MS} she stops pushing on: first she
 * tries her route again, and if that gets stuck as well she sets the little down.
 *
 * <p>The caller does one block check per carry tick and passes the answer in; nothing here
 * touches the world.
 */
public final class CarryComfort {

    private CarryComfort() {}

    /** How long the little's head may stay inside a solid block before she acts (about 1.5 seconds). */
    public static final long HEAD_BLOCKED_LIMIT_MS = 1_500L;
    /** How many times she retries her route in one carry before setting the little down. */
    public static final int MAX_REPATHS = 1;

    public enum Action { NONE, REPATH, SET_DOWN }

    /**
     * The new "blocked since" time: 0 when the head cell is free, the old start while it stays
     * blocked, now when it has just become blocked.
     */
    public static long blockedSince(long previousSince, boolean headBlockedNow, long nowMs) {
        if (!headBlockedNow) return 0L;
        return previousSince > 0L ? previousSince : nowMs;
    }

    /** What to do now, given when the head cell became blocked and how often she has retried. */
    public static Action decide(long blockedSinceMs, long nowMs, int repathsSoFar) {
        if (blockedSinceMs <= 0L || nowMs - blockedSinceMs < HEAD_BLOCKED_LIMIT_MS) return Action.NONE;
        return repathsSoFar < MAX_REPATHS ? Action.REPATH : Action.SET_DOWN;
    }
}
