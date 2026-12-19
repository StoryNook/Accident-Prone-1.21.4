package com.storynook.effects;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class SlowHoldTest {
    private final UUID p = UUID.randomUUID();

    @Test void highestReasonWins() {
        SlowHold h = new SlowHold();
        h.set(p, "diaper", 0);
        h.set(p, "leash", 1);
        assertEquals(1, h.desired(p));
        h.clear(p, "leash");
        assertEquals(0, h.desired(p));
    }

    @Test void appliesOnceThenStaysQuiet() {
        SlowHold h = new SlowHold();
        h.set(p, "leash", 1);
        SlowHold.Action a = h.reconcile(p, null, 0);
        assertEquals(SlowHold.Kind.APPLY, a.kind);
        assertEquals(1, a.amplifier);
        assertEquals(SlowHold.Kind.NONE, h.reconcile(p, 1, 90).kind);
        assertEquals(SlowHold.Kind.NONE, h.reconcile(p, 1, 60).kind);
    }

    @Test void refreshesBeforeLapseAtSameLevel() {
        SlowHold h = new SlowHold();
        h.set(p, "d", 2);
        h.reconcile(p, null, 0);
        SlowHold.Action a = h.reconcile(p, 2, SlowHold.REFRESH_BELOW_TICKS - 1);
        assertEquals(SlowHold.Kind.APPLY, a.kind);
        assertEquals(2, a.amplifier);
    }

    @Test void oneSystemClearingDoesNotRemoveAnothersSlowness() {
        SlowHold h = new SlowHold();
        h.set(p, "diaper", 0);
        h.set(p, "leash", 1);
        h.reconcile(p, null, 0);
        h.clear(p, "diaper");           // diaper emptied while leashed
        assertEquals(SlowHold.Kind.NONE, h.reconcile(p, 1, 90).kind);
        h.clear(p, "leash");
        assertEquals(SlowHold.Kind.REMOVE, h.reconcile(p, 1, 90).kind);
        assertEquals(SlowHold.Kind.NONE, h.reconcile(p, null, 0).kind);
    }

    @Test void changesLevelWhenReasonsChange() {
        SlowHold h = new SlowHold();
        h.set(p, "diaper", 0);
        h.reconcile(p, null, 0);
        h.set(p, "leash", 1);
        SlowHold.Action a = h.reconcile(p, 0, 90);
        assertEquals(SlowHold.Kind.APPLY, a.kind);
        assertEquals(1, a.amplifier);
        h.clear(p, "leash");
        a = h.reconcile(p, 1, 90);
        assertEquals(SlowHold.Kind.APPLY, a.kind);
        assertEquals(0, a.amplifier);
    }

    @Test void neverRemovesForeignSlowness() {
        SlowHold h = new SlowHold();
        assertEquals(SlowHold.Kind.NONE, h.reconcile(p, 3, 500).kind);   // nothing owned
        h.set(p, "diaper", 0);
        h.reconcile(p, null, 0);
        h.clear(p, "diaper");
        // the effect now on the player is a vanilla one of another level
        assertEquals(SlowHold.Kind.NONE, h.reconcile(p, 3, 500).kind);
    }

    @Test void leavesAStrongerForeignEffectAlone() {
        SlowHold h = new SlowHold();
        h.set(p, "diaper", 0);
        assertEquals(SlowHold.Kind.NONE, h.reconcile(p, 2, 500).kind);
        h.clear(p, "diaper");
        assertEquals(SlowHold.Kind.NONE, h.reconcile(p, 2, 500).kind);   // and never removes it
    }

    @Test void reappliesIfSomeoneRemovedIt() {
        SlowHold h = new SlowHold();
        h.set(p, "leash", 1);
        h.reconcile(p, null, 0);
        assertEquals(SlowHold.Kind.APPLY, h.reconcile(p, null, 0).kind);
    }
}
