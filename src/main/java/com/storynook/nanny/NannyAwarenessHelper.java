package com.storynook.nanny;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import org.bukkit.Location;
import org.bukkit.entity.Player;

import com.storynook.Plugin;
import com.storynook.Integrations.events.ActionId;

/**
 * Single try/catch-wrapped entry point for the four awareness features.
 *
 * <p>Toilet hooks (onToiletSuccess / onToiletFalseAlarm / onToiletBlocked)
 * iterate every active Nanny watching the little, fire the matching action ID,
 * log to the per-Nanny event log, and broadcast a mood-keyed line.
 *
 * <p>Change hooks (onChangeInterrupted / onChangeSucceeded) operate on the
 * single Nanny that was driving the change (ChangeTask already has the
 * NannyData reference) — they don't fan out across all watchers.
 *
 * <p>Every public method is wrapped in {@code try/catch (Throwable)} so a
 * NannyManager NPE or chat-engine failure cannot break the toilet, change,
 * or punishment pipelines. Matches the pattern at HandleAccident.java:192-221.
 */
public final class NannyAwarenessHelper {

    private NannyAwarenessHelper() {}

    private static final Random rng = new Random();

    // ------------------------------------------------------------------
    // Pure helpers (unit-tested)
    // ------------------------------------------------------------------

    /**
     * True if the refusal-mode unlock condition is met. {@code "both100"} requires
     * both stats at 100; any other value (default {@code "any100"}) requires either.
     */
    public static boolean isRefusalUnlocked(double wetness, double fullness, String mode) {
        if ("both100".equals(mode)) return wetness >= 100 && fullness >= 100;
        return wetness >= 100 || fullness >= 100;
    }

    /**
     * Rounds a fractional overdose multiplier into an integer dose count.
     * Fractional part has {@code frac} probability of becoming an extra dose.
     */
    public static int roundOverdoseDoses(double multiplier, Random random) {
        if (multiplier <= 0) return 0;
        int whole = (int) multiplier;
        double frac = multiplier - whole;
        if (frac > 0 && random.nextDouble() < frac) whole++;
        return whole;
    }

    // ------------------------------------------------------------------
    // Toilet hooks
    // ------------------------------------------------------------------

    public static void onToiletSuccess(Plugin plugin, Player little, boolean isBladder) {
        UseDiaperOrderWiring.onToiletUsed(plugin, little);   // a toilet visit ends any "use your diaper" order
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("toilet_success",
                    com.storynook.debug.TestNames.of(little),
                    "kind", isBladder ? "bladder" : "bowel");
        }
        try {
            if (!Boolean.TRUE.equals(plugin.getGlobalConfig().get("Nanny_Toilet_Awareness_enabled"))) return;
            NannyManager mgr = plugin.getNannyManager();
            if (mgr == null) return;
            for (NannyData data : eligibleNannies(plugin, little)) {
                NannyEventLog log = mgr.getEventLog(data.getNannyUUID());
                if (log != null) log.log(NannyEventLog.NannyEventType.WARD_USED_TOILET,
                        little.getUniqueId(), isBladder ? "bladder" : "bowels");
                NannyChatEngine ce = mgr.getChatEngine();
                if (ce != null && !PermissionWiring.scoldedRecently(data.getNannyUUID(), little.getUniqueId()))
                    ce.speakIfNearby(little, "toilet_success", "toilet:success",
                        60_000L, NannyChatEngine.PRI_CARE);
            }
        } catch (Throwable ignored) {}
    }

    public static void onToiletFalseAlarm(Plugin plugin, Player little) {
        try {
            plugin.getIntegrationsBus().fire(little, ActionId.TOILET_FALSE_ALARM, little, Map.of());
            if (!Boolean.TRUE.equals(plugin.getGlobalConfig().get("Nanny_Toilet_Awareness_enabled"))) return;
            NannyManager mgr = plugin.getNannyManager();
            if (mgr == null) return;
            for (NannyData data : eligibleNannies(plugin, little)) {
                NannyEventLog log = mgr.getEventLog(data.getNannyUUID());
                if (log != null) log.log(NannyEventLog.NannyEventType.WARD_TOILET_FALSE_ALARM,
                        little.getUniqueId(), "");
                NannyChatEngine ce = mgr.getChatEngine();
                if (ce != null) ce.speakIfNearby(little, "toilet_false_alarm", "toilet:falsealarm",
                        120_000L, NannyChatEngine.PRI_CARE);
            }
        } catch (Throwable ignored) {}
    }

    public static void onToiletBlocked(Plugin plugin, Player little) {
        try {
            plugin.getIntegrationsBus().fire(little, ActionId.TOILET_BLOCKED, little, Map.of());
            if (!Boolean.TRUE.equals(plugin.getGlobalConfig().get("Nanny_Toilet_Awareness_enabled"))) return;
            NannyManager mgr = plugin.getNannyManager();
            if (mgr == null) return;
            for (NannyData data : eligibleNannies(plugin, little)) {
                NannyEventLog log = mgr.getEventLog(data.getNannyUUID());
                if (log != null) log.log(NannyEventLog.NannyEventType.WARD_TOILET_BLOCKED,
                        little.getUniqueId(), "");
                NannyChatEngine ce = mgr.getChatEngine();
                if (ce != null) ce.speakIfNearby(little, "toilet_blocked_punishment", "toilet:blocked",
                        30_000L, NannyChatEngine.PRI_DISCIPLINE);
            }
        } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------
    // Change hooks
    // ------------------------------------------------------------------

    public static void onChangeSucceeded(Plugin plugin, NannyData data, UUID littleId) {
        try {
            if (data == null || littleId == null) return;
            data.getConsecutiveInterruptedChanges().remove(littleId);
            data.getInChangeRefusal().remove(littleId);
            data.markDirty();
        } catch (Throwable ignored) {}
    }

    public static void onChangeInterrupted(Plugin plugin, NannyData data, Player little) {
        try {
            if (data == null || little == null) return;
            UUID littleId = little.getUniqueId();
            int count = data.getConsecutiveInterruptedChanges().merge(littleId, 1, Integer::sum);

            plugin.getIntegrationsBus().fire(little, ActionId.CHANGE_INTERRUPTED, little,
                    Map.of("count", count));
            NannyManager mgr = plugin.getNannyManager();
            if (mgr != null) {
                NannyEventLog log = mgr.getEventLog(data.getNannyUUID());
                if (log != null) log.log(NannyEventLog.NannyEventType.CHANGE_INTERRUPTED,
                        littleId, "count=" + count);
            }
            int commentStart = ((Number) plugin.getGlobalConfig()
                    .getOrDefault("Nanny_Interrupted_Change_Comment_Start_At", 3)).intValue();
            if (count >= commentStart && mgr != null) {
                NannyChatEngine ce = mgr.getChatEngine();
                if (ce != null) ce.speakIfNearby(little, "change_interrupted_comment",
                        "change:interrupted:" + count, 30_000L, NannyChatEngine.PRI_CARE,
                        /* bypassMinGap= */ true);
            }

            int moodThreshold = moodInterruptThreshold(plugin, data);
            if (count >= moodThreshold) {
                Boolean already = data.getInChangeRefusal().get(littleId);
                if (already == null || !already) {
                    data.getInChangeRefusal().put(littleId, true);
                    if (mgr != null) {
                        NannyChatEngine ce = mgr.getChatEngine();
                        if (ce != null) ce.speakIfNearby(little, "change_refused_entering",
                                "change:refused:enter", 0L, NannyChatEngine.PRI_DISCIPLINE);
                    }
                }
            }
            data.markDirty();
        } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------
    // Private helpers
    // ------------------------------------------------------------------

    private static int moodInterruptThreshold(Plugin plugin, NannyData data) {
        NannyData.MoodTier t = data.getMoodTier();
        if (t == null) t = NannyData.MoodTier.STRICT;
        if (t == NannyData.MoodTier.CUSTOM) t = NannyData.MoodTier.STRICT;
        String key = "Nanny_Interrupted_Change_" + t.name().charAt(0)
                + t.name().substring(1).toLowerCase() + "_Threshold";
        Object v = plugin.getGlobalConfig().get(key);
        return (v instanceof Number) ? ((Number) v).intValue() : 999;
    }

    private static List<NannyData> eligibleNannies(Plugin plugin, Player little) {
        List<NannyData> out = new ArrayList<>();
        NannyManager mgr = plugin.getNannyManager();
        if (mgr == null) return out;
        int radius = 30;
        Object r = plugin.getGlobalConfig().get("Nanny_Chat_Local_Radius");
        if (r instanceof Number) radius = ((Number) r).intValue();
        double radSq = (double) radius * radius;
        for (NannyEntity ent : mgr.getActiveNannies().values()) {
            NannyData d = ent.getData();
            boolean watches = d.getOwnerUUID().equals(little.getUniqueId())
                    || d.getLittles().contains(little.getUniqueId());
            if (!watches) continue;
            Location here = ent.getLocation();
            if (here == null || here.getWorld() == null) continue;
            if (!here.getWorld().equals(little.getWorld())) continue;
            if (here.distanceSquared(little.getLocation()) > radSq) continue;
            out.add(d);
        }
        return out;
    }
}
