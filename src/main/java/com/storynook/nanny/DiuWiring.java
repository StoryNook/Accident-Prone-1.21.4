package com.storynook.nanny;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.entity.Player;

import com.storynook.Event_Listeners.Diuretic;
import com.storynook.Plugin;
import com.storynook.PlayerStatsManagement.DiureticMath;
import com.storynook.PlayerStatsManagement.PlayerStats;

/**
 * Game side of her diuretic doses ({@link DiuDosePlan}): the cap and gap checks, the dose itself and the log. It mirrors
 * {@link LaxWiring} but keeps only the time of her last dose (memory only; after a restart she may dose again at once).
 * She needs no item: the dose goes through {@link Diuretic#applyDose}, the same path as eating one.
 */
public final class DiuWiring {

    private DiuWiring() {}

    /** Nanny:little -> when she last gave a diuretic. */
    private static final Map<String, Long> lastDose = new ConcurrentHashMap<>();

    private static int cfgInt(Plugin plugin, String key, int def) {
        Object v = plugin == null ? null : plugin.getGlobalConfig().get(key);
        return v instanceof Number ? ((Number) v).intValue() : def;
    }

    private static String key(NannyData data, Player little) {
        return data.getNannyUUID() + ":" + little.getUniqueId();
    }

    public static boolean running(PlayerStats st) {
        return st != null && (st.getDurEffectDuration() > 0 || st.getDurEffectDelay() > 0);
    }

    /** Nanny.Behavior.Diuretic_Nanny_Max_Minutes in units (never above Diuretic.Max_Minutes). */
    public static int herCapUnits(Plugin plugin) {
        return DiuDosePlan.herCapUnits(cfgInt(plugin, "Nanny_Behavior_Diuretic_Nanny_Max_Minutes", DiureticMath.DEFAULT_NANNY_MAX_MINUTES));
    }

    /** Nanny:little pairs for whom she gave a diuretic that may still work (every one of hers is a punishment dose). */
    private static final java.util.Set<String> given = ConcurrentHashMap.newKeySet();

    /** True while a diuretic this Nanny gave still works on the little (counts as a punishment running). */
    public static boolean punishmentActive(Plugin plugin, NannyData data, Player little) {
        String k = key(data, little);
        if (!given.contains(k)) return false;
        if (running(plugin.getPlayerStats(little.getUniqueId()))) return true;
        given.remove(k);
        return false;
    }

    /** Why she may not give a diuretic right now (switched off, her cap, the gap since her last one), or null. */
    public static String nextDoseBlocker(Plugin plugin, NannyData data, Player little) {
        return blocker(plugin, data, little, false);
    }

    /**
     * As above; {@code ignoreGap} waives the gap between her doses (the burst, see DiaperOrderLaxative#burst), never the cap.
     */
    public static String blocker(Plugin plugin, NannyData data, Player little, boolean ignoreGap) {
        if (!Diuretic.isEnabled(plugin)) return "diuretics are switched off";
        PlayerStats st = plugin.getPlayerStats(little.getUniqueId());
        if (st == null) return "no stats";
        int dur = st.getDurEffectDuration();
        if (ignoreGap || !running(st)) return DiuDosePlan.doseBlocker(dur, herCapUnits(plugin));
        Long last = lastDose.get(key(data, little));
        return DiuDosePlan.redoseBlocker(System.currentTimeMillis(), last == null ? 0L : last,
                LaxDosePlan.gapMs(cfgInt(plugin, "Nanny_Behavior_Diuretic_Redose_Gap_Minutes", LaxDosePlan.DEFAULT_GAP_MINUTES)),
                dur, herCapUnits(plugin));
    }

    /** For the ladder: the little's wetting side is off for the server (Accidents or Diapers), or the dose blockers. */
    public static String ladderBlocker(Plugin plugin, NannyData data, Player little) {
        java.util.Map<String, Object> gc = plugin.getGlobalConfig();
        if (!Boolean.TRUE.equals(gc.get("Accidents")) || !Boolean.TRUE.equals(gc.get("Diapers"))) return "accidents are off";
        PlayerStats st = plugin.getPlayerStats(little.getUniqueId());
        if (st == null) return "no stats";
        if (!st.getOptin()) return "they have not opted in";
        return nextDoseBlocker(plugin, data, little);
    }

    /** Gives one dose if the checks pass. True when given. */
    public static boolean give(Plugin plugin, NannyData data, Player little, boolean ignoreGap) {
        if (plugin == null || data == null || little == null) return false;
        if (blocker(plugin, data, little, ignoreGap) != null) return false;
        Diuretic.applyDose(plugin, little, DiureticMath.DOSE_ITEM);
        lastDose.put(key(data, little), System.currentTimeMillis());
        given.add(key(data, little));
        PlayerStats st = plugin.getPlayerStats(little.getUniqueId());
        plugin.getLogger().info("[Diuretic] " + data.getName() + " gave " + little.getName() + " a diuretic, about "
                + Math.max(1, (st.getDurEffectDelay() + st.getDurEffectDuration()) / 30) + " min of effect now");
        return true;
    }
}
