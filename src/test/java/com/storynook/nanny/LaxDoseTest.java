package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.storynook.PlayerStatsManagement.LaxMath;
import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.nanny.DisciplineDispatcher.Band;
import com.storynook.nanny.LaxTalk.State;
import com.storynook.nanny.NannyData.MoodTier;
import com.storynook.nanny.PromptPlan.Sec;

public class LaxDoseTest {

    private static final long MIN = 60_000L;

    // ---- the real add-and-cap rule ----

    @Test
    public void aDoseAddsTimeAndStopsAtTheCap() {
        assertEquals(30, LaxMath.add(0, LaxMath.DOSE_ITEM));
        assertEquals(60, LaxMath.add(30, LaxMath.DOSE_ITEM));
        assertEquals(1000, LaxMath.add(990, LaxMath.DOSE_ITEM, LaxMath.OLD_CAP), "never beyond the cap");
        assertEquals(1000, LaxMath.add(1000, LaxMath.DOSE_ITEM, LaxMath.OLD_CAP));
        assertEquals(0, LaxMath.headroom(1000, LaxMath.OLD_CAP));
        assertEquals(970, LaxMath.headroom(30, LaxMath.OLD_CAP));
        assertEquals(2000 * 1000L, LaxMath.remainingMs(0, 1000), "1000 units are 2000 seconds");
    }

    @Test
    public void thePlayersStatsUseTheSameRule() {
        PlayerStats st = new PlayerStats();
        for (int i = 0; i < 40; i++) st.increaseLaxEffectDuration(LaxMath.DOSE_ITEM);
        assertEquals(LaxMath.capUnits(), st.getLaxEffectDuration(), "40 doses cap at the configured cap, not 1200");
        assertEquals(30 * 30, LaxMath.capUnits(), "the default is 30 minutes (30 units a minute)");
        st.setLaxEffectDuration(30);
        st.increaseLaxEffectDuration(LaxMath.DOSE_POISON);
        assertEquals(LaxMath.add(30, LaxMath.DOSE_POISON), st.getLaxEffectDuration());
    }

    @Test
    public void expectedEndIsTheDelayPlusTheTimeItWorks() {
        long now = 1_000_000L;
        assertEquals(now + (150 + 30) * 2000L, LaxMath.endMs(now, 150, 30));
        assertEquals(now + 60_000L, LaxMath.endMs(now, 0, 30));
    }

    // ---- the record ----

    @Test
    public void secondDoseStacksAndExtendsTheExpectedEnd() {
        LaxRecord r = new LaxRecord();
        long t0 = 10 * MIN;
        r.dose(t0, LaxRecord.Why.PUNISHMENT, 150, LaxMath.add(0, LaxMath.DOSE_ITEM));          // first: delay 150, 30 units
        assertEquals(1, r.doseCount());
        assertEquals(LaxMath.endMs(t0, 150, 30), r.expectedEndMs());
        long t1 = t0 + 5 * MIN;
        r.dose(t1, LaxRecord.Why.PUNISHMENT, 0, LaxMath.add(30, LaxMath.DOSE_ITEM));            // second, effect working: 60 units
        assertEquals(2, r.doseCount());
        assertEquals(t1 + 120_000L, r.expectedEndMs(), "60 units = 2 minutes more");
        assertEquals(5, r.minutesSinceFirst(t1) );
        assertEquals(0, r.minutesSinceLast(t1));
        assertTrue(r.active());
    }

    @Test
    public void recordIsCappedAndAnEndedRunStartsAfresh() {
        LaxRecord r = new LaxRecord();
        for (int i = 0; i < 25; i++) r.dose(1000L + i, LaxRecord.Why.CARE, 0, 30);
        assertEquals(LaxRecord.MAX_DOSES, r.doseCount());
        assertEquals(1000L + 15, r.firstDoseMs(), "the oldest are dropped");
        r.end(5000L);
        assertFalse(r.active());
        assertTrue(r.justEnded(5000L + MIN));
        assertFalse(r.justEnded(5000L + LaxRecord.ENDED_KEEP_MS + 1));
        assertTrue(r.stale(5000L + LaxRecord.ENDED_KEEP_MS + 1));
        r.dose(9000L, LaxRecord.Why.PUNISHMENT, 100, 30);
        assertEquals(1, r.doseCount(), "a new run starts counting from one");
        assertTrue(r.active());
    }

    @Test
    public void recordSurvivesTheYamlForm() {
        LaxRecord r = new LaxRecord();
        r.dose(100L, LaxRecord.Why.CARE, 10, 30);
        r.dose(900L, LaxRecord.Why.PUNISHMENT, 0, 60);
        java.util.Map<String, Object> m = r.toMap();
        LaxRecord back = LaxRecord.fromValues((List<?>) m.get("doses"), (String) m.get("why"),
                ((Number) m.get("end")).longValue(), ((Number) m.get("ended")).longValue());
        assertEquals(2, back.doseCount());
        assertEquals(LaxRecord.Why.PUNISHMENT, back.why());
        assertEquals(r.expectedEndMs(), back.expectedEndMs());
        assertEquals(900L, back.lastDoseMs());
        assertEquals(0, LaxRecord.fromValues(null, "nonsense", 0, 0).doseCount());
        assertEquals(LaxRecord.Why.PUNISHMENT, LaxRecord.fromValues(null, "nonsense", 0, 0).why());
    }

    // ---- the re-dose rule: gap and cap ----

    @Test
    public void reDoseNeedsTheGapAndRoomBeforeTheCap() {
        long now = 100 * MIN;
        long gap = LaxDosePlan.gapMs(LaxDosePlan.DEFAULT_GAP_MINUTES);
        assertEquals(4 * MIN, gap);
        assertNotNull(LaxDosePlan.redoseBlocker(now, now - 3 * MIN, gap, 100), "3 minutes is too soon");
        assertNull(LaxDosePlan.redoseBlocker(now, now - 4 * MIN, gap, 100), "4 minutes is enough");
        assertNull(LaxDosePlan.redoseBlocker(now, 0L, gap, 100), "never dosed: no gap");
        int cap = LaxMath.capUnits();
        assertNull(LaxDosePlan.redoseBlocker(now, 0L, gap, cap - 30), "room for exactly one more dose");
        assertNotNull(LaxDosePlan.redoseBlocker(now, 0L, gap, cap - 29), "a dose would go beyond the cap");
        assertNotNull(LaxDosePlan.redoseBlocker(now, 0L, gap, cap));
        assertEquals(0L, LaxDosePlan.gapMs(-3));
    }

    @Test
    public void onlyTheWorseBandsCallForAnotherDose() {
        assertFalse(LaxDosePlan.bandCalls(Band.NONE));
        assertFalse(LaxDosePlan.bandCalls(Band.WARN));
        assertFalse(LaxDosePlan.bandCalls(Band.MODERATE));
        assertTrue(LaxDosePlan.bandCalls(Band.SERIOUS));
        assertTrue(LaxDosePlan.bandCalls(Band.FLOOR));
    }

    private static DisciplinePlan.Decision decide(Band b, List<String> running, java.util.Set<String> redose, int per) {
        List<DisciplinePlan.Option> opts = List.of(new DisciplinePlan.Option("FORCE_FEED_LAXATIVE", null));
        return DisciplinePlan.decide(b, false, false, running, opts, n -> 0, null, per, redose);
    }

    @Test
    public void theLaxativeIsTheOnePunishmentThatMayBeDoubled() {
        List<String> running = List.of("FORCE_FEED_LAXATIVE");
        assertNull(decide(Band.SERIOUS, running, java.util.Set.of(), 1).pick(), "any other punishment is never doubled");
        assertEquals("already in effect",
                DisciplinePlan.stackBlocker(running, "FORCE_FEED_LAXATIVE"));
        assertEquals("FORCE_FEED_LAXATIVE", decide(Band.SERIOUS, running, java.util.Set.of("FORCE_FEED_LAXATIVE"), 1).pick());
        // nothing else changed: with the laxative not running it is an ordinary new punishment
        assertEquals("FORCE_FEED_LAXATIVE", decide(Band.SERIOUS, List.of(), java.util.Set.of("FORCE_FEED_LAXATIVE"), 1).pick());
    }

    @Test
    public void aReDoseIsOnlyChosenWhenNothingNewCanBeStarted() {
        List<DisciplinePlan.Option> opts = List.of(new DisciplinePlan.Option("FORCE_FEED_LAXATIVE", null),
                new DisciplinePlan.Option("LEASH_WARD", null));
        DisciplinePlan.Decision d = DisciplinePlan.decide(Band.SERIOUS, false, false, List.of("FORCE_FEED_LAXATIVE"), opts,
                n -> 0, null, 1, java.util.Set.of("FORCE_FEED_LAXATIVE"));
        assertEquals("LEASH_WARD", d.pick(), "a new kind of punishment comes first");
        List<DisciplinePlan.Option> blocked = List.of(new DisciplinePlan.Option("FORCE_FEED_LAXATIVE", "too soon after her last dose"));
        assertNull(DisciplinePlan.decide(Band.SERIOUS, false, false, List.of("FORCE_FEED_LAXATIVE"), blocked,
                n -> 0, null, 1, java.util.Set.of("FORCE_FEED_LAXATIVE")).pick(), "the gap and the cap still block it");
    }

    // ---- talking about it ----

    @Test
    public void stateFollowsWhatTheStatsReallyShow() {
        long now = 50 * MIN;
        LaxRecord r = new LaxRecord();
        assertEquals(State.NONE, LaxTalk.stateOf(null, now, 0, 0));
        r.dose(now - MIN, LaxRecord.Why.PUNISHMENT, 100, 30);
        assertEquals(State.PENDING, LaxTalk.stateOf(r, now, 100, 30));
        assertEquals(State.WORKING, LaxTalk.stateOf(r, now, 0, 20));
        assertEquals(State.ENDED, LaxTalk.stateOf(r, now, 0, 0), "she believes it runs but it is gone");
        r.end(now);
        assertEquals(State.ENDED, LaxTalk.stateOf(r, now + MIN, 0, 0));
        assertEquals(State.NONE, LaxTalk.stateOf(r, now + 11 * MIN, 0, 0));
    }

    @Test
    public void aSecretDoseIsToldBySweetAndCaringOnlyAndAskedAboutByTheOthers() {
        assertTrue(LaxTalk.mayMention(MoodTier.SWEET, State.PENDING, false));
        assertTrue(LaxTalk.mayMention(MoodTier.CARING, State.PENDING, false));
        assertTrue(LaxTalk.mayMention(MoodTier.CUSTOM, State.PENDING, false));
        assertFalse(LaxTalk.mayMention(MoodTier.STRICT, State.PENDING, false), "quiet until it works");
        assertFalse(LaxTalk.mayMention(MoodTier.WARDEN, State.PENDING, false));
        assertTrue(LaxTalk.mayMention(MoodTier.STRICT, State.PENDING, true), "unless asked");
        assertTrue(LaxTalk.mayMention(MoodTier.WARDEN, State.WORKING, false), "once it works she may");
        assertTrue(LaxTalk.mayMention(MoodTier.WARDEN, State.ENDED, false));
        assertFalse(LaxTalk.mayMention(MoodTier.SWEET, State.NONE, true));
    }

    @Test
    public void theCuesAreTheLittlesWordsAnAccidentAChangeOrAPottyRequest() {
        assertTrue(LaxTalk.asks("my tummy hurts"));
        assertTrue(LaxTalk.asks("what did you give me?"));
        assertTrue(LaxTalk.asks("is this a laxative"));
        assertTrue(LaxTalk.asks("I have cramps"));
        assertTrue(LaxTalk.asks("need to poop"));
        assertFalse(LaxTalk.asks("can I have a snack"));
        assertTrue(LaxTalk.eventCue("accident_reaction"));
        assertTrue(LaxTalk.eventCue("changed_ward"));
        assertTrue(LaxTalk.eventCue("toilet_reaction_encouraging"));
        assertFalse(LaxTalk.eventCue("idle_ambient"));
        assertFalse(LaxTalk.eventCue(null));
        assertTrue(LaxTalk.speak(MoodTier.CARING, State.WORKING, false, "accident_reaction", false));
        assertTrue(LaxTalk.speak(MoodTier.CARING, State.WORKING, false, null, true), "a potty request");
        assertFalse(LaxTalk.speak(MoodTier.CARING, State.WORKING, false, "idle_ambient", false), "no cue, no mention");
        assertFalse(LaxTalk.speak(MoodTier.WARDEN, State.PENDING, false, "accident_reaction", false), "a secret stays secret on an event");
        assertEquals("lax_working", LaxTalk.category(State.WORKING));
        assertNull(LaxTalk.category(State.NONE));
    }

    private static PromptFacts facts(String message, MoodTier mood, State s) {
        PromptFacts f = new PromptFacts();
        f.message = message;
        f.mood = mood;
        f.laxState = s;
        f.laxDoses = 2;
        f.laxMinutesAgo = 3;
        f.laxMinutesLeft = 5;
        f.laxPunishment = true;
        return f;
    }

    @Test
    public void thePromptSectionIsThereOnlyOnACueAndOnlyWhileThereIsADose() {
        PromptFacts asked = facts("my tummy hurts so much", MoodTier.CARING, State.WORKING);
        assertTrue(PromptPlan.relevant(asked).contains(Sec.LAX));
        assertFalse(PromptPlan.relevant(facts("hello there", MoodTier.CARING, State.WORKING)).contains(Sec.LAX), "no cue");
        assertFalse(PromptPlan.relevant(facts("my tummy hurts", MoodTier.CARING, State.NONE)).contains(Sec.LAX), "no dose");

        PromptFacts accident = facts("*event: accident_reaction - react briefly in character*", MoodTier.STRICT, State.WORKING);
        accident.synthetic = true;
        accident.eventCategory = "accident_reaction";
        assertTrue(PromptPlan.relevant(accident).contains(Sec.LAX));
        PromptFacts change = facts("*event: changed_ward*", MoodTier.STRICT, State.ENDED);
        change.synthetic = true;
        change.eventCategory = "changed_ward";
        assertTrue(PromptPlan.relevant(change).contains(Sec.LAX));

        PromptFacts potty = facts("can I go potty", MoodTier.CARING, State.WORKING);
        potty.pottyDecision = "You decide yes.";
        assertTrue(PromptPlan.relevant(potty).contains(Sec.LAX));

        PromptFacts secret = facts("can I go potty", MoodTier.WARDEN, State.PENDING);
        secret.pottyDecision = "You decide no.";
        assertFalse(PromptPlan.relevant(secret).contains(Sec.LAX), "a Warden keeps a secret dose quiet");
        PromptFacts secretAsked = facts("what did you give me", MoodTier.WARDEN, State.PENDING);
        assertTrue(PromptPlan.relevant(secretAsked).contains(Sec.LAX), "until they ask");
    }

    @Test
    public void theSectionSaysHowLongAgoWhichDoseAndHowLongItWorks() {
        String t = PromptText.render(Sec.LAX, facts("my tummy hurts", MoodTier.STRICT, State.WORKING));
        assertTrue(t.contains("3 minutes ago"), t);
        assertTrue(t.contains("(dose 2)"), t);
        assertTrue(t.contains("about 5 minutes more"), t);
        assertTrue(t.length() < 320, "short");
        PromptFacts one = facts("tummy", MoodTier.CARING, State.PENDING);
        one.laxDoses = 1;
        one.laxMinutesAgo = 0;
        one.laxMinutesLeft = 1;
        String p = PromptText.render(Sec.LAX, one);
        assertTrue(p.contains("less than a minute ago"), p);
        assertTrue(p.contains("has not started to work yet"), p);
        assertFalse(p.contains("dose 1"), p);
        assertTrue(PromptText.render(Sec.LAX, facts("x", MoodTier.CARING, State.ENDED)).contains("worn off"));
        assertEquals("", PromptText.render(Sec.LAX, facts("x", MoodTier.CARING, State.NONE)));
    }

    @Test
    public void theSectionIsKeptNearThePunishmentSection() {
        assertTrue(Math.abs(Sec.LAX.priority - Sec.PUNISH.priority) <= 3);
        assertEquals(PromptPlan.Tier.SOMETIMES, Sec.LAX.tier);
    }

    // ---- the configurable caps ----

    @Test
    public void theCapCanBeSetAndNeverGoesBelowOneMinute() {
        try {
            LaxMath.setCapMinutes(5);
            assertEquals(150, LaxMath.capUnits());
            assertEquals(150, LaxMath.add(140, LaxMath.DOSE_ITEM));
            LaxMath.setCapMinutes(0);
            assertEquals(30, LaxMath.capUnits(), "a mistyped 0 still allows one dose");
            LaxMath.setCapMinutes(33);
            assertEquals(990, LaxMath.capUnits());
        } finally {
            LaxMath.setCapMinutes(LaxMath.DEFAULT_MAX_MINUTES);
        }
    }

    @Test
    public void herCapIsLowerAndNeverAboveTheOverallCap() {
        assertEquals(600, LaxDosePlan.herCapUnits(LaxMath.DEFAULT_NANNY_MAX_MINUTES), "20 minutes");
        assertEquals(LaxMath.capUnits(), LaxDosePlan.herCapUnits(60), "capped by the overall cap");
        int her = LaxDosePlan.herCapUnits(10);
        assertNull(LaxDosePlan.doseBlocker(her - 30, her), "one more dose still fits");
        assertNotNull(LaxDosePlan.doseBlocker(her - 29, her), "one more dose would go past her cap");
        assertNotNull(LaxDosePlan.doseBlocker(400, her), "somebody else already stacked more than her cap");
        long now = 100 * MIN;
        assertNotNull(LaxDosePlan.redoseBlocker(now, 0L, 0L, her - 29, her), "she never re-doses past her cap");
        assertNull(LaxDosePlan.redoseBlocker(now, 0L, 0L, her - 30, her));
    }
}
