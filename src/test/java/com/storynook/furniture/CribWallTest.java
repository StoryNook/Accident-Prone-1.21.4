package com.storynook.furniture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

public class CribWallTest {

    private static boolean has(List<int[]> cells, int x, int y, int z) {
        for (int[] c : cells) if (c[0] == x && c[1] == y && c[2] == z) return true;
        return false;
    }

    @Test
    public void theWallGoesRoundTheBedAndLeavesTheBedFree() {
        // a bed lying on (10,5) and (11,5), at height 64
        List<int[]> cells = Crib.ringCells(10, 5, 11, 5, 64, 3);
        // 4 x 3 cells round a 2 x 1 bed is 10 a level
        assertEquals(30, cells.size());
        assertFalse(has(cells, 10, 64, 5));
        assertFalse(has(cells, 11, 65, 5));
        assertTrue(has(cells, 9, 64, 5));
        assertTrue(has(cells, 12, 66, 5));
        assertTrue(has(cells, 9, 64, 4));    // a corner
        assertTrue(has(cells, 10, 65, 6));
        assertFalse(has(cells, 10, 67, 6));  // no higher than asked
    }

    @Test
    public void theBedMayLieEitherWay() {
        List<int[]> cells = Crib.ringCells(3, 8, 3, 7, 70, 1);
        assertEquals(10, cells.size());
        assertFalse(has(cells, 3, 70, 7));
        assertFalse(has(cells, 3, 70, 8));
        assertTrue(has(cells, 3, 70, 6));
        assertTrue(has(cells, 3, 70, 9));
    }
}
