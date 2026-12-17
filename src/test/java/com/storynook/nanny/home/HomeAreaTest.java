package com.storynook.nanny.home;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

public class HomeAreaTest {

    private static HomeArea home() { return new HomeArea(100, -50); }

    @Test
    public void theSeedIsAlwaysHome() {
        HomeArea a = home();
        assertTrue(a.contains(100, -50));
        assertTrue(a.contains(108, -50) && a.contains(92, -50) && a.contains(100, -42) && a.contains(100, -58));
        assertFalse(a.contains(140, -50));
        assertEquals(9, a.size());
    }

    @Test
    public void useNextToHomeGrowsIt() {
        HomeArea a = home();
        assertTrue(a.use(115, -50, 1));
        assertTrue(a.contains(115, -50));
        assertEquals(10, a.size());
        assertFalse(a.use(115, -50, 2), "already home");
    }

    @Test
    public void useFarAwayDoesNothingButAChainReachesOut() {
        HomeArea a = home();
        assertFalse(a.use(600, -50, 1));
        assertEquals(9, a.size());
        for (int x = 112; x <= 600; x += 16) a.use(x, -50, 1);
        assertTrue(a.contains(592, -50));
    }

    @Test
    public void cellsWorkBelowZero() {
        assertEquals(-1, HomeArea.cell(-1));
        assertEquals(-1, HomeArea.cell(-8));
        assertEquals(-2, HomeArea.cell(-9));
        assertEquals(0, HomeArea.cell(7));
        assertEquals(1, HomeArea.cell(8));
    }

    @Test
    public void unusedSquaresDropOutUnlessPinnedOrKept() {
        HomeArea a = home();
        a.use(115, -50, 10);
        assertEquals(0, a.expire(15, 7, null));
        assertEquals(1, a.expire(20, 7, null));
        assertFalse(a.contains(115, -50));
        a.add(115, -50, 10);
        assertEquals(0, a.expire(99, 7, null), "added by hand stays");
        a.use(100, -30, 10);
        assertEquals(0, a.expire(99, 7, (cx, cz) -> true), "holds something she remembers");
        assertEquals(1, a.expire(99, 7, (cx, cz) -> false));
    }

    @Test
    public void removedSquaresStayOutUntilAddedBack() {
        HomeArea a = home();
        a.use(115, -50, 1);
        assertTrue(a.remove(115, -50));
        assertFalse(a.contains(115, -50));
        assertFalse(a.use(115, -50, 2));
        assertTrue(a.add(115, -50, 2));
        assertTrue(a.contains(115, -50));
        assertFalse(a.remove(100, -50), "the squares round the home point always stay");
    }

    @Test
    public void boundsAndOutlineOfTheBareSeed() {
        HomeArea a = home();
        assertArrayEquals(new int[] {88, -64, 111, -41}, a.bounds());
        List<int[]> edge = a.outline();
        assertEquals(12, edge.size());
        for (int[] p : edge) assertEquals(8, Math.abs(p[2] - p[0]) + Math.abs(p[3] - p[1]));
    }

    @Test
    public void savesAndLoads() {
        HomeArea a = home();
        a.use(115, -50, 3);
        a.add(100, -30, 4);
        a.use(100, -20, 5);
        a.remove(100, -20);
        HomeArea b = HomeArea.decode(100, -50, a.encode());
        for (int[] at : new int[][] {{115, -50}, {100, -30}, {100, -20}, {300, 300}, {100, -50}}) {
            assertEquals(a.contains(at[0], at[1]), b.contains(at[0], at[1]));
        }
        assertFalse(b.use(100, -20, 9), "still excluded after loading");
        assertEquals(0, b.expire(99, 7, (cx, cz) -> cx == HomeArea.cell(115)), "pinned and kept survive");
        HomeArea c = HomeArea.decode(100, -50, Arrays.asList(null, "", "x,y", "1,2,3,Q", "12,-7,1,A"));
        assertEquals(9, c.size());
        assertEquals(9, HomeArea.decode(100, -50, null).size());
    }

    @Test
    public void includeAddsASquareAnywhereButNotOneTakenOutByHand() {
        HomeArea a = home();
        assertTrue(a.include(600, 600, 1));
        assertTrue(a.contains(600, 600));
        assertFalse(a.include(600, 600, 1));
        assertFalse(a.include(100, -50, 1));
        a.remove(300, 300);
        assertFalse(a.include(300, 300, 1));
        assertEquals(1, a.expire(99, 7, null), "an included square can still drop out");
    }

    @Test
    public void nearMeansNextToHomeAndNotTakenOut() {
        HomeArea a = home();
        assertTrue(a.near(115, -50));
        assertFalse(a.near(100, -50), "already home");
        assertFalse(a.near(600, -50), "too far");
        a.remove(115, -50);
        assertFalse(a.near(115, -50), "taken out by hand");
    }

    @Test
    public void reachIsTheDistanceToTheFarthestCorner() {
        HomeArea a = home();
        // seed 88..111 by -64..-41 round (100, -50): 12 and 14 blocks to the far sides
        assertEquals(19, a.reach(100, -50));
        assertTrue(a.add(112, -50, 1));
        // now out to x = 119: 19 and 14
        assertEquals(24, a.reach(100, -50));
    }
}
