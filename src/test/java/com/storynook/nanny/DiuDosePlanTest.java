package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.storynook.PlayerStatsManagement.DiureticMath;
import com.storynook.PlayerStatsManagement.LaxMath;

/** Her cap and gap for a diuretic mirror the laxative ones (pure). */
public class DiuDosePlanTest {

    @AfterEach
    public void reset() { DiureticMath.setCapMinutes(DiureticMath.DEFAULT_MAX_MINUTES); }

    @Test
    public void herCapIsNeverAboveTheOverallCap() {
        DiureticMath.setCapMinutes(10);
        assertEquals(10 * LaxMath.UNITS_PER_MINUTE, DiuDosePlan.herCapUnits(20));
        assertEquals(5 * LaxMath.UNITS_PER_MINUTE, DiuDosePlan.herCapUnits(5));
    }

    @Test
    public void doseNeedsRoomForOneMore() {
        int cap = DiuDosePlan.herCapUnits(20);
        assertNull(DiuDosePlan.doseBlocker(cap - DiureticMath.DOSE_ITEM, cap));
        assertNotNull(DiuDosePlan.doseBlocker(cap - DiureticMath.DOSE_ITEM + 1, cap));
    }

    @Test
    public void redoseWaitsForTheGap() {
        int cap = DiuDosePlan.herCapUnits(20);
        long now = 10_000_000L;
        assertNotNull(DiuDosePlan.redoseBlocker(now, now - 60_000, 4 * 60_000L, 30, cap));
        assertNull(DiuDosePlan.redoseBlocker(now, now - 5 * 60_000, 4 * 60_000L, 30, cap));
        assertNull(DiuDosePlan.redoseBlocker(now, 0, 4 * 60_000L, 30, cap));
    }
}
