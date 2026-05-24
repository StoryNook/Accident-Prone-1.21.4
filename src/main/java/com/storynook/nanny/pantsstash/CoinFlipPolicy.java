package com.storynook.nanny.pantsstash;

import java.util.function.IntSupplier;

/**
 * Pure decision: should the Nanny swap normal pants for a binding-diaper
 * punishment on this restore? Free of Plugin/Bukkit so it can be unit-tested
 * with an injected RNG seam.
 */
public final class CoinFlipPolicy {

    private CoinFlipPolicy() {}

    /**
     * @param score         current behaviorScore for the little
     * @param floor         {@code Nanny_Punishment_Coin_Flip_Score_Floor} (e.g. -40)
     * @param chancePercent {@code Nanny_Punishment_Coin_Flip_Chance} (0-100)
     * @param onCooldown    plugin.isCoinFlipOnCooldown result for this little
     * @param rng           returns 0-99 (production: ThreadLocalRandom.current().nextInt(100))
     * @return true when the swap should fire
     */
    public static boolean shouldSwap(int score, int floor, int chancePercent,
                                     boolean onCooldown, IntSupplier rng) {
        if (score > floor) return false;
        if (onCooldown)    return false;
        if (chancePercent <= 0) return false;
        if (chancePercent >= 100) return true;
        return rng.getAsInt() < chancePercent;
    }
}
