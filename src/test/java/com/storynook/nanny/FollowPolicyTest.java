package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Plain-Java coverage for {@link FollowPolicy}: the follow-mode decision is
 * pure, so every branch is exercised without a Bukkit server.
 */
public class FollowPolicyTest {

    private static final double RADIUS = 20.0;

    @Test
    public void followModeOff_neverTails() {
        assertFalse(FollowPolicy.shouldTail(false, true, true, 100.0, RADIUS, true),
                "follow mode off must never tail, however far the owner is");
        assertFalse(FollowPolicy.shouldTail(false, false, false, 100.0, RADIUS, false));
    }

    @Test
    public void noHome_alwaysTails() {
        assertTrue(FollowPolicy.shouldTail(true, false, false, 0.0, RADIUS, false),
                "with no home configured she always tails");
        assertTrue(FollowPolicy.shouldTail(true, false, true, 0.0, RADIUS, true));
    }

    @Test
    public void ownerInAnotherWorld_alwaysTails() {
        assertTrue(FollowPolicy.shouldTail(true, true, false, 0.0, RADIUS, false),
                "an owner in another world is always tailed");
        assertTrue(FollowPolicy.shouldTail(true, true, false, 0.0, RADIUS, true));
    }

    @Test
    public void notTailing_needsTheLeaveMargin() {
        // At the radius: still inside the home area — no tailing.
        assertFalse(FollowPolicy.shouldTail(true, true, true, RADIUS, RADIUS, false));
        // Inside the margin band (radius + 3): not far enough yet.
        assertFalse(FollowPolicy.shouldTail(true, true, true, RADIUS + 2.9, RADIUS, false));
        assertFalse(FollowPolicy.shouldTail(true, true, true, 23.0, RADIUS, false));
        // Past the margin: she comes along.
        assertTrue(FollowPolicy.shouldTail(true, true, true, 23.1, RADIUS, false));
    }

    @Test
    public void tailing_keepsTailingUntilBackInsideTheRadius() {
        // Just outside the radius: keeps tailing.
        assertTrue(FollowPolicy.shouldTail(true, true, true, 20.1, RADIUS, true));
        // Back inside the radius: stops tailing.
        assertFalse(FollowPolicy.shouldTail(true, true, true, RADIUS, RADIUS, true));
        // Well inside: no tailing.
        assertFalse(FollowPolicy.shouldTail(true, true, true, 5.0, RADIUS, true));
    }

    @Test
    public void leaveMarginIsThree() {
        org.junit.jupiter.api.Assertions.assertEquals(3.0, FollowPolicy.LEAVE_MARGIN, 0.0001);
    }

    @Test
    public void insideTheHomeRadius_sheDoesNotTailSoHouseWorkRuns() {
        // The little walks about inside her home area: she is not tailing (NannyData.isAwayFollowing
        // is false), so HouseWorkTask and HandWorkTask may work; past radius + margin she tails again
        // and both tasks stand down at once.
        assertFalse(FollowPolicy.shouldTail(true, true, true, 10.0, 50.0, true));
        assertFalse(FollowPolicy.shouldTail(true, true, true, 50.0, 50.0, true));
        assertFalse(FollowPolicy.shouldTail(true, true, true, 52.0, 50.0, false));
        assertTrue(FollowPolicy.shouldTail(true, true, true, 50.5, 50.0, true));
        assertTrue(FollowPolicy.shouldTail(true, true, true, 53.5, 50.0, false));
    }
}
