package com.storynook.nanny;

import java.util.Locale;
import java.util.Set;

/**
 * Pure decision: where does a Nanny get the water, food or diaper she is about to use?
 * No Bukkit imports so it can be unit-tested directly.
 *
 * <p>"Harsh" means a drink or food carrying a laxative, or a diaper that is binding or cursed.
 */
public final class SupplyPolicy {

    private SupplyPolicy() {}

    public enum Source { OWN, PROVIDED, PROVIDED_HARSH, NONE }

    public enum HarshDiaper { BINDING, CURSED }

    public static Source choose(String mood, boolean enabled, Set<String> providingMoods,
                                boolean hasOwn, int score, int harshBelowScore,
                                boolean harshAllowed) {
        String m = mood == null ? null : mood.toUpperCase(Locale.ROOT);
        boolean provides = enabled && m != null && providingMoods != null
                && providingMoods.contains(m);
        if (provides && harshAllowed && score < harshBelowScore) return Source.PROVIDED_HARSH;
        if (hasOwn) return Source.OWN;
        if (!provides) return Source.NONE;
        if (harshAllowed && "WARDEN".equals(m)) return Source.PROVIDED_HARSH;
        return Source.PROVIDED;
    }

    /**
     * Which kind of harsh diaper to conjure. {@code configValue} is binding, cursed or random
     * (any case; unknown or null means binding). Cursed only when {@code cursedPossible}.
     */
    public static HarshDiaper harshDiaper(String configValue, boolean cursedPossible, boolean coin) {
        String v = configValue == null ? "" : configValue.trim().toLowerCase(Locale.ROOT);
        boolean wantsCursed = v.equals("cursed") || (v.equals("random") && coin);
        return (wantsCursed && cursedPossible) ? HarshDiaper.CURSED : HarshDiaper.BINDING;
    }
}
