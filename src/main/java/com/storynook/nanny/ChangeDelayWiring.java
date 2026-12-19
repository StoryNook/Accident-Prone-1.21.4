package com.storynook.nanny;

import java.util.UUID;

import org.bukkit.entity.Player;

import com.storynook.Plugin;
import com.storynook.PlayerStatsManagement.PlayerStats;

/**
 * Game side of {@link ChangeDelay}: the change task asks {@link #waitMs} before it offers a change,
 * and a request for a change during the delay is answered with "not yet" and the time left.
 */
public final class ChangeDelayWiring {

    private ChangeDelayWiring() {}

    private static final ChangeDelay.Tracker TRACKER = new ChangeDelay.Tracker();

    private static int cfg(Plugin plugin, String key, int def) {
        Object v = plugin.getGlobalConfig().get(key);
        return v instanceof Number ? ((Number) v).intValue() : def;
    }

    /** The extra wait at this little's band, in minutes. */
    public static int delayMinutes(Plugin plugin, NannyData data, UUID little) {
        return ChangeDelay.delayMinutes(DisciplineDispatcher.bandOf(plugin, data, little),
                cfg(plugin, "Nanny_Behavior_Change_Delay_Minutes_Mild", 3),
                cfg(plugin, "Nanny_Behavior_Change_Delay_Minutes_Worst", 8));
    }

    private static ChangeDelay.Verdict verdict(Plugin plugin, NannyData data, PlayerStats stats, Player little,
                                               boolean needed, boolean stuck, long now) {
        UUID id = little.getUniqueId();
        long neededFor = TRACKER.neededFor(id, needed, now);
        boolean stern = data.getMoodTier() == NannyData.MoodTier.STRICT || data.getMoodTier() == NannyData.MoodTier.WARDEN;
        boolean delaying = stern && NannyPolicy.allows(data, Capability.DELAYED_CHANGE) && data.changeDelayActive(id, now);
        double rashAt = plugin.getRashSettings() == null ? 100.0 : plugin.getRashSettings().rashAt;
        boolean rash = stats != null && stats.getRashPoints() >= rashAt;
        boolean allow = Boolean.TRUE.equals(plugin.getGlobalConfig().get("Nanny_Behavior_Change_Delay_Allow_Rash"));
        return ChangeDelay.decide(delaying, stern, stuck, rash, allow, neededFor, effectiveDelayMs(plugin, data, stats, little, stuck));
    }

    /** The wait for her band, dropped while a little in a hyper-mess diaper is being attacked (see {@link ChangeDelay#dangerOverride}). */
    static long effectiveDelayMs(Plugin plugin, NannyData data, PlayerStats stats, Player little, boolean stuck) {
        return ChangeDelay.effectiveDelayMs(delayMinutes(plugin, data, little.getUniqueId()) * 60_000L,
                inHyperMessDanger(plugin, stats, little, stuck) , DangerListener.sinceHitMs(little.getUniqueId()));
    }

    /** Whether the diaper is at the hyper-mess stage (sagging on and a whole mess in it, or stuck). */
    static boolean inHyperMessDanger(Plugin plugin, PlayerStats stats, Player little, boolean stuck) {
        boolean sagOn = com.storynook.hypermess.SagDriver.on(plugin, stats);
        return ChangeDelay.hyperMessStage(sagOn, stats == null ? 0.0 : stats.getDiaperFullness(), stuck);
    }

    /** Milliseconds she still waits before the change that is needed now (0: change now). Logs when it ends early. */
    public static long waitMs(Plugin plugin, NannyData data, PlayerStats stats, Player little,
                              boolean needed, boolean stuck) {
        if (plugin == null || data == null || little == null) return 0L;
        try {
            ChangeDelay.Verdict v = verdict(plugin, data, stats, little, needed, stuck, System.currentTimeMillis());
            if (needed && (v.reason() == ChangeDelay.Reason.RASH || v.reason() == ChangeDelay.Reason.STUCK)
                    && data.changeDelayActive(little.getUniqueId(), System.currentTimeMillis())) {
                if (RELEASE_LOGGED.add(little.getUniqueId())) {
                    plugin.getLogger().info("[Discipline] delayed change for " + little.getName() + " ends early ("
                            + v.reason() + "): she changes them now");
                }
            } else if (v.waiting()) {
                RELEASE_LOGGED.remove(little.getUniqueId());
            }
            return v.waiting() ? v.remainingMs() : 0L;
        } catch (RuntimeException e) {
            return 0L;
        }
    }

    private static final java.util.Set<UUID> RELEASE_LOGGED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /**
     * The little asks for a change: when the delay is running the answer is not yet. Returns the
     * sentence with the time left in plain words, or null when she changes them as usual.
     */
    public static String notYetLine(Plugin plugin, NannyData data, Player little) {
        if (plugin == null || data == null || little == null) return null;
        try {
            PlayerStats stats = plugin.getPlayerStats(little.getUniqueId());
            long now = System.currentTimeMillis();
            UUID id = little.getUniqueId();
            if (!data.changeDelayActive(id, now)) return null;
            boolean needed = stats != null && (stats.getDiaperWetness() >= data.getChangeThreshold()
                    || stats.getDiaperFullness() >= data.getChangeThreshold());
            boolean stuck = plugin.getHypermessManager() != null && plugin.getHypermessManager().isStuck(little);
            ChangeDelay.Verdict v = verdict(plugin, data, stats, little, needed, stuck, now);
            long left = v.waiting() ? v.remainingMs() : 0L;
            if (!needed && v.waiting()) left = effectiveDelayMs(plugin, data, stats, little, stuck);   // asked early: the whole wait
            if (!v.waiting() && v.reason() != ChangeDelay.Reason.WAITING) return null;
            if (left <= 0) return null;
            String tail = " I will change you in " + ChangeDelay.remainingWords(left).replace("about ", "about ") + ".";
            switch (data.getMoodTier() == null ? NannyData.MoodTier.STRICT : data.getMoodTier()) {
                case WARDEN: return "Not yet, " + little.getName() + ". You wait." + tail;
                default:     return "Not yet, " + little.getName() + ". You can wait a little." + tail;
            }
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** One sentence for the AI prompt while the delay runs, or "". */
    public static String promptLine(Plugin plugin, NannyData data, Player little) {
        if (plugin == null || data == null || little == null) return "";
        long now = System.currentTimeMillis();
        if (!data.changeDelayActive(little.getUniqueId(), now)) return "";
        return "\n\nYou are delaying this little's diaper changes as a punishment: you will not change them yet "
                + "(about " + delayMinutes(plugin, data, little.getUniqueId()) + " more minutes). "
                + "Never promise a change or use the CARE change tag for them; tell them plainly it is not yet. "
                + "If they are stuck, soaked through or sore, you end the delay yourself.";
    }
}
