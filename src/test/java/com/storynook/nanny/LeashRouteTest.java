package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

public class LeashRouteTest {
    /** A trail along +x: points at x = 0, 1, 2, ... n-1, y 64, z 0. */
    private static LeashTrail line(int n) {
        LeashTrail t = new LeashTrail();
        for (int i = 0; i < n; i++) t.offer(i, 64, 0);
        return t;
    }

    @Test
    public void herInViewMeansStraightAtHerWithoutTestingPoints() {
        LeashTrail t = line(10);
        int[] asked = {0};
        LeashRoute.Choice c = LeashRoute.choose(t, 0, -5, 64, 0, () -> true, s -> { asked[0]++; return true; });
        assertEquals(LeashRoute.Kind.HER, c.kind());
        assertEquals(0, asked[0]);
    }

    @Test
    public void blockedPicksTheFarthestVisiblePointNewestFirst() {
        LeashTrail t = line(10);
        Set<Integer> visible = Set.of(3, 4, 5, 6, 7);
        LeashRoute.Choice c = LeashRoute.choose(t, 0, -5, 64, 0, () -> false, visible::contains);
        assertEquals(LeashRoute.Kind.POINT, c.kind());
        // newest (9) blocked; next tested is 3/4 of the way (about 6 or 7), visible
        assertTrue(visible.contains(c.seq()));
        assertTrue(c.seq() >= 6, "farthest-along found: " + c.seq());
    }

    @Test
    public void newestVisibleWinsAtOnce() {
        LeashTrail t = line(10);
        int[] asked = {0};
        LeashRoute.Choice c = LeashRoute.choose(t, 0, -5, 64, 0, () -> false, s -> { asked[0]++; return true; });
        assertEquals(t.newest(), c.seq());
        assertEquals(1, asked[0]);
    }

    @Test
    public void nothingVisibleLeadsToTheRememberedPointAsAFallback() {
        LeashTrail t = line(10);
        LeashRoute.Choice c = LeashRoute.choose(t, 2, -5, 64, 0, () -> false, s -> false);
        assertEquals(LeashRoute.Kind.FALLBACK, c.kind());
        assertEquals(2, c.seq());
    }

    @Test
    public void staleRememberedPointClampsToTheOldest() {
        LeashTrail t = line(40);  // only the last 24 kept
        assertEquals(16, t.oldest());
        LeashRoute.Choice c = LeashRoute.choose(t, 3, -5, 64, 0, () -> false, s -> false);
        assertEquals(LeashRoute.Kind.FALLBACK, c.kind());
        assertEquals(t.oldest(), c.seq());
    }

    @Test
    public void progressOnlyAdvancesAndMovesOnWhenReached() {
        LeashTrail t = line(10);
        // standing on point 4: moves on past it (reached points are skipped)
        LeashRoute.Choice c = LeashRoute.choose(t, 4, 4.2, 64, 0, () -> false, s -> false);
        assertTrue(c.seq() > 4, "advanced: " + c.seq());
        // never goes backwards: a visible older point is not even offered
        Set<Integer> asked = new HashSet<>();
        LeashRoute.choose(t, 6, -9, 64, 0, () -> false, s -> { asked.add(s); return false; });
        assertTrue(asked.stream().allMatch(s -> s > 6), asked.toString());
    }

    @Test
    public void testsAtMostBudgetPoints() {
        LeashTrail t = line(24);
        int[] asked = {0};
        LeashRoute.choose(t, 0, -9, 64, 0, () -> false, s -> { asked[0]++; return false; });
        assertTrue(asked[0] <= LeashRoute.BUDGET, "asked " + asked[0]);
    }

    @Test
    public void emptyTrailAndNoViewStillPullsAtHer() {
        assertEquals(LeashRoute.Kind.HER, LeashRoute.choose(new LeashTrail(), 0, 0, 0, 0, () -> false, s -> true).kind());
    }

    @Test
    public void doorwayIsPassedByFollowingTheFootsteps() {
        // She walked along z=0 from x=0 to x=9 through a door at x=5; the little is at (-2, 2) behind a wall,
        // only the points before the door (x<=4) can be seen from there.
        LeashTrail t = line(10);
        LeashRoute.Choice c = LeashRoute.choose(t, 0, -2, 64, 2, () -> false, s -> t.x(s) <= 4);
        assertEquals(LeashRoute.Kind.POINT, c.kind());
        assertEquals(4, c.seq());
    }
}
