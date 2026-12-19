package com.storynook.furniture.washer;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

public class WasherFuelTest {

    @Test
    public void commonFuelsBurnAsInAFurnace() {
        assertEquals(1600, WasherFuel.burnTicks("COAL"));
        assertEquals(1600, WasherFuel.burnTicks("CHARCOAL"));
        assertEquals(16000, WasherFuel.burnTicks("COAL_BLOCK"));
        assertEquals(20000, WasherFuel.burnTicks("LAVA_BUCKET"));
        assertEquals(2400, WasherFuel.burnTicks("BLAZE_ROD"));
        assertEquals(300, WasherFuel.burnTicks("OAK_PLANKS"));
        assertEquals(300, WasherFuel.burnTicks("SPRUCE_LOG"));
        assertEquals(150, WasherFuel.burnTicks("OAK_SLAB"));
        assertEquals(100, WasherFuel.burnTicks("STICK"));
        assertEquals(1200, WasherFuel.burnTicks("OAK_BOAT"));
    }

    @Test
    public void anyOtherFuelBurnsTwoHundredAndNothingBurnsZero() {
        assertEquals(200, WasherFuel.burnTicks("WOODEN_PICKAXE"));
        assertEquals(0, WasherFuel.burnTicks(null));
    }
}
