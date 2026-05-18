package com.storynook.nanny;

import java.util.Map;
import java.util.UUID;

import com.storynook.Plugin;
import com.storynook.PlayerStatsManagement.PlayerStats;

/**
 * Mood-keyed config lookups.
 *
 * <p>Reads keys of the form {@code Nanny_Punishment_Mood_<Tier>_<Suffix>}
 * from {@link Plugin#getGlobalConfig()}. CUSTOM mood maps to STRICT for
 * config purposes (CUSTOM has its own per-Nanny capability switches but
 * no mood-keyed config row — STRICT is the closest discipline-flavored
 * neighbor). When the punishing Nanny is missing (deleted, YAML lost),
 * {@link #resolveMoodOrFallback} returns STRICT and logs once at INFO.
 */
public final class MoodLookup {

    private MoodLookup() {}

    /**
     * Builds the flat config key for a (tier, suffix) pair.
     * Example: {@code (SWEET, "Overdose_Multiplier")} -> {@code "Nanny_Punishment_Mood_Sweet_Overdose_Multiplier"}.
     */
    public static String moodKey(NannyData.MoodTier tier, String suffix) {
        if (tier == null || tier == NannyData.MoodTier.CUSTOM) tier = NannyData.MoodTier.STRICT;
        String camel = tier.name().charAt(0) + tier.name().substring(1).toLowerCase();
        return "Nanny_Punishment_Mood_" + camel + "_" + suffix;
    }

    public static double readDouble(Map<String, Object> cfg, NannyData.MoodTier tier,
                                    String suffix, double fallback) {
        Object v = cfg.get(moodKey(tier, suffix));
        return (v instanceof Number) ? ((Number) v).doubleValue() : fallback;
    }

    public static int readInt(Map<String, Object> cfg, NannyData.MoodTier tier,
                              String suffix, int fallback) {
        Object v = cfg.get(moodKey(tier, suffix));
        return (v instanceof Number) ? ((Number) v).intValue() : fallback;
    }

    /**
     * Resolves the mood tier of the Nanny that imposed an active diaper-punishment
     * on this player. Returns STRICT if the player isn't punished, isn't tied to
     * a Nanny, or the Nanny no longer exists.
     */
    public static NannyData.MoodTier resolveMoodOrFallback(Plugin plugin, PlayerStats stats) {
        if (stats == null) return NannyData.MoodTier.STRICT;
        UUID nid = stats.getDiaperPunishmentNannyUUID();
        if (nid == null) return NannyData.MoodTier.STRICT;
        NannyManager mgr = plugin.getNannyManager();
        if (mgr == null) return NannyData.MoodTier.STRICT;
        NannyData data = mgr.getAllNannies().get(nid);
        if (data == null) {
            plugin.getLogger().info("[MoodLookup] punishing Nanny " + nid + " not found; falling back to STRICT");
            return NannyData.MoodTier.STRICT;
        }
        NannyData.MoodTier t = data.getMoodTier();
        return t == null ? NannyData.MoodTier.STRICT : t;
    }
}
