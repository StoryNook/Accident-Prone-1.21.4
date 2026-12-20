package com.storynook.nanny;

import java.util.UUID;

import org.bukkit.entity.Player;

import com.storynook.Plugin;
import com.storynook.PlayerStatsManagement.LaxMath;
import com.storynook.PlayerStatsManagement.PlayerStats;

/**
 * Game side of her laxative memory ({@link LaxRecord}, {@link LaxDosePlan}, {@link LaxTalk}):
 * writes a dose into her record, reads the state for talk, and answers the re-dose question for
 * the discipline code. Reads only what is in memory.
 */
public final class LaxWiring {

    private LaxWiring() {}

    public static boolean running(PlayerStats st) {
        return st != null && (st.getLaxEffectDuration() > 0 || st.getLaxEffectDelay() > 0);
    }

    static int gapMinutes(Plugin plugin) {
        Object v = plugin == null ? null : plugin.getGlobalConfig().get("Nanny_Behavior_Laxative_Redose_Gap_Minutes");
        return v instanceof Number ? ((Number) v).intValue() : LaxDosePlan.DEFAULT_GAP_MINUTES;
    }

    /** Nanny.Behavior.Laxative_Nanny_Max_Minutes in units: the most laxative time she herself will stack (never above Laxative.Max_Minutes). */
    public static int herCapUnits(Plugin plugin) {
        Object v = plugin == null ? null : plugin.getGlobalConfig().get("Nanny_Behavior_Laxative_Nanny_Max_Minutes");
        return LaxDosePlan.herCapUnits(v instanceof Number ? ((Number) v).intValue() : LaxMath.DEFAULT_NANNY_MAX_MINUTES);
    }

    /**
     * Why she may not give this little a laxative right now (any dose, first or repeat), or null: the
     * stacked time is already at her own cap. Where the little is does not matter.
     */
    public static String doseBlocker(Plugin plugin, NannyData data, Player little) {
        PlayerStats st = plugin == null ? null : plugin.getPlayerStats(little.getUniqueId());
        return LaxDosePlan.doseBlocker(st == null ? 0 : st.getLaxEffectDuration(), herCapUnits(plugin));
    }

    /** Called just BEFORE a dose is given: was an effect already running? */
    public static boolean wasRunning(Plugin plugin, Player little) {
        return running(plugin.getPlayerStats(little.getUniqueId()));
    }

    /**
     * Records a dose she gave (call right after the real dose, so the stats already hold the added
     * time under the real add-and-cap rule). Nothing is recorded when the dose had no effect (the
     * little has messing switched off).
     */
    public static void afterDose(Plugin plugin, NannyData data, Player little, LaxRecord.Why why, boolean wasRunning) {
        if (plugin == null || data == null || little == null) return;
        UUID id = little.getUniqueId();
        PlayerStats st = plugin.getPlayerStats(id);
        if (st == null || !st.getMessing() || !running(st)) return;
        long now = System.currentTimeMillis();
        LaxRecord rec = data.laxRecordFor(id);
        if (!wasRunning && rec.active()) rec.end(now);   // the earlier run was over: this one starts afresh
        rec.dose(now, why, st.getLaxEffectDelay(), st.getLaxEffectDuration());
        data.markDirty();
        plugin.getLogger().info("[Lax] " + data.getName() + " gave " + little.getName() + " a laxative (dose "
                + rec.doseCount() + ", " + why + "), expected to work about "
                + Math.max(1L, LaxMath.remainingMs(st.getLaxEffectDelay(), st.getLaxEffectDuration()) / 60_000L) + " min");
    }

    /**
     * Why she cannot give a dose right now, or null: her cap, and (when one still works) the gap since her last dose.
     * The one question the discipline ladder and the "use your diaper" order both ask before a dose.
     */
    public static String nextDoseBlocker(Plugin plugin, NannyData data, Player little) {
        String doseWhy = doseBlocker(plugin, data, little);
        if (doseWhy != null) return doseWhy;
        return wasRunning(plugin, little) ? redoseBlocker(plugin, data, little) : null;
    }

    /** Why she cannot add another dose to the one that works now, or null. */
    public static String redoseBlocker(Plugin plugin, NannyData data, Player little) {
        String place = doseBlocker(plugin, data, little);
        if (place != null) return place;
        PlayerStats st = plugin.getPlayerStats(little.getUniqueId());
        LaxRecord rec = data.getLaxRecord(little.getUniqueId());
        return LaxDosePlan.redoseBlocker(System.currentTimeMillis(), rec == null ? 0L : rec.lastDoseMs(),
                LaxDosePlan.gapMs(gapMinutes(plugin)), st == null ? 0 : st.getLaxEffectDuration(), herCapUnits(plugin));
    }

    /** Her state for talk: what she recorded against what the stats really show. */
    public static LaxTalk.State state(Plugin plugin, NannyData data, Player little) {
        if (plugin == null || data == null || little == null) return LaxTalk.State.NONE;
        PlayerStats st = plugin.getPlayerStats(little.getUniqueId());
        return LaxTalk.stateOf(data.getLaxRecord(little.getUniqueId()), System.currentTimeMillis(),
                st == null ? 0 : st.getLaxEffectDelay(), st == null ? 0 : st.getLaxEffectDuration());
    }

    /** Puts what the prompt needs about her laxative into the facts (a state of NONE when there is nothing to say). */
    public static void fill(PromptFacts f, Plugin plugin, NannyData data, Player little) {
        f.laxState = state(plugin, data, little);
        if (f.laxState == LaxTalk.State.NONE) return;
        long now = System.currentTimeMillis();
        LaxRecord rec = data.getLaxRecord(little.getUniqueId());
        PlayerStats st = plugin.getPlayerStats(little.getUniqueId());
        f.laxDoses = rec.doseCount();
        f.laxMinutesAgo = rec.minutesSinceFirst(now);
        f.laxMinutesLeft = st == null ? 0 : (LaxMath.remainingMs(st.getLaxEffectDelay(), st.getLaxEffectDuration()) + 59_999L) / 60_000L;
        f.laxPunishment = rec.why() == LaxRecord.Why.PUNISHMENT;
    }

    private static final LineGate TALK_GATE = new LineGate();
    /** She does not bring the laxative up to the same little more than this often in written lines. */
    private static final long TALK_EVERY_MS = 4L * 60_000L;

    /**
     * The written-tier category she should say now about her laxative, or null: a cue, her mood
     * allows it (see {@link LaxTalk#mayMention}) and the line gate has not been used lately. Claims the gate.
     */
    public static String writtenCategory(Plugin plugin, NannyData data, Player little, boolean asked, String eventCategory,
                                         boolean pottyRequest) {
        LaxTalk.State state = state(plugin, data, little);
        if (!LaxTalk.speak(data.getMoodTier(), state, asked, eventCategory, pottyRequest)) return null;
        if (!TALK_GATE.claim(data.getNannyUUID() + ":" + little.getUniqueId(), System.currentTimeMillis(), TALK_EVERY_MS)) return null;
        return LaxTalk.category(state);
    }
}
