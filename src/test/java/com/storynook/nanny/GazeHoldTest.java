package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.storynook.nanny.GazeHold.Action;
import java.util.UUID;
import org.junit.jupiter.api.Test;

public class GazeHoldTest {

    @Test
    public void suppressesOnceThenRestoresOnceWhenTheTaskEnds() {
        GazeHold g = new GazeHold();
        UUID n = UUID.randomUUID();
        assertEquals(Action.NONE, g.update(n, false));
        assertEquals(Action.SUPPRESS, g.update(n, true));
        assertEquals(Action.NONE, g.update(n, true));
        assertTrue(g.isHeld(n));
        assertEquals(Action.RESTORE, g.update(n, false));
        assertEquals(Action.NONE, g.update(n, false));
        assertFalse(g.isHeld(n));
    }

    @Test
    public void nanniesAreIndependent() {
        GazeHold g = new GazeHold();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        g.update(a, true);
        assertEquals(Action.NONE, g.update(b, false));
        assertTrue(g.isHeld(a));
    }

    @Test
    public void forgetDropsTheHold() {
        GazeHold g = new GazeHold();
        UUID a = UUID.randomUUID();
        g.update(a, true);
        g.forget(a);
        assertEquals(Action.NONE, g.update(a, false));
    }
}
