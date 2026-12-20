package com.storynook.PlayerStatsManagement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** The diuretic's dose, cap, delay and bladder multiplier (pure). */
public class DiureticMathTest {

    @AfterEach
    public void reset() { DiureticMath.setCapMinutes(DiureticMath.DEFAULT_MAX_MINUTES); }

    @Test
    public void defaultsMatchTheLaxative() {
        assertEquals(LaxMath.DEFAULT_MAX_MINUTES, DiureticMath.DEFAULT_MAX_MINUTES);
        assertEquals(LaxMath.DOSE_ITEM, DiureticMath.DOSE_ITEM);
        assertEquals(30 * LaxMath.UNITS_PER_MINUTE, DiureticMath.capUnits());
    }

    @Test
    public void dosesAddUpToTheCapAndNoFurther() {
        DiureticMath.setCapMinutes(2);   // 60 units
        int t = 0;
        t = DiureticMath.add(t, DiureticMath.DOSE_ITEM);
        t = DiureticMath.add(t, DiureticMath.DOSE_ITEM);
        assertEquals(60, t);
        assertEquals(60, DiureticMath.add(t, DiureticMath.DOSE_ITEM));
    }

    @Test
    public void aLoweredCapNeverShortensWhatRuns() {
        DiureticMath.setCapMinutes(1);
        assertEquals(500, DiureticMath.add(500, 30));
    }

    @Test
    public void playerStatsUsesTheDiureticCap() {
        DiureticMath.setCapMinutes(1);   // 30 units
        PlayerStats st = new PlayerStats();
        st.increaseDurEffectDuration(20);
        st.increaseDurEffectDuration(20);
        assertEquals(30, st.getDurEffectDuration());
    }

    @Test
    public void delayIsOneToThreeMinutes() {
        assertEquals(DiureticMath.DELAY_MIN, DiureticMath.delayUnits(0.0));
        assertEquals(DiureticMath.DELAY_MAX, DiureticMath.delayUnits(0.9999999));
        assertEquals(DiureticMath.DELAY_MIN, DiureticMath.delayUnits(-5));
        assertTrue(DiureticMath.DELAY_MIN >= 30 && DiureticMath.DELAY_MAX <= 90);
    }

    @Test
    public void workingNeedsTheWaitOverAndTimeLeft() {
        assertFalse(DiureticMath.working(5, 100));
        assertFalse(DiureticMath.working(0, 0));
        assertTrue(DiureticMath.working(0, 1));
    }

    @Test
    public void bladderMultiplierAppliesOnlyWhileWorkingAndNeverSlows() {
        assertEquals(3.0, DiureticMath.bladderMultiplier(true, 3.0));
        assertEquals(1.0, DiureticMath.bladderMultiplier(false, 3.0));
        assertEquals(1.0, DiureticMath.bladderMultiplier(true, 0.2));
        assertEquals(1.0, DiureticMath.bladderMultiplier(true, Double.NaN));
        assertEquals(1.0, DiureticMath.bladderMultiplier(true, 1.0));
    }
}
