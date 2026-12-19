package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.storynook.nanny.DisciplineDispatcher.Band;
import com.storynook.nanny.DisciplinePlan.Decision;
import com.storynook.nanny.DisciplinePlan.Option;

public class DisciplinePlanTest {

    private static Option p(String a, String blocked) { return new Option(a, true, false, blocked); }
    private static Option e(String a, String blocked) { return new Option(a, false, true, blocked); }

    @Test
    public void nothingOwedAboveWarn() {
        Decision d = DisciplinePlan.decide(Band.NONE, false, false, 0, List.of(p("LEASH_WARD", null)), n -> 0);
        assertNull(d.pick());
        assertNull(d.why(), "no reason is logged when nothing is owed");
    }

    @Test
    public void floorPicksAPossiblePersistentOne() {
        Decision d = DisciplinePlan.decide(Band.FLOOR, false, false, 0,
                List.of(p("LEASH_WARD", "no home set"), p("BINDING_LEGGINGS", null), e("HYPNOSIS_USE", null)), n -> 0);
        assertEquals("BINDING_LEGGINGS", d.pick());
    }

    @Test
    public void fullSlotsFallToEventPool() {
        Decision d = DisciplinePlan.decide(Band.MODERATE, false, false, 1,
                List.of(p("LEASH_WARD", null), e("FORCE_FEED_LAXATIVE", null)), n -> 0);
        assertEquals("FORCE_FEED_LAXATIVE", d.pick());
    }

    @Test
    public void persistentPoolEmptyFallsToEventPool() {
        Decision d = DisciplinePlan.decide(Band.SEVERE, false, false, 0,
                List.of(p("LEASH_WARD", "already in effect"), e("HYPNOSIS_USE", null)), n -> 0);
        assertEquals("HYPNOSIS_USE", d.pick());
    }

    @Test
    public void trapAndCribAreInBothPools() {
        Option trap = new Option("TRAP_USE", true, true, null);
        assertEquals("TRAP_USE", DisciplinePlan.decide(Band.SEVERE, false, false, 0, List.of(trap), n -> 0).pick());
        assertEquals("TRAP_USE", DisciplinePlan.decide(Band.SEVERE, false, false, 3, List.of(trap), n -> 0).pick());
    }

    @Test
    public void randomIndexIsClamped() {
        Decision d = DisciplinePlan.decide(Band.SEVERE, false, false, 0,
                List.of(p("A", null), p("B", null)), n -> 99);
        assertEquals("B", d.pick());
    }

    @Test
    public void nothingPossibleSaysWhyWithStableText() {
        List<Option> opts = List.of(p("LEASH_WARD", "no home set"), p("BINDING_LEGGINGS", "cooling down"),
                e("HYPNOSIS_USE", "not allowed for STRICT"));
        Decision a = DisciplinePlan.decide(Band.FLOOR, false, false, 0, opts, n -> 0);
        Decision b = DisciplinePlan.decide(Band.FLOOR, false, false, 0, opts, n -> 0);
        assertNull(a.pick());
        assertTrue(a.why().contains("LEASH_WARD (no home set)"));
        assertTrue(a.why().contains("HYPNOSIS_USE (not allowed for STRICT)"));
        assertEquals(a.why(), b.why(), "the same state gives the same text, so it is logged once");
    }

    @Test
    public void praiseAndPacingHoldHerBackWithoutBlame() {
        List<Option> opts = List.of(p("LEASH_WARD", null));
        assertNull(DisciplinePlan.decide(Band.FLOOR, true, false, 0, opts, n -> 0).pick());
        assertNull(DisciplinePlan.decide(Band.FLOOR, false, true, 0, opts, n -> 0).pick());
    }
}
