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
}
