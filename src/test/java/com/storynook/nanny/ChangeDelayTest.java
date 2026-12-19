package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.storynook.nanny.ChangeDelay.Reason;
import com.storynook.nanny.ChangeDelay.Verdict;
import com.storynook.nanny.DisciplineDispatcher.Band;

public class ChangeDelayTest {

    private static final long MIN = 60_000L;

    @Test
    public void delayGrowsWithTheBandFromThreeToEightMinutes() {
        assertEquals(3, ChangeDelay.delayMinutes(Band.WARN, 3, 8));
        assertEquals(5, ChangeDelay.delayMinutes(Band.MODERATE, 3, 8));
        assertEquals(6, ChangeDelay.delayMinutes(Band.SERIOUS, 3, 8));
        assertEquals(8, ChangeDelay.delayMinutes(Band.SEVERE, 3, 8));
        assertEquals(8, ChangeDelay.delayMinutes(Band.FLOOR, 3, 8));
        assertEquals(0, ChangeDelay.delayMinutes(Band.FLOOR, 3, -2), "never negative");
    }

    @Test
    public void shePausesUntilTheDelayHasPassed() {
        Verdict v = ChangeDelay.decide(true, true, false, false, false, 1 * MIN, 3 * MIN);
        assertTrue(v.waiting());
        assertEquals(2 * MIN, v.remainingMs());
        assertFalse(ChangeDelay.decide(true, true, false, false, false, 3 * MIN, 3 * MIN).waiting());
        assertEquals(Reason.ELAPSED, ChangeDelay.decide(true, true, false, false, false, 4 * MIN, 3 * MIN).reason());
    }

    @Test
    public void releaseRules() {
        assertEquals(Reason.NOT_DELAYING, ChangeDelay.decide(false, true, false, false, false, 0, 3 * MIN).reason());
        assertEquals(Reason.NOT_STERN, ChangeDelay.decide(true, false, false, false, false, 0, 3 * MIN).reason(), "Sweet and Caring never delay");
        assertEquals(Reason.STUCK, ChangeDelay.decide(true, true, true, false, false, 0, 3 * MIN).reason(), "a hyper mess is the hold timer's");
        assertEquals(Reason.RASH, ChangeDelay.decide(true, true, false, true, false, 0, 3 * MIN).reason());
        assertTrue(ChangeDelay.decide(true, true, false, true, true, 0, 3 * MIN).waiting(), "unless the server allows the rash");
    }

    @Test
    public void remainingTimeInPlainWords() {
        assertEquals("under a minute", ChangeDelay.remainingWords(20_000));
        assertEquals("about 2 minutes", ChangeDelay.remainingWords(90_000));
        assertEquals("about 5 minutes", ChangeDelay.remainingWords(5 * MIN));
    }

    @Test
    public void trackerCountsFromTheFirstNeedAndResetsWhenNotNeeded() {
        ChangeDelay.Tracker t = new ChangeDelay.Tracker();
        UUID a = UUID.randomUUID();
        assertEquals(0, t.neededFor(a, true, 1000));
        assertEquals(500, t.neededFor(a, true, 1500));
        assertEquals(0, t.neededFor(a, false, 2000));
        assertEquals(0, t.neededFor(a, true, 3000), "a new need starts a new count");
    }

    @Test
    public void itIsItsOwnKindThatStacksWithTheOthers() {
        assertEquals(DisciplinePlan.Kind.DELAY, DisciplinePlan.kindOf(ChangeDelay.ACTION));
        java.util.List<DisciplinePlan.Option> opts = java.util.List.of(new DisciplinePlan.Option(ChangeDelay.ACTION, null));
        java.util.Set<String> running = java.util.Set.of("BINDING_LEGGINGS", "FORCE_FEED_LAXATIVE", "CRIB_NAP");
        assertEquals(ChangeDelay.ACTION, DisciplinePlan.decide(Band.SEVERE, false, false, running, opts, n -> 0, null, 1).pick());
        assertEquals(null, DisciplinePlan.decide(Band.SEVERE, false, false, java.util.Set.of(ChangeDelay.ACTION), opts, n -> 0, null, 1).pick(),
                "never doubled while it runs");
    }

    @Test
    public void awayFromHomeDoesNotChangeTheDelay() {
        // there is no home input any more: only the diaper stage and an attack matter
        assertEquals(8 * 60_000L, ChangeDelay.effectiveDelayMs(8 * 60_000L, false, Long.MAX_VALUE));
        assertEquals(8 * 60_000L, ChangeDelay.effectiveDelayMs(8 * 60_000L, true, Long.MAX_VALUE), "hyper mess alone does not shorten it");
    }

    @Test
    public void attackedInAHyperMessDiaperIsChangedPromptly() {
        assertEquals(0L, ChangeDelay.effectiveDelayMs(8 * 60_000L, true, 0));
        assertEquals(0L, ChangeDelay.effectiveDelayMs(8 * 60_000L, true, 10_000));
        assertEquals(8 * 60_000L, ChangeDelay.effectiveDelayMs(8 * 60_000L, true, 10_001), "hit more than 10 seconds ago");
        assertEquals(8 * 60_000L, ChangeDelay.effectiveDelayMs(8 * 60_000L, false, 1_000), "an ordinary diaper keeps the delay even under attack");
        assertTrue(ChangeDelay.dangerOverride(true, 5_000));
        assertFalse(ChangeDelay.dangerOverride(true, -1));
    }

    @Test
    public void hyperMessStageNeedsSaggingAndAWholeMessOrBeingStuck() {
        assertTrue(ChangeDelay.hyperMessStage(true, 100, false));
        assertFalse(ChangeDelay.hyperMessStage(true, 99.9, false));
        assertFalse(ChangeDelay.hyperMessStage(false, 250, false), "no sagging diaper: not the hyper-mess stage");
        assertTrue(ChangeDelay.hyperMessStage(false, 0, true), "stuck counts");
    }
}
