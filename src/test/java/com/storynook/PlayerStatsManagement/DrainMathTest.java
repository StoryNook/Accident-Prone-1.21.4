package com.storynook.PlayerStatsManagement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The faster food and thirst drain while an effect works (pure). */
public class DrainMathTest {

    @Test
    public void hungerAddsExhaustionOnlyWhileWorking() {
        double x = DrainMath.extraExhaustion(true, 1.5, 1.0, 20, true);
        assertEquals(DrainMath.BASE_EXHAUSTION_PER_UPDATE * 0.5, x, 1e-9);
        assertEquals(0.0, DrainMath.extraExhaustion(false, 1.5, 1.0, 20, true));
    }

    @Test
    public void multiplierOneIsOff() {
        assertEquals(0.0, DrainMath.extraExhaustion(true, 1.0, 1.0, 20, true));
        assertEquals(0.0, DrainMath.extraExhaustion(true, 0.5, 1.0, 20, true));
        assertEquals(0.0, DrainMath.extraExhaustion(true, Double.NaN, 1.0, 20, true));
    }

    @Test
    public void neverWhenHungerDoesNotApply() {
        assertEquals(0.0, DrainMath.extraExhaustion(true, 3.0, 1.0, 20, false));   // creative, spectator, peaceful
    }

    @Test
    public void neverStarvesAPlayer() {
        assertEquals(0.0, DrainMath.extraExhaustion(true, 3.0, 1.0, DrainMath.FOOD_FLOOR, true));
        assertEquals(0.0, DrainMath.extraExhaustion(true, 3.0, 1.0, 0, true));
        assertTrue(DrainMath.extraExhaustion(true, 3.0, 1.0, DrainMath.FOOD_FLOOR + 1, true) > 0);
    }

    @Test
    public void activityScalesButIsClamped() {
        double idle = DrainMath.extraExhaustion(true, 2.0, 1.0, 20, true);
        assertEquals(idle * 1.5, DrainMath.extraExhaustion(true, 2.0, 1.5, 20, true), 1e-9);
        assertEquals(idle * DrainMath.MAX_ACTIVITY, DrainMath.extraExhaustion(true, 2.0, 99.0, 20, true), 1e-9);
        assertEquals(idle, DrainMath.extraExhaustion(true, 2.0, 0.0, 20, true), 1e-9);
    }

    @Test
    public void thirstMultipliesOnlyWhileWorking() {
        assertEquals(0.15, DrainMath.thirst(0.1, true, 1.5), 1e-9);
        assertEquals(0.1, DrainMath.thirst(0.1, false, 1.5), 1e-9);
        assertEquals(0.1, DrainMath.thirst(0.1, true, 1.0), 1e-9);
        assertEquals(0.1, DrainMath.thirst(0.1, true, 0.3), 1e-9);
    }

    @Test
    public void workingMatchesTheLaxativeStart() {
        assertTrue(DrainMath.working(0, 5));
        assertEquals(false, DrainMath.working(3, 5));
    }
}
