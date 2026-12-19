package com.storynook.furniture.washer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

public class WashProgressTest {

    /** A washer's contents as numbers: items waiting, fuel items, washed results and room for them. */
    private static final class Fake implements WashProgress.Env {
        int input, fuel, output, outputRoom = 64, fuelTicks = 1600;
        boolean validInput = true;
        int fuelUsed;

        Fake(int input, int fuel) { this.input = input; this.fuel = fuel; }

        @Override public boolean canWash() { return validInput && input > 0 && output < outputRoom; }
        @Override public int takeFuel() {
            if (fuel <= 0) return 0;
            fuel--;
            fuelUsed++;
            return fuelTicks;
        }
        @Override public void completeWash() { input--; output++; }
    }

    @Test
    public void oneWashTakesTwoHundredTicks() {
        Fake env = new Fake(3, 2);
        WashProgress p = new WashProgress();
        p.advance(199, env);
        assertEquals(0, env.output);
        assertEquals(199, p.cookTime());
        p.advance(1, env);
        assertEquals(1, env.output);
        assertEquals(2, env.input);
        assertEquals(0, p.cookTime());
        assertEquals(1, env.fuelUsed);
    }

    @Test
    public void oneCoalWashesEightItems() {
        Fake env = new Fake(10, 1);
        WashProgress p = new WashProgress();
        p.advance(1600, env);
        assertEquals(8, env.output);
        assertEquals(1, env.fuelUsed);
        assertEquals(1, p.burnTime());
        p.advance(1, env);            // the last tick of the flame
        assertEquals(0, p.burnTime());
        p.advance(5000, env);         // no fuel left: nothing more happens
        assertEquals(8, env.output);
        assertFalse(p.isLit());
    }

    @Test
    public void fuelIsNotBurnedWithoutAValidItemOrRoom() {
        Fake none = new Fake(0, 5);
        new WashProgress().advance(1000, none);
        assertEquals(0, none.fuelUsed);

        Fake invalid = new Fake(2, 5);
        invalid.validInput = false;
        new WashProgress().advance(1000, invalid);
        assertEquals(0, invalid.fuelUsed);

        Fake full = new Fake(2, 5);
        full.outputRoom = 1;
        full.output = 1;
        new WashProgress().advance(1000, full);
        assertEquals(0, full.fuelUsed);
        assertEquals(0, full.output - 1);
    }

    @Test
    public void withNoFuelTheWashNeverStarts() {
        Fake env = new Fake(3, 0);
        WashProgress p = new WashProgress();
        p.advance(1000, env);
        assertEquals(0, p.cookTime());
        assertEquals(0, env.output);
    }

    @Test
    public void aBlockedOutputStopsTheWashAndResetsTheCook() {
        Fake env = new Fake(5, 1);
        WashProgress p = new WashProgress();
        p.advance(100, env);
        assertEquals(100, p.cookTime());
        env.output = env.outputRoom;     // somebody filled the output
        p.advance(50, env);
        assertEquals(0, p.cookTime());
        assertTrue(p.isLit());           // the flame still burns down
    }

    @Test
    public void progressFallsBackWhenNothingIsLit() {
        WashProgress p = new WashProgress(0, 0, 50);
        Fake env = new Fake(0, 0);
        p.advance(10, env);
        assertEquals(30, p.cookTime());
        p.advance(100, env);
        assertEquals(0, p.cookTime());
    }

    @Test
    public void manySmallVisitsEqualOneBigOne() {
        Fake a = new Fake(10, 3);
        Fake b = new Fake(10, 3);
        WashProgress pa = new WashProgress();
        WashProgress pb = new WashProgress();
        for (int i = 0; i < 100; i++) pa.advance(20, a);
        pb.advance(2000, b);
        assertEquals(b.output, a.output);
        assertEquals(b.fuelUsed, a.fuelUsed);
        assertEquals(pb.burnTime(), pa.burnTime());
        assertEquals(pb.cookTime(), pa.cookTime());
    }

    @Test
    public void aSavedWashContinuesWhereItWas() {
        Fake env = new Fake(1, 0);
        WashProgress p = new WashProgress(500, 1600, 150);
        p.advance(49, env);
        assertEquals(0, env.output);
        p.advance(1, env);
        assertEquals(1, env.output);
        assertEquals(450, p.burnTime());
    }

    @Test
    public void busyMeansBurningHalfWayOrReadyToStart() {
        assertFalse(new WashProgress().isBusy(false, false));
        assertFalse(new WashProgress().isBusy(true, false));
        assertFalse(new WashProgress().isBusy(false, true));
        assertTrue(new WashProgress().isBusy(true, true));
        assertTrue(new WashProgress(10, 10, 0).isBusy(false, false));
        assertTrue(new WashProgress(0, 0, 5).isBusy(false, false));
    }

    @Test
    public void constructorClampsBadValues() {
        WashProgress p = new WashProgress(-5, -1, 9999);
        assertEquals(0, p.burnTime());
        assertEquals(WashProgress.COOK_TOTAL - 1, p.cookTime());
        WashProgress q = new WashProgress(100, 50, 0);
        assertEquals(100, q.burnTotal());
    }

    @Test
    public void stepsCoverAWholeLongStallWithoutLooping() {
        Fake env = new Fake(1000, 1000);
        new WashProgress().advance(6000, env);
        assertTrue(env.output >= 29 && env.output <= 30);
    }
}
