package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Random;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.storynook.nanny.DisciplineDispatcher.Band;
import com.storynook.nanny.NannyData.MoodTier;
import com.storynook.nanny.TriggerWeave.Context;

public class TriggerWeaveTest {

    private final UUID nanny = UUID.randomUUID();
    private final UUID little = UUID.randomUUID();
    private static final List<String> COW = List.of("cow");

    /** A random source that always rolls the same: every chance passes (0.0) or fails (0.99), the first word is picked. */
    private static final class Fixed extends Random {
        private final double roll;
        Fixed(double roll) { this.roll = roll; }
        @Override public double nextDouble() { return roll; }
        @Override public int nextInt(int bound) { return 0; }
    }

    private static Context ctx(MoodTier t, Band b, boolean punished, boolean asleep, int permission) {
        return new Context(t, b, punished, asleep, permission);
    }

    @Test
    public void restsAfterTheHypnosisThenAsksAndLeavesTheNextLineAlone() {
        TriggerWeave w = new TriggerWeave(new Random(1));
        long t0 = 1_000_000L;
        assertNull(w.due(nanny, little, COW, t0, 1.0), "never straight after the hypnosis");
        assertTrue(w.knows(nanny, little));
        assertNull(w.due(nanny, little, COW, t0 + TriggerWeave.REST_MIN_MS - 1, 1.0));
        long later = t0 + TriggerWeave.REST_MAX_MS;
        assertEquals("cow", w.due(nanny, little, COW, later, 1.0));
        assertNull(w.due(nanny, little, COW, later + 5, 1.0), "never in two lines in a row");
        assertEquals("cow", w.due(nanny, little, COW, later + 10, 1.0), "still wanted when the reply left it out");
        assertTrue(w.pending(nanny, little));
        w.used(nanny, little, later);
        assertFalse(w.pending(nanny, little));
        assertNull(w.due(nanny, little, COW, later + 20, 1.0), "the line after a use is left alone");
        assertNull(w.due(nanny, little, COW, later + TriggerWeave.REST_MIN_MS - 1, 1.0));
        assertEquals("cow", w.due(nanny, little, COW, later + TriggerWeave.REST_MAX_MS, 1.0));
    }

    @Test
    public void aReplyOnlySometimesCarriesTheWord() {
        TriggerWeave w = new TriggerWeave(new Random(7));
        w.due(nanny, little, COW, 0, 1.0);
        long now = TriggerWeave.REST_MAX_MS;
        assertNull(w.due(nanny, little, COW, now, 0.0), "no chance, no word");
        int chosen = 0;
        for (int i = 0; i < 4000; i++) {
            if (w.due(nanny, little, COW, now, TriggerWeave.CHANCE) != null) {
                chosen++;
                w.used(nanny, little, now);
            }
            now += TriggerWeave.REST_MAX_MS;
        }
        // every use is followed by one line left alone, so about one reply in ten of the eligible half
        assertTrue(chosen > 300 && chosen < 430, "about one eligible reply in ten, got " + chosen);
    }

    @Test
    public void nothingToSayMeansNothingDue() {
        TriggerWeave w = new TriggerWeave(new Random(2));
        assertNull(w.due(nanny, little, List.of(), 0, 1.0));
        assertFalse(w.knows(nanny, little));
        assertNull(w.due(nanny, little, List.of(":3/;3"), 0, 1.0));
        assertFalse(w.knows(nanny, little));
        assertNull(w.due(null, little, COW, 0, 1.0));
    }

    @Test
    public void picksAFormSheCanSay() {
        assertEquals("owo", TriggerWeave.sayable("owo/uwu/:3/;3"));
        assertEquals("Lax", TriggerWeave.sayable("Lax"));
        assertNull(TriggerWeave.sayable(":3"));
        assertNull(TriggerWeave.sayable(null));
    }

    @Test
    public void twoActiveWordsAlternate() {
        TriggerWeave w = new TriggerWeave(new Fixed(0.0));
        List<String> two = List.of("cow", "farm");
        long t = 0;
        w.due(nanny, little, two, t, Context.plain());
        t += TriggerWeave.REST_MAX_MS;
        String first = w.due(nanny, little, two, t, Context.plain());
        assertEquals("cow", first);
        w.used(nanny, little, t);
        t += 3 * TriggerWeave.REST_MAX_MS;
        w.due(nanny, little, two, t, Context.plain());      // the line left alone
        t += TriggerWeave.REST_MAX_MS;
        assertEquals("farm", w.due(nanny, little, two, t, Context.plain()), "not the same word twice in a row");
    }

    @Test
    public void notWhileTheLittleSleepsAndNothingIsLostByWaiting() {
        TriggerWeave w = new TriggerWeave(new Fixed(0.0));
        w.due(nanny, little, COW, 0, Context.plain());
        long t = TriggerWeave.REST_MAX_MS;
        assertNull(w.due(nanny, little, COW, t, ctx(MoodTier.CARING, Band.NONE, false, true, 2)), "asleep");
        assertTrue(w.knows(nanny, little), "she keeps her place");
        assertEquals("cow", w.due(nanny, little, COW, t + 1, Context.plain()), "awake again: the word is due at once");
    }

    @Test
    public void noOptInMeansNoWordAtAll() {
        TriggerWeave w = new TriggerWeave(new Fixed(0.0));
        assertNull(w.due(nanny, little, COW, 0, ctx(MoodTier.WARDEN, Band.FLOOR, true, false, 0)));
        assertFalse(w.knows(nanny, little), "not even tracked without the opt-in");
        assertNull(w.due(nanny, little, COW, TriggerWeave.REST_MAX_MS * 5, ctx(MoodTier.WARDEN, Band.FLOOR, true, false, 0)));
        // level 1 (caregivers only) and 2 (anyone) are both fine for her, as for applyHypnosis
        w.due(nanny, little, COW, 0, ctx(MoodTier.CARING, Band.NONE, false, false, 1));
        assertTrue(w.knows(nanny, little));
    }

    @Test
    public void stricterMoodsAndWorseBandsUseTheWordsMoreOften() {
        double calm = TriggerWeave.boost(MoodTier.CARING, Band.NONE);
        assertEquals(1.0, calm, 1e-9);
        assertTrue(TriggerWeave.boost(MoodTier.STRICT, Band.NONE) > calm);
        assertTrue(TriggerWeave.boost(MoodTier.WARDEN, Band.NONE) > TriggerWeave.boost(MoodTier.STRICT, Band.NONE));
        assertTrue(TriggerWeave.boost(MoodTier.CARING, Band.SEVERE) > TriggerWeave.boost(MoodTier.CARING, Band.MODERATE));
        assertEquals(TriggerWeave.CHANCE, TriggerWeave.chanceFor(Context.plain()), 1e-9);
        assertTrue(TriggerWeave.chanceFor(ctx(MoodTier.WARDEN, Band.SEVERE, false, false, 2)) > TriggerWeave.CHANCE);
        assertTrue(TriggerWeave.chanceFor(ctx(MoodTier.CARING, Band.NONE, true, false, 2)) > TriggerWeave.CHANCE);
        double worst = TriggerWeave.chanceFor(ctx(MoodTier.WARDEN, Band.FLOOR, true, false, 2));
        assertEquals(TriggerWeave.CHANCE_PUNISHED * TriggerWeave.boost(MoodTier.WARDEN, Band.FLOOR), worst, 1e-9);
        assertTrue(worst <= TriggerWeave.CHANCE_MAX, "never more than the cap");
    }

    @Test
    public void aWardenRestsForLessTime() {
        TriggerWeave calm = new TriggerWeave(new Fixed(0.0));
        TriggerWeave warden = new TriggerWeave(new Fixed(0.0));
        Context w = ctx(MoodTier.WARDEN, Band.FLOOR, false, false, 2);
        calm.due(nanny, little, COW, 0, Context.plain());
        warden.due(nanny, little, COW, 0, w);
        long t = TriggerWeave.REST_MIN_MS / 2;   // 90 s: a Warden at the floor is due, a Caring Nanny is not
        assertNull(calm.due(nanny, little, COW, t, Context.plain()));
        assertEquals("cow", warden.due(nanny, little, COW, t, w));
    }

    @Test
    public void aRequestNobodyHonouredIsDroppedAfterAWhile() {
        TriggerWeave w = new TriggerWeave(new Fixed(0.0));
        w.due(nanny, little, COW, 0, Context.plain());
        long t = TriggerWeave.REST_MAX_MS;
        assertEquals("cow", w.due(nanny, little, COW, t, Context.plain()));
        assertTrue(w.pending(nanny, little));
        assertNull(w.due(nanny, little, COW, t + 1, Context.plain()));
        assertNull(w.due(nanny, little, COW, t + TriggerWeave.PENDING_MAX_MS + 2, Context.plain()), "rests again instead of asking for ever");
        assertFalse(w.pending(nanny, little));
    }

    @Test
    public void aWordCountsOnlyWhenTheReplyReallyHoldsIt() {
        assertTrue(TriggerWeave.said("Look at that cow, little one.", "cow"));
        assertTrue(TriggerWeave.said("COW!", "cow"), "any case");
        assertTrue(TriggerWeave.said("A Cow.", "cow"));
        assertFalse(TriggerWeave.said("That is cowardly.", "cow"), "whole word only");
        assertFalse(TriggerWeave.said("Two cows.", "cow"));
        assertFalse(TriggerWeave.said("Nothing to see here.", "cow"));
        assertFalse(TriggerWeave.said(null, "cow"));
        assertTrue(TriggerWeave.said("I said uwu to it", "owo/uwu/:3"));
        assertTrue(TriggerWeave.said("Good tired little one", "tired"));
        assertNotEquals(TriggerWeave.said("cow farm", "farm"), TriggerWeave.said("cow barn", "farm"));
    }
}
