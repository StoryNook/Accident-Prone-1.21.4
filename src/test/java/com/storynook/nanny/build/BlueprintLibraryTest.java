package com.storynook.nanny.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

public class BlueprintLibraryTest {

    @Test
    public void everyPhrasePointsAtAPlan() {
        for (Map.Entry<String, String> e : BlueprintLibrary.phrases().entrySet()) {
            assertNotNull(BlueprintLibrary.get(e.getValue()), e.getKey());
        }
        assertNull(BlueprintLibrary.get("nope"));
        assertNull(BlueprintLibrary.get(null));
    }

    @Test
    public void caneRowMaterials() {
        Map<String, Integer> m = BlueprintLibrary.get("cane_row").materials();
        assertEquals(5, m.get("PISTON"));
        assertEquals(5, m.get("REDSTONE"));
        assertEquals(5, m.get("SUGAR_CANE"));
        assertEquals(5, m.get("DIRT"));
        assertEquals(3, m.get("WATER_BUCKET"));
        assertEquals(1, m.get("LEVER"));
        // back wall 3 high x 5, lever post 3, front wall 5, channel ends 2
        assertEquals(25, m.get("FILLER"));
    }

    @Test
    public void bambooRowNeedsNoWater() {
        Map<String, Integer> m = BlueprintLibrary.get("bamboo_row").materials();
        assertFalse(m.containsKey("WATER_BUCKET"));
        assertEquals(5, m.get("BAMBOO"));
        assertEquals(18, m.get("FILLER"));
    }

    /** Nothing is placed twice, nothing below the ground, and nothing hangs in the air unsupported at placing time. */
    @Test
    public void plansAreSoundToPlaceInOrder() {
        for (Blueprint b : BlueprintLibrary.all()) {
            Set<String> placed = new HashSet<>();
            for (Blueprint.Step s : b.getSteps()) {
                String key = s.dx() + "," + s.dy() + "," + s.dz();
                assertTrue(placed.add(key), b.getId() + " places " + key + " twice");
                assertTrue(s.dy() >= 0, b.getId() + " digs at " + key);
                boolean onGround = s.dy() == 0;
                boolean onBlock = placed.contains(s.dx() + "," + (s.dy() - 1) + "," + s.dz());
                boolean besideBlock = placed.contains((s.dx() + 1) + "," + s.dy() + "," + s.dz())
                        || placed.contains((s.dx() - 1) + "," + s.dy() + "," + s.dz())
                        || placed.contains(s.dx() + "," + s.dy() + "," + (s.dz() + 1))
                        || placed.contains(s.dx() + "," + s.dy() + "," + (s.dz() - 1));
                assertTrue(onGround || onBlock || besideBlock, b.getId() + " floats at " + key);
            }
            // The switch is one of the placed blocks.
            assertTrue(placed.contains(b.getSwitchDx() + "," + b.getSwitchDy() + "," + b.getSwitchDz()),
                    b.getId() + " has no block at its switch");
        }
    }

    /** Water only goes where walls or the bed already hold it in on all four sides. */
    @Test
    public void waterIsHeldInWhenPlaced() {
        Blueprint b = BlueprintLibrary.get("cane_row");
        Set<String> placed = new HashSet<>();
        Set<String> water = new HashSet<>();
        for (Blueprint.Step s : b.getSteps()) {
            if ("WATER".equals(s.block())) water.add(s.dx() + "," + s.dy() + "," + s.dz());
        }
        for (Blueprint.Step s : b.getSteps()) {
            String key = s.dx() + "," + s.dy() + "," + s.dz();
            if ("WATER".equals(s.block())) {
                // The whole channel (x = 2, z = -2..2) must be walled before the first bucket.
                for (int z = -2; z <= 2; z++) {
                    assertTrue(placed.contains("1,0," + z), "front wall missing at z=" + z);
                    assertTrue(placed.contains("3,0," + z), "bed missing at z=" + z);
                }
                assertTrue(placed.contains("2,0,-3") && placed.contains("2,0,3"), "channel ends missing");
            }
            placed.add(key);
        }
        assertEquals(3, water.size());
    }
}
