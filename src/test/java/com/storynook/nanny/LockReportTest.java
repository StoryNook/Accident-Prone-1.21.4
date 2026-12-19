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

    @Test
    public void rememberedOrderWithoutTheMarkedItemIsPutBack() {
        assertEquals(LockReport.Reconcile.PUT_BACK, LockReport.reconcile(true, false, true, true));
    }

    @Test
    public void rememberedOrderIsDroppedWhenSheMayNotBindAnyMore() {
        assertEquals(LockReport.Reconcile.DROP_ORDER, LockReport.reconcile(true, false, false, true));
    }

    @Test
    public void orderedAndWornOrNotOrderedIsConsistent() {
        assertEquals(LockReport.Reconcile.CONSISTENT, LockReport.reconcile(true, true, true, true));
        assertEquals(LockReport.Reconcile.CONSISTENT, LockReport.reconcile(false, false, true, true));
        assertEquals(LockReport.Reconcile.CONSISTENT, LockReport.reconcile(false, true, true, true));
    }

    @Test
    public void withoutVisibleUnderwearThereIsNoItemToCheck() {
        assertEquals(LockReport.Reconcile.CONSISTENT, LockReport.reconcile(true, false, true, false));
    }

    @Test
    public void bindingIsNamedOnlyWhenTheMarkedItemIsWorn() {
        assertTrue(LockReport.locks(in(false, false, false, 0)).isEmpty());
        List<LockReport.Lock> l = LockReport.locks(in(true, false, false, 0));
        assertEquals(1, l.size());
        assertEquals(LockReport.Kind.BINDING, l.get(0).kind());
        assertTrue(l.get(0).forNanny().contains("not pants"));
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
    public void diaperPunishmentComesFirstAndSaysHowLong() {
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
    }

    @Test
    public void timedLockRoundsUpToWholeMinutes() {
        assertEquals(1, LockReport.minutesCeil(1));
        assertEquals(1, LockReport.minutesCeil(60_000));
        assertEquals(2, LockReport.minutesCeil(60_001));
    }
}
