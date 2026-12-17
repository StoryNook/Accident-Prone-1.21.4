package com.storynook.nanny.tasks.carry;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

public class HighchairMealTest {

    @Test
    public void theMealEndsWhenTheyHaveEaten() {
        assertFalse(HighchairDestination.mealOver(8, 14, false, 10_000L));
        assertTrue(HighchairDestination.mealOver(14, 14, false, 10_000L));
    }

    @Test
    public void nobodyIsLeftSittingWithNothingToEatOrForTooLong() {
        assertTrue(HighchairDestination.mealOver(8, 14, true, 10_000L));
        assertTrue(HighchairDestination.mealOver(8, 14, false, HighchairDestination.MEAL_MILLIS + 1));
    }

    @Test
    public void aFinishedMealDoesNotEndTheSittingWhileTheDiaperIsStillInPlay() {
        assertTrue(HighchairDestination.mayLetOut(true, false, false, 60_000L));
        // she is letting a laxative work, or they are too full to move: they stay
        assertFalse(HighchairDestination.mayLetOut(true, true, false, 60_000L));
        assertFalse(HighchairDestination.mayLetOut(true, false, true, 60_000L));
        // still eating
        assertFalse(HighchairDestination.mayLetOut(false, false, false, 60_000L));
        // but never for ever
        assertTrue(HighchairDestination.mayLetOut(false, true, true, HighchairDestination.HARD_CAP_MILLIS + 1));
    }

    @Test
    public void onlyTheSternMoodsAddALaxativeOfTheirOwnAccordAndNotOften() {
        org.junit.jupiter.api.Assertions.assertEquals(0.0, HighchairDestination.chairDoseChance("SWEET"));
        org.junit.jupiter.api.Assertions.assertEquals(0.0, HighchairDestination.chairDoseChance("CARING"));
        assertTrue(HighchairDestination.chairDoseChance("STRICT") > 0 && HighchairDestination.chairDoseChance("STRICT") <= 0.15);
        assertTrue(HighchairDestination.chairDoseChance("WARDEN") > HighchairDestination.chairDoseChance("STRICT"));
        assertTrue(HighchairDestination.chairDoseChance("WARDEN") <= 0.25);
    }
}
