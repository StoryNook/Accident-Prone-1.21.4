package com.storynook.nanny.pantsstash;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.function.IntSupplier;
import org.junit.jupiter.api.Test;

public class CoinFlipPolicyTest {

    private static final IntSupplier RNG_HIT  = () -> 0;     // 0 < 33 → lands
    private static final IntSupplier RNG_MISS = () -> 99;    // 99 >= 33 → misses

    @Test public void aboveFloor_neverLands() {
        // score 0 > floor -40 → not eligible
        assertFalse(CoinFlipPolicy.shouldSwap(0, -40, 33, false, RNG_HIT));
    }
    @Test public void atFloor_eligible() {
        // -40 <= -40 (inclusive) → eligible; RNG hit
        assertTrue(CoinFlipPolicy.shouldSwap(-40, -40, 33, false, RNG_HIT));
    }
    @Test public void belowFloor_eligibleButRngMisses() {
        assertFalse(CoinFlipPolicy.shouldSwap(-50, -40, 33, false, RNG_MISS));
    }
    @Test public void belowFloor_onCooldown_neverLands() {
        assertFalse(CoinFlipPolicy.shouldSwap(-50, -40, 33, true, RNG_HIT));
    }
    @Test public void zeroChance_neverLands() {
        assertFalse(CoinFlipPolicy.shouldSwap(-50, -40, 0, false, RNG_HIT));
    }
    @Test public void hundredChance_alwaysLands_whenEligible() {
        assertTrue(CoinFlipPolicy.shouldSwap(-50, -40, 100, false, () -> 99));
    }
}
