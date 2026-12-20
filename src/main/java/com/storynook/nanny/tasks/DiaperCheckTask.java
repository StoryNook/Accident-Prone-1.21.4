package com.storynook.nanny.tasks;

import com.storynook.Plugin;
import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.nanny.DiaperCheckPlan;
import com.storynook.nanny.DiaperCheckResult;
import com.storynook.nanny.DiaperCheckWiring;
import com.storynook.nanny.NannyCareEngine;
import com.storynook.nanny.NannyChatEngine;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import org.bukkit.entity.Player;

/**
 * Care task: she walks to a little, looks at them and checks their diaper the way a caregiver does
 * (the same numbers and the same words on the screen as the {@code /check} command and the sneak
 * right-click, see {@code Plugin#diaperStateText}; the checked little sees the same "just checked
 * you" title), then says a short line for what she found. When a check is due is decided by
 * {@link DiaperCheckPlan} (pure, no AI); the line is written (nanny_messages.yml, per mood), and the
 * AI tier may phrase it when there was something to clean up.
 *
 * <p>Priority 56: above discipline (55), house work, farming and the idle behaviour, and below every
 * real need (equipping, drinking, feeding, changing, carrying). A little who asked to be checked gets 85, just below
 * the 95 of a requested change.
 *
 * <p>What the check finds out is kept in {@link DiaperCheckWiring}: the change task then changes the
 * little by her usual rules (threshold, punishment delay, hyper mess wait, underwear policy).
 */
public final class DiaperCheckTask implements NannyTask {

    static final int PRIORITY = 56;
    static final int PRIORITY_ASKED = 85;

    private final NannyCareEngine engine;
    private final Plugin plugin;
    /** What she last said about each little's check, so the same result is not announced again and again. */
    private final com.storynook.nanny.DiaperCheckSpeech speech = new com.storynook.nanny.DiaperCheckSpeech();

    public DiaperCheckTask(Plugin plugin, NannyCareEngine engine) {
        this.plugin = plugin;
        this.engine = engine;
    }

    @Override
    public String id() {
        return "diaper_check";
    }

    @Override
    public boolean holdsGaze() {
        return true;
    }

    @Override
    public Candidate evaluate(NannyEntity nanny, NannyData data, Player little) {
        if (engine == null || plugin == null || data == null || !data.isDiaperChecks()) return null;
        DiaperCheckWiring wiring = engine.getDiaperChecks();
        if (wiring == null) return null;
        PlayerStats stats = plugin.getPlayerStats(little.getUniqueId());
        if (stats == null) return null;
        DiaperCheckPlan.Verdict v = wiring.verdict(nanny, data, little, stats);
        if (!v.check()) return null;
        return new Candidate(v == DiaperCheckPlan.Verdict.DUE_ASKED ? PRIORITY_ASKED : PRIORITY,
                little, little.getLocation(), "diaper_check");
    }

    @Override
    public Result act(NannyEntity nanny, NannyData data, Player little) {
        if (engine == null || plugin == null) return Result.DONE;
        DiaperCheckWiring wiring = engine.getDiaperChecks();
        PlayerStats stats = plugin.getPlayerStats(little.getUniqueId());
        if (wiring == null || stats == null) return Result.DONE;
        // Walking over took a while: check that it is still the moment for it.
        DiaperCheckPlan.Verdict verdict = wiring.verdict(nanny, data, little, stats);
        if (!verdict.check()) return Result.DONE;

        nanny.faceLocation(little.getEyeLocation());

        int wet = (int) stats.getDiaperWetness();
        int mess = (int) stats.getDiaperFullness();
        int type = (int) stats.getUnderwearType();
        DiaperCheckResult.Result result = DiaperCheckResult.classify(wet, mess, type);
        boolean changeDue = DiaperCheckResult.needsChange(wet, mess, data.getChangeThreshold());

        // The same effect on the little as when a caregiver checks them (title: "<name> just checked you").
        plugin.noteCheckedByNanny(data.getName(), little);

        DiaperCheckPlan.Reason why = wiring.recordCheck(data, little, stats, result, changeDue);

        String decision = decision(data, stats, result, changeDue);
        plugin.getLogger().info("[DiaperCheck] " + data.getName() + " checked " + little.getName() + ": "
                + result.name() + " (wet=" + wet + " mess=" + mess + " type=" + type + ") reason="
                + (why == null ? "interval" : why.name()) + " -> " + decision);
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("diaper_check", com.storynook.debug.TestNames.of(little),
                    "nanny", data.getName(), "result", result.name(),
                    "reason", why == null ? "interval" : why.name(), "decision", decision);
        }

        NannyChatEngine ce = engine.getManager().getChatEngine();
        // A little who held it after she said "use your diaper": one scolding replaces the normal check line.
        boolean scolded = false;
        try {
            scolded = com.storynook.nanny.UseDiaperOrderWiring.atCheck(plugin, nanny, data, little, stats,
                    !CarryTask.holding(little), ce);
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[DiaperOrder] judging failed: " + e);
        }
        if (scolded) return Result.DONE;
        boolean speak = speech.claim(data.getNannyUUID() + ":" + little.getUniqueId(), result, System.currentTimeMillis(),
                verdict == DiaperCheckPlan.Verdict.DUE_ASKED);
        if (!speak) {
            plugin.getLogger().info("[DiaperCheck] " + data.getName() + " stays silent: same result as her last check of " + little.getName());
        } else if (ce != null) {
            ce.speakCheckResult(nanny, data, little, result.category, result.soiled());
        }
        return Result.DONE;
    }

    /** What her care rules do with the result, in a few words (for the log). */
    private static String decision(NannyData data, PlayerStats stats, DiaperCheckResult.Result result, boolean changeDue) {
        if (stats.isDiaperPunishment()) {
            return changeDue ? "diaper punishment: her punishment change rules decide" : "diaper punishment: nothing to change yet";
        }
        if (changeDue) return "change due at threshold " + data.getChangeThreshold() + ": change task takes it from here";
        if (result == DiaperCheckResult.Result.UNDERWEAR_ACCIDENT) return "accident in underwear: below the change threshold, her underwear rules decide";
        return result.soiled() ? "below the change threshold: no change yet" : "nothing to do";
    }
}
