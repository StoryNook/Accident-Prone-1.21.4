package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.storynook.nanny.DisciplineDispatcher.Band;
import com.storynook.nanny.DisciplinePlan.Decision;
import com.storynook.nanny.DisciplinePlan.Kind;
import com.storynook.nanny.DisciplinePlan.Option;

public class DisciplinePlanTest {

    private static Option o(String a) { return new Option(a, null); }
    private static Option o(String a, String blocked) { return new Option(a, blocked); }
    private static final List<String> ALL = List.of("LEASH_WARD", "BINDING_LEGGINGS", "DIAPER_PUNISHMENT",
            "FORCE_FEED_LAXATIVE", "HYPNOSIS_USE", "TRAP_USE", "CRIB_NAP", "DELAYED_CHANGE");

    private static List<Option> allPossible() {
        List<Option> l = new ArrayList<>();
        for (String a : ALL) l.add(o(a));
        return l;
    }

    private static Decision decide(Band b, Set<String> running, List<Option> opts, int idx, String last, int per) {
        return DisciplinePlan.decide(b, false, false, running, opts, n -> idx, last, per);
    }

    @Test
    public void nothingOwedAboveWarn() {
        Decision d = decide(Band.NONE, Set.of(), allPossible(), 0, null, 1);
        assertNull(d.pick());
        assertNull(d.why(), "no reason is logged when nothing is owed");
    }

    @Test
    public void pacingFollowsTheBand() {
        assertEquals(5, DisciplinePlan.pacingMinutes(Band.WARN, 5, 3, 2, 1));
        assertEquals(3, DisciplinePlan.pacingMinutes(Band.MODERATE, 5, 3, 2, 1));
        assertEquals(2, DisciplinePlan.pacingMinutes(Band.SERIOUS, 5, 3, 2, 1));
        assertEquals(1, DisciplinePlan.pacingMinutes(Band.SEVERE, 5, 3, 2, 1));
        assertEquals(1, DisciplinePlan.pacingMinutes(Band.FLOOR, 5, 3, 2, 1), "the floor is the worst band: shortest wait");
        assertEquals(0, DisciplinePlan.pacingMinutes(Band.FLOOR, 5, 3, 2, -4), "never negative");
    }

    @Test
    public void kindsAreWearDoseAndPlacement() {
        assertEquals(Kind.WEAR, DisciplinePlan.kindOf("DIAPER_PUNISHMENT"));
        assertEquals(Kind.WEAR, DisciplinePlan.kindOf("BINDING_LEGGINGS"));
        assertEquals(Kind.DOSE, DisciplinePlan.kindOf("FORCE_FEED_LAXATIVE"));
        assertEquals(Kind.DOSE, DisciplinePlan.kindOf("HYPNOSIS_USE"));
        for (String p : List.of("LEASH_WARD", "CRIB_NAP", "TRAP_USE")) assertEquals(Kind.PLACEMENT, DisciplinePlan.kindOf(p));
        assertEquals(Kind.DELAY, DisciplinePlan.kindOf("DELAYED_CHANGE"));
        assertNull(DisciplinePlan.kindOf("NOPE"));
    }

    @Test
    public void aDifferentKindStacksOnARunningOne() {
        // Locked pants (a wear) are on: she adds a dose or a placement, never another wear.
        for (int i = 0; i < 6; i++) {
            Decision d = decide(Band.SEVERE, Set.of("BINDING_LEGGINGS"), allPossible(), i, null, 1);
            assertTrue(Set.of("FORCE_FEED_LAXATIVE", "HYPNOSIS_USE", "LEASH_WARD", "CRIB_NAP", "TRAP_USE", "DELAYED_CHANGE").contains(d.pick()),
                    "picked " + d.pick());
        }
    }

    @Test
    public void laxativeWithALockAndACribAllRunTogether() {
        Set<String> running = Set.of("BINDING_LEGGINGS", "FORCE_FEED_LAXATIVE", "CRIB_NAP", "DELAYED_CHANGE");
        Decision d = decide(Band.SEVERE, running, allPossible(), 0, null, 1);
        assertNull(d.pick(), "a full stack: one of each kind, so she waits");
        assertTrue(d.why().contains("DIAPER_PUNISHMENT"));
    }

    @Test
    public void theSamePunishmentIsNeverDoubled() {
        List<Option> only = List.of(o("FORCE_FEED_LAXATIVE"));
        assertNull(decide(Band.SEVERE, Set.of("FORCE_FEED_LAXATIVE"), only, 0, null, 1).pick());
        assertNull(decide(Band.SEVERE, Set.of("FORCE_FEED_LAXATIVE"), only, 0, null, 3).pick(), "not even with a higher per-kind limit");
        assertEquals("already in effect", DisciplinePlan.stackBlocker(Set.of("LEASH_WARD"), "LEASH_WARD"));
        assertNull(DisciplinePlan.stackBlocker(Set.of("LEASH_WARD"), "CRIB_NAP"));
    }

    @Test
    public void placementsExcludeEachOther() {
        // In the crib: no trap, no leash, whatever the limit.
        for (int per : new int[] {1, 5}) {
            Decision d = decide(Band.SEVERE, Set.of("CRIB_NAP"),
                    List.of(o("TRAP_USE"), o("LEASH_WARD")), 0, null, per);
            assertNull(d.pick());
        }
        assertNull(decide(Band.SEVERE, Set.of("LEASH_WARD"), List.of(o("CRIB_NAP"), o("TRAP_USE")), 0, null, 1).pick());
        assertNull(decide(Band.SEVERE, Set.of("TRAP_USE"), List.of(o("CRIB_NAP"), o("LEASH_WARD")), 0, null, 1).pick());
    }

    @Test
    public void higherPerKindLimitLetsTwoWearsRun() {
        List<Option> opts = List.of(o("BINDING_LEGGINGS"), o("DIAPER_PUNISHMENT"));
        assertNull(decide(Band.SEVERE, Set.of("BINDING_LEGGINGS"), opts, 0, null, 1).pick());
        assertEquals("DIAPER_PUNISHMENT", decide(Band.SEVERE, Set.of("BINDING_LEGGINGS"), opts, 0, null, 2).pick());
    }

    @Test
    public void prefersAKindNotRunningYet() {
        // A dose is running and the limit is 2: she still adds a wear or a placement first.
        List<Option> opts = List.of(o("FORCE_FEED_LAXATIVE"), o("HYPNOSIS_USE"), o("BINDING_LEGGINGS"));
        Decision d = decide(Band.SEVERE, Set.of("FORCE_FEED_LAXATIVE"), opts, 0, null, 2);
        assertEquals("BINDING_LEGGINGS", d.pick());
        // Once the other kinds cannot be added she extends the dose kind.
        List<Option> onlyDose = List.of(o("FORCE_FEED_LAXATIVE"), o("HYPNOSIS_USE"), o("BINDING_LEGGINGS", "already in binding leggings"));
        assertEquals("HYPNOSIS_USE", decide(Band.SEVERE, Set.of("FORCE_FEED_LAXATIVE"), onlyDose, 0, null, 2).pick());
    }

    @Test
    public void bandLimitsHowManyKindsRunTogether() {
        assertEquals(1, DisciplinePlan.maxKinds(Band.WARN));
        assertEquals(2, DisciplinePlan.maxKinds(Band.MODERATE));
        assertEquals(3, DisciplinePlan.maxKinds(Band.SERIOUS));
        assertEquals(4, DisciplinePlan.maxKinds(Band.SEVERE));
        assertEquals(4, DisciplinePlan.maxKinds(Band.FLOOR));
        List<Option> opts = List.of(o("FORCE_FEED_LAXATIVE"), o("CRIB_NAP"));
    }

    @Test
    public void mildBandAddsNothingOnTopOfARunningKindOfAnother() {
        List<Option> opts = List.of(o("CRIB_NAP"));
        assertNull(decide(Band.WARN, Set.of("HYPNOSIS_USE"), opts, 0, null, 1).pick(), "one kind at a time at the mildest band");
        assertEquals("CRIB_NAP", decide(Band.MODERATE, Set.of("HYPNOSIS_USE"), opts, 0, null, 1).pick());
    }

    @Test
    public void persistentOnesAreHeldBackAtTheMildestBand() {
        Decision d = decide(Band.WARN, Set.of(), List.of(o("LEASH_WARD"), o("BINDING_LEGGINGS"), o("HYPNOSIS_USE")), 0, null, 1);
        assertEquals("HYPNOSIS_USE", d.pick());
    }

    @Test
    public void variesWhatSheDoes() {
        List<Option> opts = List.of(o("HYPNOSIS_USE"), o("BINDING_LEGGINGS"));
        // Both are fresh kinds; the one used last time is left out so she does not repeat it.
        assertEquals("BINDING_LEGGINGS", decide(Band.SEVERE, Set.of(), opts, 0, "HYPNOSIS_USE", 1).pick());
        assertEquals("HYPNOSIS_USE", decide(Band.SEVERE, Set.of(), opts, 0, "BINDING_LEGGINGS", 1).pick());
        // With only one possible she still does it.
        assertEquals("HYPNOSIS_USE", decide(Band.SEVERE, Set.of(), List.of(o("HYPNOSIS_USE")), 0, "HYPNOSIS_USE", 1).pick());
        assertNotEquals(decide(Band.SEVERE, Set.of(), allPossible(), 0, "FORCE_FEED_LAXATIVE", 1).pick(), "FORCE_FEED_LAXATIVE");
    }

    @Test
    public void randomIndexIsClamped() {
        Decision d = decide(Band.SEVERE, Set.of(), List.of(o("BINDING_LEGGINGS"), o("HYPNOSIS_USE")), 99, null, 1);
        assertEquals("HYPNOSIS_USE", d.pick());
    }

    @Test
    public void nothingPossibleSaysWhyWithStableText() {
        List<Option> opts = List.of(o("LEASH_WARD", "already leashed"), o("BINDING_LEGGINGS", "cooling down"),
                o("HYPNOSIS_USE", "not allowed for STRICT"));
        Decision a = DisciplinePlan.decide(Band.FLOOR, false, false, Set.of(), opts, n -> 0, null, 1);
        Decision b = DisciplinePlan.decide(Band.FLOOR, false, false, Set.of(), opts, n -> 0, null, 1);
        assertNull(a.pick());
        assertTrue(a.why().contains("LEASH_WARD (already leashed)"));
        assertTrue(a.why().contains("HYPNOSIS_USE (not allowed for STRICT)"));
        assertEquals(a.why(), b.why(), "the same state gives the same text, so it is logged once");
    }

    @Test
    public void praiseAndPacingHoldHerBackWithoutBlame() {
        List<Option> opts = List.of(o("LEASH_WARD"));
        assertNull(DisciplinePlan.decide(Band.FLOOR, true, false, Set.of(), opts, n -> 0, null, 1).pick());
        assertNull(DisciplinePlan.decide(Band.FLOOR, false, true, Set.of(), opts, n -> 0, null, 1).pick());
    }

    // ---- the rest after a punishment ended ----

    private static List<Option> rested(Long leashEnded, long now, int rest) {
        return DisciplinePlan.applyRest(allPossible(), a -> "LEASH_WARD".equals(a) ? leashEnded : null, now, rest);
    }

    @Test
    public void justEndedKindIsNotChosen() {
        long now = 1_000_000_000L;
        List<Option> opts = rested(now - 2_000L, now, 5);    // freed 2 seconds ago
        assertEquals("resting 5 min", opts.get(0).blocked());
        for (int i = 0; i < ALL.size(); i++) {
            Decision d = decide(Band.FLOOR, Set.of(), opts, i, null, 1);
            assertNotEquals("LEASH_WARD", d.pick());
        }
    }

    @Test
    public void chosenAgainAfterTheRest() {
        long now = 1_000_000_000L;
        List<Option> opts = rested(now - 5 * 60_000L, now, 5);
        assertNull(opts.get(0).blocked());
        assertEquals("LEASH_WARD", decide(Band.FLOOR, Set.of(), List.of(opts.get(0)), 0, null, 1).pick());
    }

    @Test
    public void otherKindsAreUnaffectedAndNothingElseMeansWaiting() {
        long now = 1_000_000_000L;
        List<Option> opts = rested(now - 1_000L, now, 10);
        for (int i = 1; i < opts.size(); i++) assertNull(opts.get(i).blocked(), opts.get(i).action());
        Decision only = decide(Band.FLOOR, Set.of(), List.of(opts.get(0)), 0, null, 1);
        assertNull(only.pick());
        assertTrue(only.why().contains("LEASH_WARD (resting 10 min)"), only.why());
    }

    @Test
    public void restDoesNotHideAnotherReasonAndSkipsDoses() {
        long now = 1_000_000_000L;
        List<Option> in = List.of(o("LEASH_WARD", "already leashed"), o("FORCE_FEED_LAXATIVE"));
        List<Option> out = DisciplinePlan.applyRest(in, a -> now - 1000L, now, 10);
        assertEquals("already leashed", out.get(0).blocked());
        assertNull(out.get(1).blocked(), "doses have their own re-dose rule");
    }

    @Test
    public void restMinutesAreScaledByBandButNeverUnderFive() {
        assertEquals(10, DisciplinePlan.restMinutes(Band.WARN, 10, 5, 3, 2, 1));
        assertEquals(6, DisciplinePlan.restMinutes(Band.MODERATE, 10, 5, 3, 2, 1));
        assertEquals(5, DisciplinePlan.restMinutes(Band.SERIOUS, 10, 5, 3, 2, 1));
        assertEquals(5, DisciplinePlan.restMinutes(Band.FLOOR, 10, 5, 3, 2, 1));
        assertEquals(3, DisciplinePlan.restMinutes(Band.FLOOR, 3, 5, 3, 2, 1), "a base under 5 is kept");
        assertEquals(0, DisciplinePlan.restMinutes(Band.FLOOR, 0, 5, 3, 2, 1), "0 switches it off");
        assertNull(DisciplinePlan.restBlocker(1L, 2L, 0));
    }

    @Test
    public void restRoundsMinutesUp() {
        long now = 10_000_000L;
        assertEquals("resting 1 min", DisciplinePlan.restBlocker(now - 4 * 60_000L - 1000L, now, 5));
        assertEquals("resting 5 min", DisciplinePlan.restBlocker(now, now, 5));
    }

    @Test
    public void lockingPantsStackOnTheDiaperLockAsTheirOwnKind() {
        List<Option> opts = List.of(o("BINDING_LEGGINGS", "already in effect"), o("LOCKING_PANTS"));
        Decision d = decide(Band.SERIOUS, Set.of("BINDING_LEGGINGS"), opts, 0, null, 1);
        assertEquals("LOCKING_PANTS", d.pick(), "the pants are not held back by the one-wear limit");
    }

    @Test
    public void lockingPantsAreNotPutOnTopOfThemselvesOrAtTheMildestBand() {
        List<Option> opts = List.of(o("LOCKING_PANTS"));
        assertNull(decide(Band.SERIOUS, Set.of("LOCKING_PANTS"), opts, 0, null, 1).pick());
        assertNull(decide(Band.WARN, Set.of(), opts, 0, null, 1).pick(), "a persistent punishment is held back at the mildest band");
    }
}
