package com.storynook.furniture.legacy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.storynook.furniture.CribPlacementService;
import com.storynook.furniture.legacy.LegacyCribRules.Cell;
import com.storynook.furniture.legacy.LegacyCribRules.Verdict;

public class LegacyCribRulesTest {

    private static boolean old(String name, boolean invisible, boolean slime, Integer model, boolean others, boolean marker) {
        return LegacyCribRules.isOldCrib(name, invisible, slime, model, others, marker);
    }

    @Test
    public void recognisesTheOldPluginsCrib() {
        assertTrue(old("Crib", true, true, 627002, true, false));
        assertTrue(old("Crib", true, true, 627000, true, false));
        assertTrue(old("Crib", true, true, 627009, true, false));
        assertTrue(old(null, true, true, 627008, true, false));        // lost its name; the model still marks it
        assertTrue(old("", true, true, 627008, true, false));
    }

    @Test
    public void aStandNamedCribWithoutTheRestIsLeftAlone() {
        assertFalse(old("Crib", true, false, null, true, false));      // empty helmet (3 of these in the test world)
        assertFalse(old("Crib", true, true, null, true, false));       // slime ball with no model
        assertFalse(old("Crib", true, true, 1234, true, false));       // some other model
        assertFalse(old("Crib", true, true, 627010, true, false));     // outside the wood range
        assertFalse(old("Crib", false, true, 627002, true, false));    // visible stand
        assertFalse(old("Crib", true, true, 627002, false, false));    // holds other items: would lose them
        assertFalse(old("Crib", true, true, 627002, true, true));      // already carries a current marker
        assertFalse(old("crib", true, true, 627002, true, false));
        assertFalse(old("Pail_" + java.util.UUID.randomUUID(), true, true, 628000, true, false));
    }

    @Test
    public void variantIsTheModelOffset() {
        assertEquals(0, LegacyCribRules.variantFor(627000));
        assertEquals(5, LegacyCribRules.variantFor(627005));
    }

    @Test
    public void yawMapsSoTheCribCoversTheSameTwoCells() {
        // old: stand cell + east / south / west / north for yaw 0 / 90 / 180 / 270
        int[][] oldFoot = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};
        float[] oldYaw = {0f, 90f, 180f, 270f};
        for (int i = 0; i < 4; i++) {
            float y = LegacyCribRules.newYawFor(oldYaw[i]);
            assertEquals(oldFoot[i][0], CribPlacementService.footDx(y), "dx for old yaw " + oldYaw[i]);
            assertEquals(oldFoot[i][1], CribPlacementService.footDz(y), "dz for old yaw " + oldYaw[i]);
        }
    }

    @Test
    public void storedYawsAsSavedInTheWorldAreSnapped() {
        assertEquals(LegacyCribRules.newYawFor(180f), LegacyCribRules.newYawFor(-180f));
        assertEquals(LegacyCribRules.newYawFor(270f), LegacyCribRules.newYawFor(-90f));
        assertEquals(LegacyCribRules.newYawFor(90f), LegacyCribRules.newYawFor(92.3f));
        assertEquals(90f, LegacyCribRules.newYawFor(180f));
        assertEquals(0f, LegacyCribRules.newYawFor(90f));
    }

    @Test
    public void convertsOnAirOrBeds() {
        assertEquals(Verdict.CONVERT, LegacyCribRules.decide(true, Cell.AIR, Cell.AIR, false, false));
        assertEquals(Verdict.CONVERT, LegacyCribRules.decide(true, Cell.BED, Cell.BED, false, false));
        assertEquals(Verdict.CONVERT, LegacyCribRules.decide(true, Cell.BED, Cell.AIR, false, false));
    }

    @Test
    public void leavesTheOldOneWhenItCannotBePlaced() {
        assertEquals(Verdict.BLOCKED_NO_FLOOR, LegacyCribRules.decide(false, Cell.AIR, Cell.AIR, false, false));
        assertEquals(Verdict.BLOCKED_FOOTPRINT, LegacyCribRules.decide(true, Cell.OTHER, Cell.AIR, false, false));
        assertEquals(Verdict.BLOCKED_FOOTPRINT, LegacyCribRules.decide(true, Cell.BED, Cell.OTHER, false, false));
    }

    @Test
    public void waitsForAPlayerInTheFootprint() {
        assertEquals(Verdict.WAIT_PLAYER, LegacyCribRules.decide(true, Cell.BED, Cell.BED, true, false));
    }

    @Test
    public void anExistingCurrentCribMeansNoDuplicate() {
        assertEquals(Verdict.REMOVE_STALE_STAND, LegacyCribRules.decide(true, Cell.BED, Cell.BED, false, true));
        assertEquals(Verdict.REMOVE_STALE_STAND, LegacyCribRules.decide(false, Cell.OTHER, Cell.OTHER, true, true));
    }

    @Test
    public void footStepsMatchTheCribRecord() {
        assertEquals(0, CribPlacementService.footDx(0f));
        assertEquals(1, CribPlacementService.footDz(0f));
        assertEquals(-1, CribPlacementService.footDx(90f));
        assertEquals(0, CribPlacementService.footDz(90f));
        assertEquals(-1, CribPlacementService.footDz(180f));
        assertEquals(1, CribPlacementService.footDx(270f));
    }
}
