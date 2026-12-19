package com.storynook.furniture.washer;

/**
 * The wash timer: a furnace's burn time and cook time, stepped in plain code because a washer is no
 * longer a furnace block that the game ticks. No Bukkit types.
 *
 * <p>Follows the vanilla furnace: fuel is only burned when there is something valid to wash and room
 * for the result; while lit, the cook time grows one per tick and a wash finishes at
 * {@link #COOK_TOTAL}; with nothing to do the cook time falls back by two per tick. The stepping jumps
 * from event to event (fuel runs out, wash finishes) instead of looping per tick, so a visit costs a
 * few calls however many ticks it covers.
 */
public final class WashProgress {

    /** One wash takes 10 seconds, as the old furnace recipes did (cooking time 200). */
    public static final int COOK_TOTAL = 200;

    /** What the stepping needs to know about the contents. */
    public interface Env {
        /** There is a valid item in the input and room in the output for its result. */
        boolean canWash();
        /** Use up one fuel item and return the ticks it burns; 0 when there is no usable fuel. */
        int takeFuel();
        /** Move one item from the input to the output, as washed. */
        void completeWash();
    }

    private int burnTime;
    private int burnTotal;
    private int cookTime;

    public WashProgress() {}

    public WashProgress(int burnTime, int burnTotal, int cookTime) {
        this.burnTime = Math.max(0, burnTime);
        this.burnTotal = Math.max(this.burnTime, Math.max(0, burnTotal));
        this.cookTime = Math.max(0, Math.min(COOK_TOTAL - 1, cookTime));
    }

    public int burnTime() { return burnTime; }
    public int burnTotal() { return burnTotal; }
    public int cookTime() { return cookTime; }
    public boolean isLit() { return burnTime > 0; }

    public WashProgress copy() { return new WashProgress(burnTime, burnTotal, cookTime); }

    /** Whether a visit is still needed: burning, part-way through a wash, or ready to start one. */
    public boolean isBusy(boolean canWash, boolean fuelPresent) {
        return burnTime > 0 || cookTime > 0 || (canWash && fuelPresent);
    }

    /** Advance by {@code ticks} game ticks. */
    public void advance(int ticks, Env env) {
        int remaining = Math.max(0, ticks);
        while (remaining > 0) {
            if (burnTime > 0) {
                if (env.canWash()) {
                    int n = Math.min(remaining, Math.min(burnTime, COOK_TOTAL - cookTime));
                    burnTime -= n;
                    cookTime += n;
                    remaining -= n;
                    if (cookTime >= COOK_TOTAL) {
                        cookTime = 0;
                        env.completeWash();
                    }
                } else {
                    int n = Math.min(remaining, burnTime);
                    burnTime -= n;
                    remaining -= n;
                    cookTime = 0;
                }
            } else {
                int fuel = env.canWash() ? env.takeFuel() : 0;
                if (fuel > 0) {
                    burnTime = fuel;
                    burnTotal = fuel;
                    // The tick the fuel catches also cooks (burn time is only lowered on the next tick).
                    cookTime++;
                    remaining--;
                    if (cookTime >= COOK_TOTAL) {
                        cookTime = 0;
                        env.completeWash();
                    }
                } else {
                    cookTime = Math.max(0, cookTime - 2 * remaining);
                    remaining = 0;
                }
            }
        }
        if (burnTime == 0) burnTotal = 0;
    }
}
