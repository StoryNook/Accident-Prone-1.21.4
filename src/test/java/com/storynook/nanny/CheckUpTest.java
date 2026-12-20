package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.storynook.nanny.CheckUp.Cause;
import com.storynook.nanny.CheckUp.Decision;
import com.storynook.nanny.CheckUp.Finding;
import com.storynook.nanny.CheckUp.Inputs;
import com.storynook.nanny.CheckUp.Remedy;
import com.storynook.nanny.NannyData.MoodTier;

public class CheckUpTest {

    /** Everything holds. */
    private static Inputs calm(MoodTier t) {
        return new Inputs(t, Cause.LITTLE, 2, 2, false, false, false, true, false, false,
                false, true, true, false, true, false, true, false, true, false, true);
    }

    private static Inputs with(Inputs i, java.util.function.UnaryOperator<Builder> f) {
        return f.apply(new Builder(i)).build();
    }

    /** A tiny copy-with helper so each test changes only what it is about. */
    private static final class Builder {
        MoodTier tier; Cause cause; int putIn, typeNow; boolean restore, permitted, earned, trouble, other, scored,
                lock, visible, item, punished, gear, bindOrd, bind, cribOrd, inCrib, esc, mayCrib, pantsOrd, pantsWorn = true;
        Builder(Inputs i) {
            tier = i.tier(); cause = i.generalCause(); putIn = i.putIn(); typeNow = i.typeNow(); restore = i.restorePending();
            permitted = i.permitted(); earned = i.underwearEarned(); trouble = i.inTrouble(); other = i.someoneElseChangedIt();
            scored = i.alreadyScoredThisMismatch(); lock = i.lockOn(); visible = i.visibleUnderwear(); item = i.wearsProtectionItem();
            punished = i.diaperPunishment(); gear = i.wearsPunishmentGear(); bindOrd = i.bindingOrdered(); bind = i.wearsBinding();
            cribOrd = i.cribOrdered(); inCrib = i.inCrib(); esc = i.escapedByTeleport(); mayCrib = i.mayPlaceInCrib();
        }
        Builder tier(MoodTier v) { tier = v; return this; }
        Builder cause(Cause v) { cause = v; return this; }
        Builder type(int put, int now) { putIn = put; typeNow = now; return this; }
        Builder restore(boolean v) { restore = v; return this; }
        Builder trouble(boolean v) { trouble = v; return this; }
        Builder other(boolean v) { other = v; return this; }
        Builder scored(boolean v) { scored = v; return this; }
        Builder lock(boolean on, boolean item) { lock = on; this.item = item; return this; }
        Builder punished(boolean on, boolean gear) { punished = on; this.gear = gear; return this; }
        Builder pants(boolean ordered, boolean worn) { pantsOrd = ordered; pantsWorn = worn; return this; }
        Builder binding(boolean ordered, boolean worn) { bindOrd = ordered; bind = worn; return this; }
        Builder crib(boolean ordered, boolean in, boolean teleport) { cribOrd = ordered; inCrib = in; esc = teleport; return this; }
        Inputs build() {
            return new Inputs(tier, cause, putIn, typeNow, restore, permitted, earned, trouble, other, scored,
                    lock, visible, item, punished, gear, bindOrd, bind, cribOrd, inCrib, esc, mayCrib, CheckUp.Lax.NONE, pantsOrd, pantsWorn);
        }
    }

    @Test
    public void allWellSaysNothingAndLogsNothing() {
        Decision d = CheckUp.decide(calm(MoodTier.STRICT));
        assertFalse(d.found());
        assertNull(CheckUp.logLine("Sammy", d), "nothing is logged when all is well");
    }

    @Test
    public void lessProtectiveTypeIsJudgedLikeACaughtSelfChange() {
        Decision d = CheckUp.decide(with(calm(MoodTier.STRICT), b -> b.type(3, 1)));
        assertEquals(Finding.PROTECTION_MISMATCH, d.finding());
        assertEquals(Remedy.JUDGE_AS_SELF_CHANGE, d.remedy());
        assertTrue(d.scored());
        assertFalse(d.speak(), "the self-change path says its own line");
        assertEquals("[CheckUp] Sammy: PROTECTION_MISMATCH (type 1 instead of 3) -> JUDGE_AS_SELF_CHANGE", CheckUp.logLine("Sammy", d));
    }

    @Test
    public void nothingIsCountedTwiceWithTheGuard() {
        // The guard already caught it: a put-back is pending, so the audit leaves it alone.
        assertFalse(CheckUp.decide(with(calm(MoodTier.WARDEN), b -> b.type(3, 1).restore(true))).found());
        // Scored once for this mismatch already: only the put-back is asked again, no second score.
        Decision again = CheckUp.decide(with(calm(MoodTier.WARDEN), b -> b.type(3, 1).scored(true)));
        assertEquals(Remedy.ASK_PUT_BACK, again.remedy());
        assertFalse(again.scored());
    }

    @Test
    public void notTheLittlesDoingMeansNoScore() {
        for (Cause c : new Cause[] {Cause.JUST_LOGGED_IN, Cause.DIED}) {
            Decision d = CheckUp.decide(with(calm(MoodTier.STRICT), b -> b.type(3, 1).cause(c)));
            assertEquals(Remedy.ASK_PUT_BACK, d.remedy(), "still put right: " + c);
            assertFalse(d.scored(), "but not blamed: " + c);
        }
        Decision other = CheckUp.decide(with(calm(MoodTier.STRICT), b -> b.type(3, 1).other(true)));
        assertEquals(Remedy.ACCEPT_NEW_TYPE, other.remedy());
        assertFalse(other.scored());
        assertFalse(other.speak());
    }

    @Test
    public void herOwnActionUnderwayMeansLookLater() {
        assertFalse(CheckUp.decide(with(calm(MoodTier.WARDEN), b -> b.type(3, 0).cause(Cause.HER_OWN_ACTION))).found());
    }

    @Test
    public void moodGatesFollowTheSelfChangeRule() {
        assertFalse(CheckUp.decide(with(calm(MoodTier.SWEET), b -> b.type(3, 1))).found(), "Sweet does not mind what they wear");
        assertFalse(CheckUp.decide(with(calm(MoodTier.CARING), b -> b.type(3, 1).trouble(false))).found());
        assertTrue(CheckUp.decide(with(calm(MoodTier.CARING), b -> b.type(3, 1).trouble(true))).scored());
        assertFalse(CheckUp.mayScore(MoodTier.SWEET));
    }

    @Test
    public void sweetStillFixesCareThingsGentlyWithoutAScore() {
        Decision d = CheckUp.decide(with(calm(MoodTier.SWEET), b -> b.crib(true, false, true)));
        assertEquals(Finding.CRIB_ESCAPED, d.finding());
        assertEquals(Remedy.RETURN_TO_CRIB, d.remedy());
        assertFalse(d.scored(), "a Sweet Nanny does not punish");
        assertTrue(d.speak());
    }

    @Test
    public void cribEscapeIsScoredOnlyWhenTheLittleLeftByTeleport() {
        Decision tp = CheckUp.decide(with(calm(MoodTier.STRICT), b -> b.crib(true, false, true)));
        assertTrue(tp.scored());
        assertFalse(CheckUp.decide(with(calm(MoodTier.STRICT), b -> b.crib(true, false, false))).scored(), "knocked or broken out");
        assertFalse(CheckUp.decide(with(calm(MoodTier.STRICT), b -> b.crib(true, false, true).cause(Cause.JUST_LOGGED_IN))).scored(), "restart");
        assertFalse(CheckUp.decide(with(calm(MoodTier.STRICT), b -> b.crib(true, false, true).cause(Cause.DIED))).scored(), "death");
        assertFalse(CheckUp.decide(with(calm(MoodTier.STRICT), b -> b.crib(true, true, false))).found(), "still in the crib");
    }

    @Test
    public void punishmentGearAndBindingAreReequippedWithoutAScore() {
        Decision g = CheckUp.decide(with(calm(MoodTier.WARDEN), b -> b.punished(true, false)));
        assertEquals(Remedy.REEQUIP_PUNISHMENT_GEAR, g.remedy());
        assertFalse(g.scored());
        Decision b2 = CheckUp.decide(with(calm(MoodTier.WARDEN), b -> b.binding(true, false)));
        assertEquals(Remedy.REMARK_BINDING, b2.remedy());
        assertFalse(b2.speak(), "the diaper lock is her saved order; only its mark is put back, and she never speaks again");
        assertFalse(CheckUp.decide(with(calm(MoodTier.WARDEN), b -> b.binding(true, true).punished(true, true))).found());
    }

    @Test
    public void lockedWithNothingWornAsksForThePutBack() {
        Decision d = CheckUp.decide(with(calm(MoodTier.STRICT), b -> b.lock(true, false)));
        assertEquals(Finding.LOCK_WITHOUT_PROTECTION, d.finding());
        assertEquals(Remedy.ASK_PUT_BACK, d.remedy());
        assertFalse(CheckUp.decide(with(calm(MoodTier.STRICT), b -> b.lock(true, true))).found());
    }

    @Test
    public void onlyOneFindingPerCheckUpInAFixedOrder() {
        Inputs everythingWrong = with(calm(MoodTier.WARDEN), b -> b.type(3, 1).lock(true, false)
                .punished(true, false).binding(true, false).crib(true, false, true));
        assertEquals(Finding.PUNISHMENT_GEAR_MISSING, CheckUp.decide(everythingWrong).finding());
        Inputs noGear = with(everythingWrong, b -> b.punished(false, true));
        assertEquals(Finding.BINDING_GONE, CheckUp.decide(noGear).finding());
    }

    @Test
    public void cadenceIsSlowAndRandomised() {
        assertEquals(45_000L, CheckUp.nextDelayMs(45, 0.0));
        assertEquals(67_500L, CheckUp.nextDelayMs(45, 1.0));
        long mid = CheckUp.nextDelayMs(45, 0.5);
        assertTrue(mid > 45_000L && mid < 67_500L);
        assertEquals(Long.MAX_VALUE, CheckUp.nextDelayMs(0, 0.5), "0 turns it off");
        assertEquals(Long.MAX_VALUE, CheckUp.nextDelayMs(-5, 0.5));
    }

    @Test
    public void causeFollowsWhatThePluginKnows() {
        assertEquals(Cause.LITTLE, CheckUp.causeOf(10 * 60_000L, 10 * 60_000L, false, false));
        assertEquals(Cause.JUST_LOGGED_IN, CheckUp.causeOf(5_000L, 10 * 60_000L, false, false));
        assertEquals(Cause.DIED, CheckUp.causeOf(10 * 60_000L, 60_000L, false, false));
        assertEquals(Cause.HER_OWN_ACTION, CheckUp.causeOf(10 * 60_000L, 10 * 60_000L, true, false));
        assertEquals(Cause.SOMEBODY_ELSE, CheckUp.causeOf(10 * 60_000L, 10 * 60_000L, false, true));
    }

    @Test
    public void markMissingIsSilentAndNeverMakesHerSpeakAgain() {
        Decision d = CheckUp.decide(with(calm(MoodTier.WARDEN), b -> b.binding(true, false)));
        assertEquals(Finding.BINDING_GONE, d.finding());
        assertEquals(Remedy.REMARK_BINDING, d.remedy());
        assertFalse(d.speak());
        assertFalse(d.scored());
    }

    @Test
    public void orderedPantsThatAreMissingArePutBackSilently() {
        Decision d = CheckUp.decide(with(calm(MoodTier.WARDEN), b -> b.pants(true, false)));
        assertEquals(Finding.LOCKING_PANTS_GONE, d.finding());
        assertEquals(Remedy.REEQUIP_LOCKING_PANTS, d.remedy());
        assertFalse(d.speak());
        assertFalse(d.scored());
        assertFalse(CheckUp.decide(with(calm(MoodTier.WARDEN), b -> b.pants(true, true))).found());
        assertFalse(CheckUp.decide(with(calm(MoodTier.WARDEN), b -> b.pants(false, false))).found());
    }

    @Test
    public void herOwnChangeInProgressNeverMakesThePantsLookMissing() {
        assertFalse(CheckUp.decide(with(calm(MoodTier.WARDEN), b -> b.pants(true, false).cause(Cause.HER_OWN_ACTION))).found());
    }
}
