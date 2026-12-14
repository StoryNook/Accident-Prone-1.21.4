package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.Test;

public class PunchGateTest {

    private static final UUID P1 = UUID.randomUUID();
    private static final UUID P2 = UUID.randomUUID();
    private static final UUID N1 = UUID.randomUUID();
    private static final UUID N2 = UUID.randomUUID();

    @Test
    public void firstPunchIsAllowed() {
        PunchGate gate = new PunchGate();
        assertTrue(gate.allowPunch(P1, N1, 1000L));
    }

    @Test
    public void secondPunchOnSameNanny100msLaterIsRejected() {
        PunchGate gate = new PunchGate();
        assertTrue(gate.allowPunch(P1, N1, 1000L));
        assertFalse(gate.allowPunch(P1, N1, 1100L));
    }

    @Test
    public void punch700msLaterIsAllowed() {
        PunchGate gate = new PunchGate();
        assertTrue(gate.allowPunch(P1, N1, 1000L));
        assertTrue(gate.allowPunch(P1, N1, 1700L));
    }

    @Test
    public void punchOnDifferentNannyRightAwayIsAllowed() {
        PunchGate gate = new PunchGate();
        assertTrue(gate.allowPunch(P1, N1, 1000L));
        assertTrue(gate.allowPunch(P1, N2, 1000L));
    }

    @Test
    public void punchAfterNonAttackMarkIsRejectedWithinWindow() {
        PunchGate gate = new PunchGate();
        gate.markNonAttack(P1, 1000L);
        assertFalse(gate.allowPunch(P1, N1, 1100L));
    }

    @Test
    public void punchAfterNonAttackMarkIsAllowedAfterWindow() {
        PunchGate gate = new PunchGate();
        gate.markNonAttack(P1, 1000L);
        assertTrue(gate.allowPunch(P1, N1, 1500L));
    }

    @Test
    public void nonAttackMarkDoesNotAffectOtherPlayers() {
        PunchGate gate = new PunchGate();
        gate.markNonAttack(P1, 1000L);
        assertTrue(gate.allowPunch(P2, N1, 1050L));
    }

    @Test
    public void nullArgumentsAreRejected() {
        PunchGate gate = new PunchGate();
        assertFalse(gate.allowPunch(null, N1, 1000L));
        assertFalse(gate.allowPunch(P1, null, 1000L));
        assertFalse(gate.allowPunch(null, null, 1000L));
    }

    @Test
    public void forgetClearsNonAttackMark() {
        PunchGate gate = new PunchGate();
        gate.markNonAttack(P1, 1000L);
        assertFalse(gate.allowPunch(P1, N1, 1100L));
        gate.forget(P1);
        assertTrue(gate.allowPunch(P1, N1, 1100L));
    }
}