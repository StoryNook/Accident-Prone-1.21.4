package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import com.storynook.nanny.DiaperOrderLaxative.Burst;
import com.storynook.nanny.NannyData.MoodTier;
import org.junit.jupiter.api.Test;

/** Which dose a held order gets, and the back-to-back burst for an extra naughty, trapped little (pure). */
public class DiaperOrderBurstTest {

    private static final int DOSE = 30;
    private static final int CAP = 20 * 30;   // 20 minutes

    private static Burst b(MoodTier t, int ceiling, boolean naughty, boolean trapped, int stacked) {
        return DiaperOrderLaxative.burst(t, ceiling, naughty, trapped, stacked, CAP, DOSE);
    }

    @Test
    public void peeGetsADiureticAndTheRestALaxative() {
        assertEquals(DiaperOrderLaxative.Dose.DIURETIC, DiaperOrderLaxative.doseFor(UseDiaperOrder.Need.PEE));
        assertEquals(DiaperOrderLaxative.Dose.LAXATIVE, DiaperOrderLaxative.doseFor(UseDiaperOrder.Need.POOP));
        assertEquals(DiaperOrderLaxative.Dose.LAXATIVE, DiaperOrderLaxative.doseFor(UseDiaperOrder.Need.EITHER));
    }

    @Test
    public void allThreeConditionsAreNeeded() {
        assertTrue(b(MoodTier.WARDEN, 3, true, true, 0).gapWaived());
        assertEquals(new Burst(1, false), b(MoodTier.WARDEN, 3, false, true, 0));   // not extra naughty
        assertEquals(new Burst(1, false), b(MoodTier.WARDEN, 3, true, false, 0));   // not trapped
        assertEquals(new Burst(1, false), b(MoodTier.WARDEN, 3, false, false, 0));
    }

    @Test
    public void eachMoodsMaximum() {
        assertEquals(3, b(MoodTier.WARDEN, 3, true, true, 0).doses());
        assertEquals(2, b(MoodTier.STRICT, 3, true, true, 0).doses());
        assertEquals(new Burst(1, false), b(MoodTier.CARING, 3, true, true, 0));
        assertEquals(new Burst(1, false), b(MoodTier.SWEET, 3, true, true, 0));
        assertEquals(3, DiaperOrderLaxative.burstMax(MoodTier.WARDEN));
        assertEquals(2, DiaperOrderLaxative.burstMax(MoodTier.STRICT));
        assertEquals(1, DiaperOrderLaxative.burstMax(MoodTier.CARING));
    }

    @Test
    public void ceilingLimitsAndOneTurnsItOff() {
        assertEquals(2, b(MoodTier.WARDEN, 2, true, true, 0).doses());
        assertEquals(new Burst(1, false), b(MoodTier.WARDEN, 1, true, true, 0));
        assertEquals(new Burst(1, false), b(MoodTier.WARDEN, 0, true, true, 0));
        assertEquals(3, b(MoodTier.WARDEN, 9, true, true, 0).doses());   // never above the mood's own maximum
    }

    @Test
    public void headroomLimitsThreeDownToTwoOneAndNone() {
        assertEquals(3, b(MoodTier.WARDEN, 3, true, true, CAP - 3 * DOSE).doses());
        assertEquals(2, b(MoodTier.WARDEN, 3, true, true, CAP - 2 * DOSE).doses());
        assertEquals(1, b(MoodTier.WARDEN, 3, true, true, CAP - 2 * DOSE + 1).doses());   // 1 unit short of two doses: one fits
        assertEquals(1, b(MoodTier.WARDEN, 3, true, true, CAP - DOSE).doses());
        assertEquals(0, b(MoodTier.WARDEN, 3, true, true, CAP - DOSE + 1).doses());
        assertEquals(0, b(MoodTier.WARDEN, 3, true, true, CAP + 50).doses());
        assertTrue(b(MoodTier.WARDEN, 3, true, true, CAP).gapWaived());
    }

    @Test
    public void extraNaughtyIsSevereOrWorse() {
        assertTrue(DiaperOrderLaxative.extraNaughty(DisciplineDispatcher.Band.SEVERE));
        assertTrue(DiaperOrderLaxative.extraNaughty(DisciplineDispatcher.Band.FLOOR));
        assertFalse(DiaperOrderLaxative.extraNaughty(DisciplineDispatcher.Band.SERIOUS));
        assertFalse(DiaperOrderLaxative.extraNaughty(DisciplineDispatcher.Band.NONE));
    }

    @Test
    public void trappedByPantsOrAnyHold() {
        assertTrue(DiaperOrderLaxative.trapped(true, List.of()));
        for (String hold : new String[] {"CRIB_NAP", "TRAP_USE", "HIGHCHAIR", "LEASH_WARD"}) {
            assertTrue(DiaperOrderLaxative.trapped(false, List.of(hold)), hold);
        }
        assertFalse(DiaperOrderLaxative.trapped(false, List.of("FORCE_FEED_LAXATIVE", "HYPNOSIS_USE", "DELAYED_CHANGE", "BINDING_LEGGINGS")));
        assertFalse(DiaperOrderLaxative.trapped(false, null));
    }

    @Test
    public void coyMoodsNeverNameItAndSayMoreThanOne() {
        String coy = DiaperOrderLaxative.facts(UseDiaperOrder.Need.PEE, 3, false, 3);
        assertTrue(coy.contains("more than one"));
        assertFalse(coy.toLowerCase().contains("diuretic") || coy.toLowerCase().contains("laxative"));
        assertFalse(coy.contains("3 doses"));
        String open = DiaperOrderLaxative.facts(UseDiaperOrder.Need.PEE, 3, true, 3);
        assertTrue(open.contains("3 doses") && open.contains("diuretic"));
        assertEquals(DiaperOrderLaxative.facts(UseDiaperOrder.Need.POOP, 3, true), DiaperOrderLaxative.facts(UseDiaperOrder.Need.POOP, 3, true, 1));
        assertTrue(DiaperOrderLaxative.facts(UseDiaperOrder.Need.POOP, 3, true).contains("laxative"));
        assertTrue(DiaperOrderLaxative.facts(UseDiaperOrder.Need.PEE, 3, false).contains("help them along"));
    }

    @Test
    public void diureticIsItsOwnKindOfDose() {
        assertEquals(DisciplinePlan.Kind.DOSE_BLADDER, DisciplinePlan.kindOf("FORCE_FEED_DIURETIC"));
        assertEquals(DisciplinePlan.Kind.DOSE, DisciplinePlan.kindOf("FORCE_FEED_LAXATIVE"));
    }
}
