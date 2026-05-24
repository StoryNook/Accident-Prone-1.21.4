package com.storynook.nanny.pantsstash;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.function.IntSupplier;
import org.junit.jupiter.api.Test;

public class BindingRemovalPolicyTest {

    private static final IntSupplier RNG_HIT  = () -> 0;    // 0 < 33 → lands
    private static final IntSupplier RNG_MISS = () -> 99;   // 99 >= 33 → misses

    @Test public void belowGate_neverFrees() {
        assertFalse(BindingRemovalPolicy.shouldFree(-1, 0, 33, false, RNG_HIT));
    }
    @Test public void atGate_eligible() {
        assertTrue(BindingRemovalPolicy.shouldFree(0, 0, 33, false, RNG_HIT));
    }
    @Test public void aboveGate_eligibleButRngMisses() {
        assertFalse(BindingRemovalPolicy.shouldFree(50, 0, 33, false, RNG_MISS));
    }
    @Test public void eligible_onCooldown_neverFrees() {
        assertFalse(BindingRemovalPolicy.shouldFree(50, 0, 33, true, RNG_HIT));
    }
    @Test public void zeroChance_neverFrees() {
        assertFalse(BindingRemovalPolicy.shouldFree(50, 0, 0, false, RNG_HIT));
    }
    @Test public void hundredChance_alwaysFrees_whenEligible() {
        assertTrue(BindingRemovalPolicy.shouldFree(50, 0, 100, false, () -> 99));
    }
    @Test public void rngBoundary_atChance_misses() {
        assertFalse(BindingRemovalPolicy.shouldFree(0, 0, 33, false, () -> 33));
    }
}
