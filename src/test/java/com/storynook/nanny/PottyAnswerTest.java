package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;

import org.junit.jupiter.api.Test;

import com.storynook.nanny.DisciplineDispatcher.Band;
import com.storynook.nanny.NannyData.MoodTier;
import com.storynook.nanny.PottyAnswer.Answer;
import com.storynook.nanny.PottyAnswer.Denial;
import com.storynook.nanny.PottyAnswer.Inputs;

public class PottyAnswerTest {

    private static final PottyAnswer.Settings S = PottyAnswer.Settings.DEFAULTS;

    private static Inputs in(MoodTier t, Band b, double roll) {
        return new Inputs(t, b, Denial.NONE, false, true, false, false, false, false, false, false, roll);
    }

    private static double share(MoodTier t, Band b, Answer wanted, boolean protection, boolean accEnc, boolean potEnc) {
        Random r = new Random(42);
        int n = 20000, hit = 0;
        for (int i = 0; i < n; i++) {
            Inputs x = new Inputs(t, b, Denial.NONE, false, protection, false, false, false, accEnc, potEnc, false, r.nextDouble());
            if (PottyAnswer.decide(x, S) == wanted) hit++;
        }
        return hit * 100.0 / n;
    }

    @Test
    public void sweetAlwaysSaysYes() {
        for (Band b : Band.values()) {
            assertEquals(share(MoodTier.SWEET, b, Answer.YES, true, true, false), 100.0, 0.001);
        }
    }

    @Test
    public void caringSaysYesUnlessTheScoreIsInTheTwoWorstBands() {
        for (Band b : new Band[] {Band.NONE, Band.WARN, Band.MODERATE, Band.SERIOUS}) {
            assertEquals(Answer.YES, PottyAnswer.decide(in(MoodTier.CARING, b, 0.0), S), "band " + b);
        }
        assertEquals(Answer.HOLD_IT, PottyAnswer.decide(in(MoodTier.CARING, Band.SEVERE, 0.1), S));
        assertEquals(Answer.YES, PottyAnswer.decide(in(MoodTier.CARING, Band.SEVERE, 0.5), S));
        assertEquals(30.0, share(MoodTier.CARING, Band.FLOOR, Answer.HOLD_IT, true, false, false), 1.5);
        assertEquals(Answer.YES, PottyAnswer.decide(in(MoodTier.CUSTOM, Band.NONE, 0.0), S), "custom follows caring");
    }

    @Test
    public void strictYesChanceFallsFromSeventyToThirty() {
        assertEquals(70.0, share(MoodTier.STRICT, Band.NONE, Answer.YES, true, false, false), 1.5);
        assertEquals(50.0, share(MoodTier.STRICT, Band.MODERATE, Answer.YES, true, false, false), 1.5);
        assertEquals(30.0, share(MoodTier.STRICT, Band.SEVERE, Answer.YES, true, false, false), 1.5);
        assertEquals(30.0, share(MoodTier.STRICT, Band.FLOOR, Answer.YES, true, false, false), 1.5);
    }

    @Test
    public void wardenYesChanceFallsFromFiftyToTen() {
        assertEquals(50.0, share(MoodTier.WARDEN, Band.NONE, Answer.YES, true, false, false), 1.5);
        assertEquals(10.0, share(MoodTier.WARDEN, Band.FLOOR, Answer.YES, true, false, false), 1.5);
    }

    @Test
    public void theRemainderIsSplitBetweenHoldItAndTheDiaper() {
        double hold = share(MoodTier.STRICT, Band.FLOOR, Answer.HOLD_IT, true, false, false);
        double diaper = share(MoodTier.STRICT, Band.FLOOR, Answer.USE_DIAPER, true, false, false);
        assertEquals(35.0, hold, 1.5);
        assertEquals(35.0, diaper, 1.5);
    }

    @Test
    public void accidentEncouragementLeansToTheDiaperAndPottyEncouragementToYes() {
        double plain = share(MoodTier.STRICT, Band.FLOOR, Answer.USE_DIAPER, true, false, false);
        double encouraged = share(MoodTier.STRICT, Band.FLOOR, Answer.USE_DIAPER, true, true, false);
        assertTrue(encouraged > plain + 10);
        double yesPlain = share(MoodTier.STRICT, Band.FLOOR, Answer.YES, true, false, false);
        double yesEnc = share(MoodTier.STRICT, Band.FLOOR, Answer.YES, true, false, true);
        assertEquals(yesPlain + 20, yesEnc, 1.5);
    }

    @Test
    public void wardenInADiaperPunishmentOrLockAlwaysSaysUseYourDiaper() {
        Inputs punished = new Inputs(MoodTier.WARDEN, Band.NONE, Denial.NONE, false, true, true, false, false, false, true, false, 0.0);
        assertEquals(Answer.USE_DIAPER, PottyAnswer.decide(punished, S));
        Inputs locked = new Inputs(MoodTier.WARDEN, Band.NONE, Denial.NONE, false, true, false, true, false, false, false, false, 0.0);
        assertEquals(Answer.USE_DIAPER, PottyAnswer.decide(locked, S));
        Inputs strict = new Inputs(MoodTier.STRICT, Band.NONE, Denial.NONE, false, true, true, false, false, false, false, false, 0.0);
        assertEquals(Answer.YES, PottyAnswer.decide(strict, S), "only the Warden is that hard");
    }

    @Test
    public void underwearNeverGetsUseYourDiaper() {
        Random r = new Random(7);
        for (int i = 0; i < 5000; i++) {
            for (MoodTier t : new MoodTier[] {MoodTier.CARING, MoodTier.STRICT, MoodTier.WARDEN}) {
                for (Band b : Band.values()) {
                    Inputs x = new Inputs(t, b, Denial.NONE, false, false, i % 2 == 0, i % 3 == 0, true, true, false, false, r.nextDouble());
                    assertNotEquals(Answer.USE_DIAPER, PottyAnswer.decide(x, S));
                }
            }
        }
        Inputs inForce = new Inputs(MoodTier.STRICT, Band.NONE, Denial.DIAPER, false, false, false, false, false, false, false, false, 0.5);
        assertEquals(Answer.YES, PottyAnswer.decide(inForce, S), "a diaper no does not hold in plain underwear");
    }

    @Test
    public void askingAgainDuringTheWaitIsARemindNotANewRoll() {
        Inputs hold = new Inputs(MoodTier.STRICT, Band.NONE, Denial.HOLD, false, true, false, false, false, false, false, false, 0.0);
        assertEquals(Answer.REMIND_HOLD, PottyAnswer.decide(hold, S));
        Inputs diaper = new Inputs(MoodTier.STRICT, Band.NONE, Denial.DIAPER, false, true, false, false, false, false, false, false, 0.0);
        assertEquals(Answer.REMIND_DIAPER, PottyAnswer.decide(diaper, S));
    }

    @Test
    public void afterTheWaitTheChanceOfYesIsBetter() {
        double plain = share(MoodTier.WARDEN, Band.FLOOR, Answer.YES, true, false, false);
        Random r = new Random(42);
        int hit = 0;
        for (int i = 0; i < 20000; i++) {
            Inputs x = new Inputs(MoodTier.WARDEN, Band.FLOOR, Denial.NONE, false, true, false, false, false, false, false, true, r.nextDouble());
            if (PottyAnswer.decide(x, S) == Answer.YES) hit++;
        }
        assertEquals(plain + 25, hit / 200.0, 1.5);
    }

    @Test
    public void anOwnerYesOrOpenYesIsNotRerolled() {
        Inputs allowed = new Inputs(MoodTier.WARDEN, Band.FLOOR, Denial.NONE, true, true, true, true, true, true, false, false, 0.99);
        assertEquals(Answer.YES, PottyAnswer.decide(allowed, S));
    }

    @Test
    public void sameSeedGivesTheSameAnswers() {
        Random a = new Random(5), b = new Random(5);
        for (int i = 0; i < 50; i++) {
            assertEquals(PottyAnswer.decide(in(MoodTier.STRICT, Band.SERIOUS, a.nextDouble()), S),
                    PottyAnswer.decide(in(MoodTier.STRICT, Band.SERIOUS, b.nextDouble()), S));
        }
    }

    @Test
    public void usingTheToiletAgainstANoIsDisobedience() {
        assertTrue(PottyAnswer.isDisobedience(Denial.HOLD));
        assertTrue(PottyAnswer.isDisobedience(Denial.DIAPER));
        assertFalse(PottyAnswer.isDisobedience(Denial.NONE));
        assertEquals(Denial.HOLD, PottyAnswer.denialOf(PottyAnswer.SET_BY_HOLD));
        assertEquals(Denial.DIAPER, PottyAnswer.denialOf(PottyAnswer.SET_BY_DIAPER));
        assertEquals(Denial.NONE, PottyAnswer.denialOf(PermissionLedger.BY_OWNER), "an owner's no is not hers to scold for");
        assertEquals(Denial.NONE, PottyAnswer.denialOf(PermissionLedger.BY_NANNY));
    }

    @Test
    public void onlyTheDiaperNoClearsOnAnAccident() {
        assertTrue(PottyAnswer.accidentClears(Denial.DIAPER));
        assertFalse(PottyAnswer.accidentClears(Denial.HOLD));
        assertFalse(PottyAnswer.accidentClears(Denial.NONE));
    }

    @Test
    public void ledgerHoldItEndsByItself_andDiaperNoClearsOnAccident() {
        java.util.UUID little = java.util.UUID.randomUUID();
        PermissionLedger l = new PermissionLedger();
        long t0 = 1_000_000L;
        l.deny(little, PermissionLedger.Subject.POTTY, PottyAnswer.SET_BY_HOLD, false, t0 + 120_000L, t0);
        assertEquals(PermissionLedger.State.DENIED, l.check(little, PermissionLedger.Subject.POTTY, t0 + 119_000L));
        assertEquals(PermissionLedger.State.UNSET, l.check(little, PermissionLedger.Subject.POTTY, t0 + 120_000L), "the wait is over");
        l.deny(little, PermissionLedger.Subject.POTTY, PottyAnswer.SET_BY_DIAPER, true, 0, t0);
        PermissionLedger.Entry e = l.entry(little, PermissionLedger.Subject.POTTY, t0 + 9_999_999L);
        assertEquals(Denial.DIAPER, PottyAnswer.denialOf(e.setBy), "no expiry: it stays");
        assertTrue(PermissionWiring.clearDiaperDenial(l, little, t0 + 5));
        assertEquals(PermissionLedger.State.UNSET, l.check(little, PermissionLedger.Subject.POTTY, t0 + 6));
        assertFalse(PermissionWiring.clearDiaperDenial(l, little, t0 + 7), "nothing left to clear");
    }

    @Test
    public void settingsReadFromConfigWithDefaults() {
        java.util.Map<String, Object> cfg = new java.util.HashMap<>();
        cfg.put("Nanny_Permissions_Strict_Yes_Percent_Good", 90);
        cfg.put("Nanny_Permissions_Disobey_Score", -12);
        PottyAnswer.Settings s = PottyAnswer.Settings.fromConfig(cfg);
        assertEquals(90, s.strictYesGood());
        assertEquals(-12, s.disobeyScore());
        assertEquals(30, s.strictYesWorst());
        assertEquals(120, s.holdSeconds());
    }

    @Test
    public void lockingPantsAreNeverAYesInAnyMoodAndOverrideEveryEarlierWord() {
        for (MoodTier t : MoodTier.values()) {
            for (Denial d : Denial.values()) {
                for (boolean allowed : new boolean[] {false, true}) {
                    Inputs x = new Inputs(t, Band.NONE, d, allowed, true, false, false, false, false, true, true, 0.0, true);
                    assertEquals(Answer.USE_DIAPER, PottyAnswer.decide(x, S), t + " " + d + " allowed=" + allowed);
                }
            }
        }
    }

    @Test
    public void lockingPantsWithNoDiaperToUseSayHoldIt() {
        Inputs x = new Inputs(MoodTier.CARING, Band.NONE, Denial.NONE, false, false, false, false, false, false, false, false, 0.0, true);
        assertEquals(Answer.HOLD_IT, PottyAnswer.decide(x, S));
    }

    @Test
    public void withoutLockingPantsNothingChanges() {
        Inputs x = new Inputs(MoodTier.SWEET, Band.NONE, Denial.NONE, false, true, false, false, false, false, false, false, 0.0, false);
        assertEquals(Answer.YES, PottyAnswer.decide(x, S));
    }
}
