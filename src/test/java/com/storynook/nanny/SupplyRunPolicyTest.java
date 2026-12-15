package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/**
 * Plain-Java coverage for {@link SupplyRunPolicy}: which supply is she lowest
 * on, and how much of it should she carry back.
 */
public class SupplyRunPolicyTest {

    @Test
    public void categoriesMatchTheScannerConstants() {
        assertEquals("@diapers", SupplyRunPolicy.Need.DIAPERS.category);
        assertEquals("@food", SupplyRunPolicy.Need.FOOD.category);
        assertEquals("@water", SupplyRunPolicy.Need.WATER.category);
    }

    @Test
    public void lowMarksAndFillTos() {
        assertEquals(2, SupplyRunPolicy.Need.DIAPERS.lowMark);
        assertEquals(4, SupplyRunPolicy.Need.DIAPERS.fillTo);
        assertEquals(2, SupplyRunPolicy.Need.FOOD.lowMark);
        assertEquals(4, SupplyRunPolicy.Need.FOOD.fillTo);
        assertEquals(1, SupplyRunPolicy.Need.WATER.lowMark);
        assertEquals(3, SupplyRunPolicy.Need.WATER.fillTo);
    }

    @Test
    public void mostUrgent_twoDiapersIsNotLowButOneIs() {
        // 2 diapers is exactly the low mark: not low.
        assertNull(SupplyRunPolicy.mostUrgent(2, 2, 1), "2 diapers / 2 food / 1 water is fine");
        assertEquals(SupplyRunPolicy.Need.DIAPERS, SupplyRunPolicy.mostUrgent(1, 2, 1));
        assertEquals(SupplyRunPolicy.Need.DIAPERS, SupplyRunPolicy.mostUrgent(0, 0, 0));
    }

    @Test
    public void mostUrgent_prefersDiapersThenWaterThenFood() {
        // Diapers and water and food all low: diapers wins.
        assertEquals(SupplyRunPolicy.Need.DIAPERS, SupplyRunPolicy.mostUrgent(0, 0, 0));
        // Diapers fine, water and food low: water wins over food.
        assertEquals(SupplyRunPolicy.Need.WATER, SupplyRunPolicy.mostUrgent(2, 0, 0));
        // Only food low.
        assertEquals(SupplyRunPolicy.Need.FOOD, SupplyRunPolicy.mostUrgent(2, 1, 1));
    }

    @Test
    public void mostUrgent_waterZeroBeatsFoodZero() {
        assertEquals(SupplyRunPolicy.Need.WATER, SupplyRunPolicy.mostUrgent(5, 0, 0));
    }

    @Test
    public void mostUrgent_allFineIsNull() {
        assertNull(SupplyRunPolicy.mostUrgent(4, 4, 3));
        assertNull(SupplyRunPolicy.mostUrgent(99, 99, 99));
    }

    @Test
    public void toTake_fillsUpToFillTo() {
        // 1 diaper, wants 4, container has plenty, room for it all.
        assertEquals(3, SupplyRunPolicy.toTake(SupplyRunPolicy.Need.DIAPERS, 1, 18, 20));
        // Water: fill to 3.
        assertEquals(2, SupplyRunPolicy.toTake(SupplyRunPolicy.Need.WATER, 1, 18, 20));
        assertEquals(3, SupplyRunPolicy.toTake(SupplyRunPolicy.Need.WATER, 0, 18, 20));
    }

    @Test
    public void toTake_containerHasFewer() {
        assertEquals(2, SupplyRunPolicy.toTake(SupplyRunPolicy.Need.DIAPERS, 1, 18, 2));
        assertEquals(0, SupplyRunPolicy.toTake(SupplyRunPolicy.Need.DIAPERS, 1, 18, 0));
        assertEquals(0, SupplyRunPolicy.toTake(SupplyRunPolicy.Need.DIAPERS, 1, 18, -3));
    }

    @Test
    public void toTake_noFreeSlots() {
        assertEquals(0, SupplyRunPolicy.toTake(SupplyRunPolicy.Need.DIAPERS, 0, 0, 20));
        assertEquals(0, SupplyRunPolicy.toTake(SupplyRunPolicy.Need.FOOD, 1, -1, 20));
    }

    @Test
    public void toTake_alreadyAboveFillTo() {
        assertEquals(0, SupplyRunPolicy.toTake(SupplyRunPolicy.Need.DIAPERS, 4, 18, 20));
        assertEquals(0, SupplyRunPolicy.toTake(SupplyRunPolicy.Need.DIAPERS, 9, 18, 20));
        assertEquals(0, SupplyRunPolicy.toTake(SupplyRunPolicy.Need.WATER, 3, 18, 20));
    }

    @Test
    public void toTake_nullNeed() {
        assertEquals(0, SupplyRunPolicy.toTake(null, 0, 18, 20));
    }
}