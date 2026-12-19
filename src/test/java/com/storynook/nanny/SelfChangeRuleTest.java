package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.storynook.nanny.NannyData.MoodTier;
import org.junit.jupiter.api.Test;

public class SelfChangeRuleTest {

    private static boolean v(int putIn, int now, MoodTier t, boolean trouble) {
        return SelfChangeRule.isViolation(putIn, now, t, trouble, false, false);
    }

    @Test
    public void lessProtectiveTransitionsCount() {
        assertTrue(SelfChangeRule.lessProtective(3, 2));
        assertTrue(SelfChangeRule.lessProtective(3, 1));
        assertTrue(SelfChangeRule.lessProtective(3, 0));
        assertTrue(SelfChangeRule.lessProtective(2, 1));
        assertTrue(SelfChangeRule.lessProtective(2, 0));
        assertTrue(SelfChangeRule.lessProtective(1, 0));
        assertTrue(SelfChangeRule.lessProtective(2, SelfChangeRule.REMOVED));
    }

    @Test
    public void sameOrMoreProtectiveOrNothingPutOnNeverCounts() {
        assertFalse(SelfChangeRule.lessProtective(3, 3), "clean for wet, same type");
        assertFalse(SelfChangeRule.lessProtective(1, 2));
        assertFalse(SelfChangeRule.lessProtective(0, 3));
        assertFalse(SelfChangeRule.lessProtective(SelfChangeRule.NONE, 0), "no Nanny put them in anything");
        assertFalse(SelfChangeRule.lessProtective(SelfChangeRule.NONE, SelfChangeRule.REMOVED));
    }

    @Test
    public void strictAndWardenAlwaysSweetNeverCaringOnlyInTrouble() {
        assertTrue(v(3, 1, MoodTier.STRICT, false));
        assertTrue(v(3, 1, MoodTier.WARDEN, false));
        assertFalse(v(3, 1, MoodTier.SWEET, true));
        assertFalse(v(3, 1, MoodTier.CARING, false));
        assertTrue(v(3, 1, MoodTier.CARING, true));
        assertFalse(v(3, 1, MoodTier.CUSTOM, false));
        assertTrue(v(3, 1, MoodTier.CUSTOM, true));
    }

    @Test
    public void aGrantedChangeSelfIsAllowed() {
        assertFalse(SelfChangeRule.isViolation(3, 1, MoodTier.WARDEN, true, true, false));
    }

    @Test
    public void earnedUnderwearIsNotAViolationButAPullupIs() {
        assertFalse(SelfChangeRule.isViolation(2, 0, MoodTier.STRICT, false, false, true));
        assertTrue(SelfChangeRule.isViolation(3, 1, MoodTier.STRICT, false, false, true));
    }

    @Test
    public void inTroubleMeansPunishmentOrScoreAtTheWarnThreshold() {
        assertTrue(SelfChangeRule.inTrouble(true, 50, -20));
        assertTrue(SelfChangeRule.inTrouble(false, -20, -20));
        assertFalse(SelfChangeRule.inTrouble(false, -19, -20));
    }

    @Test
    public void askingToChangeMyselfIsChangeSelf() {
        assertEquals(PermissionLedger.Subject.CHANGE_SELF, PermissionLedger.askedAbout("Can I change myself?"));
        assertEquals(PermissionLedger.Subject.CHANGE_SELF, PermissionLedger.askedAbout("May I put on a pull-up please"));
        assertEquals(PermissionLedger.Subject.CHANGE_SELF, PermissionLedger.askedAbout("can i wear underwear today"));
        assertEquals(PermissionLedger.Subject.CHANGE_SELF, PermissionLedger.askedAbout("Please can I change my diaper myself"));
        assertEquals(PermissionLedger.Subject.POTTY, PermissionLedger.askedAbout("can I use the potty"));
        assertEquals(null, PermissionLedger.askedAbout("Too bad, I put on a pullup"));
        assertEquals(null, PermissionLedger.askedAbout("can you change me"));
    }
}
