package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The pure search for a place to stand to reach a container, with a hand-made block grid. */
public class StandSpotsTest {

    /** A world of solid blocks below {@code floorY} (floor top at floorY-1... feet at floorY) plus listed solids. */
    private static final class Grid implements StandSpots.Terrain {
        final int floorY;
        final Set<String> solid = new HashSet<>();

        Grid(int floorY) {
            this.floorY = floorY;
        }

        Grid solid(int x, int y, int z) {
            solid.add(x + "," + y + "," + z);
            return this;
        }

        @Override
        public boolean passable(int x, int y, int z) {
            return y >= floorY && !solid.contains(x + "," + y + "," + z);
        }

        @Override
        public boolean liquid(int x, int y, int z) {
            return false;
        }
    }

    @Test
    public void aChestOnTheFloorIsReachedFromBesideIt() {
        Grid g = new Grid(64);
        int[] at = StandSpots.find(g, 10, 64, 10);
        assertNotNull(at);
        assertEquals(64, at[1], "feet at the chest's own level");
        assertEquals(1, Math.abs(at[0] - 10) + Math.abs(at[2] - 10), "right next to it");
    }

    @Test
    public void aChestThreeUpInAStackIsReachedFromTheFloor() {
        // chests at y 64, 65, 66 in a column at (10, 10); the floor top is y 63, feet stand at y 64 beside.
        Grid g = new Grid(64).solid(10, 64, 10).solid(10, 65, 10).solid(10, 66, 10).solid(10, 67, 10);
        // a wall behind (x 9) up to y 70, so only the floor beside is open; the chest to reach is at y 67.
        for (int y = 64; y <= 70; y++) g.solid(9, y, 10).solid(9, y, 9).solid(9, y, 11);
        int[] at = StandSpots.find(g, 10, 67, 10);
        assertNotNull(at, "a player standing on the floor can open a chest 3 above it");
        assertEquals(64, at[1], "stands on the floor, not at the chest's level");
        assertTrue(Math.abs(at[0] - 10) + Math.abs(at[2] - 10) >= 1);
    }

    @Test
    public void aChestTooHighToReachHasNoSpot() {
        Grid g = new Grid(64);
        assertNull(StandSpots.find(g, 10, 72, 10), "8 blocks up is out of reach from the floor");
    }

    @Test
    public void prefersTheSpotNextToItOverOneTwoAway() {
        Grid g = new Grid(64).solid(11, 64, 10).solid(9, 64, 10).solid(10, 64, 11);
        int[] at = StandSpots.find(g, 10, 64, 10);
        assertArrayEquals(new int[] {10, 64, 9}, at, "only the north side is free");
    }

    @Test
    public void needsHeadRoomAndAFloor() {
        // the only neighbouring column has a ceiling right over the feet: not a place to stand
        Grid g = new Grid(64);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (dx != 0 || dz != 0) g.solid(10 + dx, 65, 10 + dz);
            }
        }
        int[] at = StandSpots.find(g, 10, 64, 10);
        assertNull(at, "no head room anywhere around");
    }
}
