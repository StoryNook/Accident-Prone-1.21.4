package com.storynook.nanny;

import java.util.Map;

/**
 * Pure rule: may a little stay in plain underwear, or does she put them in a diaper?
 *
 * <p>With the rule on, a little whose behaviour score is at or above the number set for her
 * mood is trusted to stay in underwear. Below it, or while a diaper is being forced (punishment,
 * or a harsh diaper from provided supplies), she diapers them as she always did.
 */
public final class UnderwearPolicy {

    private UnderwearPolicy() {}

    /** The settings, read once from config. */
    public record Settings(boolean enabled, int sweet, int caring, int strict, int warden) {
        /** The defaults of config.yml: gentle moods trust anybody, stricter ones want a good record. */
        public static Settings defaults() {
            return new Settings(true, 0, 0, 10, 25);
        }

        /** Score needed for a mood; a custom or unknown mood counts as strict. */
        public int minScore(NannyData.MoodTier tier) {
            if (tier == null) return strict;
            return switch (tier) {
                case SWEET -> sweet;
                case CARING -> caring;
                case WARDEN -> warden;
                case STRICT, CUSTOM -> strict;
            };
        }
    }

    /** Reads the settings from the plugin's flat global config map (missing keys use the defaults). */
    public static Settings fromConfig(Map<String, Object> cfg) {
        Settings d = Settings.defaults();
        if (cfg == null) return d;
        return new Settings(
                !Boolean.FALSE.equals(cfg.getOrDefault("Nanny_Underwear_Allowed_Enabled", d.enabled())),
                num(cfg.get("Nanny_Underwear_Allowed_Min_Score_Sweet"), d.sweet()),
                num(cfg.get("Nanny_Underwear_Allowed_Min_Score_Caring"), d.caring()),
                num(cfg.get("Nanny_Underwear_Allowed_Min_Score_Strict"), d.strict()),
                num(cfg.get("Nanny_Underwear_Allowed_Min_Score_Warden"), d.warden()));
    }

    private static int num(Object o, int fallback) {
        return o instanceof Number n ? n.intValue() : fallback;
    }

    /** True when the little may stay in underwear and she should not put a diaper on them. */
    public static boolean mayStayInUnderwear(Settings s, NannyData.MoodTier tier, int behaviourScore,
                                             boolean diaperForced) {
        if (s == null || !s.enabled()) return false;
        if (diaperForced) return false;
        return behaviourScore >= s.minScore(tier);
    }
}
