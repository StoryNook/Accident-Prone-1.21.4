package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

public class LockReportTest {

    private static LockReport.Inputs in(boolean binding, boolean punished, boolean armor, long timedMs) {
        return new LockReport.Inputs("Sammy", binding, punished, false, 2, armor, timedMs);
    }

    private static LockReport.Inputs withPants(boolean binding, boolean pants, boolean punished) {
        return new LockReport.Inputs("Sammy", binding, pants, punished, false, 2, false, 0);
    }

    @Test
    public void aLockStandsOnlyWhileTheOrderIsSavedAndSheMayStillUseIt() {
        assertTrue(LockReport.orderStands(true, true));
        assertFalse(LockReport.orderStands(true, false), "her mood changed: the order no longer locks");
        assertFalse(LockReport.orderStands(false, true));
        assertFalse(LockReport.orderStands(false, false));
    }

    @Test
    public void anOrderSheMayNoLongerCarryOutIsForgotten() {
        assertTrue(LockReport.forgetOrder(true, false));
        assertFalse(LockReport.forgetOrder(true, true));
        assertFalse(LockReport.forgetOrder(false, false));
    }

    @Test
    public void theMarkIsReplacedSilentlyOnlyOnAShownDiaperThatLostIt() {
        assertTrue(LockReport.remarkNeeded(true, true, false));
        assertFalse(LockReport.remarkNeeded(true, true, true), "already marked");
        assertFalse(LockReport.remarkNeeded(true, false, false), "pants over it or no diaper shown: no item to mark");
        assertFalse(LockReport.remarkNeeded(false, true, false), "no lock, no mark");
    }

    @Test
    public void bindingIsNamedWheneverTheOrderStandsWhateverTheItem() {
        assertTrue(LockReport.locks(in(false, false, false, 0)).isEmpty());
        List<LockReport.Lock> l = LockReport.locks(in(true, false, false, 0));
        assertEquals(1, l.size());
        assertEquals(LockReport.Kind.BINDING, l.get(0).kind());
        assertTrue(l.get(0).forNanny().contains("not pants"));
        assertTrue(l.get(0).forNanny().contains("may still use a toilet"));
    }

    @Test
    public void lockingPantsAreListedFirstAndNameBothThingsTheyStop() {
        List<LockReport.Lock> l = LockReport.locks(withPants(true, true, true));
        assertEquals(List.of(LockReport.Kind.LOCKING_PANTS, LockReport.Kind.DIAPER_PUNISHMENT, LockReport.Kind.BINDING),
                l.stream().map(LockReport.Lock::kind).toList());
        String little = l.get(0).forLittle();
        assertTrue(little.contains("Locking Pants") && little.contains("Sammy"));
        assertTrue(little.contains("cannot change yourself or use the toilet"));
        assertTrue(l.get(0).forNanny().contains("neither change themselves nor use a toilet"));
        assertTrue(l.get(0).forNanny().contains("diaper lock is on as well"));
    }

    @Test
    public void pantsWithoutTheDiaperLockSayNothingAboutItAndKeepTheLittleFree() {
        LockReport.Lock p = LockReport.locks(withPants(false, true, false)).get(0);
        assertFalse(p.forNanny().contains("diaper lock is on as well"));
        assertTrue(p.forNanny().contains("not held in a place"));
    }

    @Test
    public void armorLockAndTimedLockAreNamedForWhatTheyAre() {
        List<LockReport.Lock> l = LockReport.locks(in(false, false, true, 90_000));
        assertEquals(List.of(LockReport.Kind.SELF_CHANGE, LockReport.Kind.ARMOR_LOCK),
                l.stream().map(LockReport.Lock::kind).toList());
        assertTrue(l.get(0).forNanny().contains("2 more minute(s)"));
        assertTrue(l.get(0).forNanny().contains("not locking pants"));
        assertTrue(l.get(1).forNanny().contains("no extra item"));
        assertTrue(l.get(0).forLittle().contains("Sammy"));
    }

    @Test
    public void diaperPunishmentComesBeforeTheDiaperLockAndSaysHowLong() {
        List<LockReport.Lock> l = LockReport.locks(in(true, true, true, 0));
        assertEquals(LockReport.Kind.DIAPER_PUNISHMENT, l.get(0).kind());
        assertTrue(l.get(0).forLittle().contains("2 Minecraft day(s)"));
    }

    @Test
    public void refusalNamesWhatIsLockedAndByWhom() {
        String r = LockReport.refusal(in(true, false, false, 0));
        assertTrue(r.contains("locked by Sammy"));
        assertTrue(r.contains("binding lock"));
        assertNull(LockReport.refusal(in(false, false, false, 0)));
        assertFalse(LockReport.refusal(in(false, false, true, 0)).contains("binding"));
        assertTrue(LockReport.refusal(withPants(true, true, false)).contains("Locking Pants"),
                "the pants are what the little is told about first");
    }

    @Test
    public void timedLockRoundsUpToWholeMinutes() {
        assertEquals(1, LockReport.minutesCeil(1));
        assertEquals(1, LockReport.minutesCeil(60_000));
        assertEquals(2, LockReport.minutesCeil(60_001));
    }
}
