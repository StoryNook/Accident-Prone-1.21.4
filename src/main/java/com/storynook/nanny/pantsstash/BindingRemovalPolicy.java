package com.storynook.nanny.pantsstash;

import java.util.function.IntSupplier;

/**
 * Pure decision: should the Nanny free a little from a NON-punishment binding
 * diaper on this roll? Mirror of {@link CoinFlipPolicy} with the score test
 * flipped — frees on good behavior (score >= gate) rather than bad. Free of
 * Plugin/Bukkit so it can be unit-tested with an injected RNG seam.
 */
public final class BindingRemovalPolicy {

    private BindingRemovalPolicy() {}

    /**
     * @param score         current behaviorScore for the little
     * @param gate          behavior gate; eligible when {@code score >= gate} (this feature uses 0)
     * @param chancePercent roll chance 0-100 (reuses Nanny_Punishment_Coin_Flip_Chance)
     * @param onCooldown    plugin.isUnbindOnCooldown result for this little
     * @param rng           returns 0-99 (production: ThreadLocalRandom.current().nextInt(100))
     * @return true when the Nanny should free the little this roll
     */
    public static boolean shouldFree(int score, int gate, int chancePercent,
                                     boolean onCooldown, IntSupplier rng) {
        if (score < gate)         return false;
        if (onCooldown)           return false;
        if (chancePercent <= 0)   return false;
        if (chancePercent >= 100) return true;
        return rng.getAsInt() < chancePercent;
    }
}
