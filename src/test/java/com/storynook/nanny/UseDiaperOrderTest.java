package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.storynook.nanny.UseDiaperOrder.Body;
import com.storynook.nanny.UseDiaperOrder.ClearReason;
import com.storynook.nanny.UseDiaperOrder.Need;
import com.storynook.nanny.UseDiaperOrder.Outcome;
import com.storynook.nanny.UseDiaperOrder.Result;
import com.storynook.nanny.UseDiaperOrder.Told;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class UseDiaperOrderTest {

    static final long MIN = 60_000L;
    static final String K = "nanny:little";
    UseDiaperOrder o;

    /** Diaper (type 2) with the given wetness and fullness, bladder and bowels. */
    static Body body(double wet, double full, double bladder, double bowels) {
        return new Body(wet, full, bladder, bowels, 2);
    }

    @BeforeEach
    void setUp() {
        o = new UseDiaperOrder(UseDiaperOrder.Settings.DEFAULTS);
    }

    @Test
    void needWordsAreSorted() {
        assertEquals(Need.PEE, UseDiaperOrder.needOf("I have to pee"));
        assertEquals(Need.PEE, UseDiaperOrder.needOf("I need to go pee pee"));
        assertEquals(Need.POOP, UseDiaperOrder.needOf("I have to poop!"));
        assertEquals(Need.EITHER, UseDiaperOrder.needOf("I need to pee and poop"));
        assertEquals(Need.EITHER, UseDiaperOrder.needOf("can I use the potty"));
        assertEquals(Need.EITHER, UseDiaperOrder.needOf("I need the toilet"));
        assertEquals(Need.EITHER, UseDiaperOrder.needOf(null));
    }

    @Test
    void setStoresBaselineAndTime() {
        assertEquals(Told.SET, o.told(K, Need.PEE, body(20, 10, 50, 0), 1000));
        UseDiaperOrder.Order x = o.get(K);
        assertEquals(Need.PEE, x.need());
        assertEquals(20, x.baseWet());
        assertEquals(10, x.baseFull());
        assertEquals(1000, x.setAtMs());
        assertEquals(0, x.scolds());
    }

    @Test
    void pottyTalkCheckSecondsLaterIsTooYoung() {
        o.told(K, Need.PEE, body(0, 0, 50, 0), 0);
        Result r = o.evaluate(K, body(0, 0, 50, 0), true, 10_000);
        assertEquals(Outcome.STANDS, r.outcome());
        assertNotNull(o.get(K));
    }

    @Test
    void obeyedPeeClearsSilentlyAtACheck() {
        o.told(K, Need.PEE, body(0, 0, 50, 0), 0);
        Result r = o.evaluate(K, body(30, 0, 0, 0), true, 4 * MIN);
        assertEquals(Outcome.CLEARED, r.outcome());
        assertEquals(ClearReason.OBEYED, r.reason());
        assertNull(o.get(K));
    }

    @Test
    void sameWhenTheyWereTooYoungToJudge() {
        o.told(K, Need.PEE, body(0, 0, 50, 0), 0);
        assertEquals(ClearReason.OBEYED, o.evaluate(K, body(5, 0, 0, 0), true, 5_000).reason());
    }

    @Test
    void saidPeeButOnlyMessedStillStands() {
        o.told(K, Need.PEE, body(10, 0, 50, 50), 0);
        Result r = o.evaluate(K, body(10, 40, 50, 0), false, 1 * MIN);
        assertEquals(Outcome.STANDS, r.outcome());
        assertNotNull(o.get(K));
        // and an accident of the other kind leaves it standing too
        assertEquals(Outcome.STANDS, o.onAccident(K, false, body(10, 40, 50, 0), 2 * MIN).outcome());
        assertNotNull(o.get(K));
        // judged later: the pee was held
        assertEquals(Outcome.SCOLD, o.evaluate(K, body(10, 40, 60, 0), true, 4 * MIN).outcome());
    }

    @Test
    void eitherIsClearedByEitherStat() {
        o.told(K, Need.EITHER, body(10, 10, 50, 50), 0);
        assertEquals(ClearReason.OBEYED, o.evaluate(K, body(10, 30, 50, 0), true, 4 * MIN).reason());
        o.told(K, Need.EITHER, body(10, 10, 50, 50), 0);
        assertEquals(ClearReason.OBEYED, o.evaluate(K, body(25, 10, 0, 50), true, 4 * MIN).reason());
    }

    @Test
    void poopOrderIsNotClearedByWetness() {
        o.told(K, Need.POOP, body(10, 10, 50, 50), 0);
        assertEquals(Outcome.SCOLD, o.evaluate(K, body(60, 10, 0, 50), true, 4 * MIN).outcome());
    }

    @Test
    void accidentOfTheMatchingKindClearsEvenIfNumbersDidNotShowIt() {
        o.told(K, Need.PEE, body(100, 0, 50, 0), 0);
        Result r = o.onAccident(K, true, body(100, 0, 0, 0), 1 * MIN);
        assertEquals(ClearReason.OBEYED, r.reason());
        assertNull(o.get(K));
    }

    @Test
    void anyAccidentClearsEither() {
        o.told(K, Need.EITHER, body(0, 0, 50, 50), 0);
        assertEquals(ClearReason.OBEYED, o.onAccident(K, false, body(0, 20, 50, 0), 1 * MIN).reason());
    }

    @Test
    void beingChangedClearsWithoutBlame() {
        o.told(K, Need.PEE, body(40, 20, 50, 0), 0);
        // changed: both stats reset to 0 (below the baseline)
        Result r = o.evaluate(K, body(0, 0, 50, 0), true, 4 * MIN);
        assertEquals(Outcome.CLEARED, r.outcome());
        assertEquals(ClearReason.CHANGED, r.reason());
    }

    @Test
    void anotherUnderwearTypeClears() {
        o.told(K, Need.PEE, body(0, 0, 50, 0), 0);
        assertEquals(ClearReason.NO_DIAPER, o.evaluate(K, new Body(0, 0, 50, 0, 0), true, 4 * MIN).reason());
        o.told(K, Need.PEE, body(0, 0, 50, 0), 0);
        assertEquals(ClearReason.NO_DIAPER, o.evaluate(K, new Body(0, 0, 50, 0, 3), true, 4 * MIN).reason());
    }

    @Test
    void ownersCase_letOutThenToiletThenCheck_noBlame() {
        o.told(K, Need.PEE, body(0, 0, 60, 0), 0);
        // she lets them out of pants / grants the toilet and they use it: the toilet hook ends the order
        assertTrue(o.clear(K));
        // later check: nothing stands, nothing is judged
        Result r = o.evaluate(K, body(0, 0, 0, 0), true, 10 * MIN);
        assertEquals(Outcome.NO_ORDER, r.outcome());
    }

    @Test
    void toiletUsedAgainstHerNoLeavesNothingToJudge() {
        o.told(K, Need.EITHER, body(0, 0, 60, 60), 0);
        assertEquals(1, o.clearLittle("little"));
        assertEquals(Outcome.NO_ORDER, o.evaluate(K, body(0, 0, 0, 0), true, 10 * MIN).outcome());
        assertEquals(0, o.clearLittle("little"));
    }

    @Test
    void emptyBladderIsNoBlame() {
        o.told(K, Need.PEE, body(0, 0, 50, 0), 0);
        assertEquals(Outcome.STANDS, o.evaluate(K, body(0, 0, 10, 0), true, 4 * MIN).outcome());   // 10 is not above 10
        assertEquals(Outcome.STANDS, o.evaluate(K, body(0, 0, 0, 80), true, 4 * MIN).outcome());   // bowels do not count for pee
        assertNotNull(o.get(K));
        assertEquals(Outcome.SCOLD, o.evaluate(K, body(0, 0, 11, 0), true, 4 * MIN).outcome());
    }

    @Test
    void diaperAlreadyAtTheLimitCannotShowAnythingSoNoBlame() {
        o.told(K, Need.PEE, body(100, 0, 50, 0), 0);
        assertEquals(Outcome.STANDS, o.evaluate(K, body(100, 0, 50, 0), true, 4 * MIN).outcome());
    }

    @Test
    void notARealLookIsNeverJudged() {
        o.told(K, Need.PEE, body(0, 0, 50, 0), 0);
        assertEquals(Outcome.STANDS, o.evaluate(K, body(0, 0, 50, 0), false, 4 * MIN).outcome());
    }

    @Test
    void scoldThenRescoldOnlyAfterTheRepeatGap() {
        o.told(K, Need.PEE, body(0, 0, 50, 0), 0);
        Result a = o.evaluate(K, body(0, 0, 50, 0), true, 3 * MIN);
        assertEquals(Outcome.SCOLD, a.outcome());
        assertEquals(3, a.minutesAgo());
        assertEquals(1, a.scolds());
        assertFalse(a.cleared());
        // another check a minute later and at 7 minutes: still inside the repeat gap (until 3 + 5 = 8)
        assertEquals(Outcome.STANDS, o.evaluate(K, body(0, 0, 50, 0), true, 4 * MIN).outcome());
        assertEquals(Outcome.STANDS, o.evaluate(K, body(0, 0, 50, 0), true, 8 * MIN - 1).outcome());
        Result b = o.evaluate(K, body(0, 0, 50, 0), true, 8 * MIN);
        assertEquals(Outcome.SCOLD, b.outcome());
        assertEquals(2, b.scolds());
    }

    @Test
    void clearedAfterTheMaximumNumberOfScoldings() {
        o.told(K, Need.PEE, body(0, 0, 50, 0), 0);
        o.evaluate(K, body(0, 0, 50, 0), true, 3 * MIN);
        Result b = o.evaluate(K, body(0, 0, 50, 0), true, 8 * MIN);
        assertEquals(Outcome.SCOLD, b.outcome());
        assertEquals(ClearReason.SCOLDED_OUT, b.reason());
        assertTrue(b.cleared());
        assertNull(o.get(K));
        assertEquals(Outcome.NO_ORDER, o.evaluate(K, body(0, 0, 50, 0), true, 20 * MIN).outcome());
    }

    @Test
    void expiresAfterTheMaximumAge() {
        o.told(K, Need.PEE, body(0, 0, 5, 0), 0);
        assertEquals(Outcome.STANDS, o.evaluate(K, body(0, 0, 5, 0), true, 14 * MIN).outcome());
        Result r = o.evaluate(K, body(0, 0, 50, 0), true, 15 * MIN);
        assertEquals(Outcome.CLEARED, r.outcome());
        assertEquals(ClearReason.EXPIRED, r.reason());
    }

    @Test
    void remindKeepsTheBaselineAndTheTime() {
        o.told(K, Need.PEE, body(10, 0, 50, 0), 0);
        assertEquals(Told.KEPT, o.told(K, Need.PEE, body(10, 0, 50, 0), 2 * MIN));
        assertEquals(0, o.get(K).setAtMs());
        // the grace period still runs from the first order
        assertEquals(Outcome.SCOLD, o.evaluate(K, body(10, 0, 50, 0), true, 3 * MIN).outcome());
    }

    @Test
    void aDifferentNeedWidensToEitherAndKeepsTheBaseline() {
        o.told(K, Need.PEE, body(10, 5, 50, 50), 0);
        assertEquals(Told.WIDENED, o.told(K, Need.POOP, body(10, 5, 50, 50), 1 * MIN));
        UseDiaperOrder.Order x = o.get(K);
        assertEquals(Need.EITHER, x.need());
        assertEquals(10, x.baseWet());
        assertEquals(0, x.setAtMs());
    }

    @Test
    void aStaleOrderIsReplacedByANewRequest() {
        o.told(K, Need.PEE, body(40, 0, 50, 0), 0);
        // changed in between: stats are lower now; a new request starts a new order with the new baseline
        assertEquals(Told.SET, o.told(K, Need.PEE, body(0, 0, 50, 0), 2 * MIN));
        assertEquals(2 * MIN, o.get(K).setAtMs());
        assertEquals(0, o.get(K).baseWet());
    }

    @Test
    void forgetNannyEndsHerOrders() {
        o.told("a:l1", Need.PEE, body(0, 0, 50, 0), 0);
        o.told("a:l2", Need.PEE, body(0, 0, 50, 0), 0);
        o.told("b:l1", Need.PEE, body(0, 0, 50, 0), 0);
        o.forgetNanny("a");
        assertEquals(1, o.size());
        assertEquals(1, o.clearLittle("l1"));
    }

    @Test
    void factsNameTheNeedAndNeverBlameWetting() {
        String pee = UseDiaperOrder.facts(Need.PEE, 4);
        assertTrue(pee.contains("4 minutes ago") && pee.contains("pee") && pee.contains("wetter"));
        assertTrue(UseDiaperOrder.facts(Need.POOP, 1).contains("poop"));
        assertTrue(UseDiaperOrder.facts(Need.EITHER, 0).contains("potty"));
        assertTrue(pee.contains("Never blame them for wetting or messing"));
    }
}
