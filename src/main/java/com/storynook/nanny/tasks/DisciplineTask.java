package com.storynook.nanny.tasks;

import com.storynook.Plugin;
import com.storynook.nanny.DisciplineDispatcher;
import com.storynook.nanny.NannyCareEngine;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import org.bukkit.entity.Player;

/**
 * Passive task: delegate Phase 5b discipline picks to the
 * {@link DisciplineDispatcher} (which uses behavior score, band thresholds,
 * stacking cap, and per-action cooldowns).
 *
 * <p>Priority 10 — the lowest of all registered tasks. The dispatcher itself
 * no-ops when no discipline is owed (score band {@code NONE}, praise grace,
 * or every candidate on cooldown), so it is safe for this task to "win"
 * arbitration whenever nothing more urgent is queued — the act() call is
 * essentially a free pulse in that case.
 *
 * <p>Extracted from {@code NannyCareEngine.tryDisciplineActions}. AI-tier
 * Nannies skip this task entirely; AI dispatches discipline via
 * {@code <PUNISH:...>} tags inside chat replies.
 */
public final class DisciplineTask implements NannyTask {

    static final int PRIORITY = 55;

    private final NannyCareEngine engine;
    @SuppressWarnings("unused")
    private final Plugin plugin;

    public DisciplineTask(Plugin plugin, NannyCareEngine engine) {
        this.plugin = plugin;
        this.engine = engine;
    }

    @Override
    public String id() {
        return "discipline";
    }

    @Override
    public Candidate evaluate(NannyEntity nanny, NannyData data, Player little) {
        if (engine == null) return null;
        // Discipline is decided in code for every chat tier (BASIC and AI): not everyone uses the
        // AI, and a local model may never send a <PUNISH:...> tag. The tags are only an extra.
        DisciplineDispatcher dispatcher = engine.getManager().getDisciplineDispatcher();
        if (dispatcher == null) return null;

        // Only a candidate when a punishment is owed AND one can be carried out now (the plan also
        // logs why not, once per change). Above house work and farming, below every real need, so
        // a little at the floor is no longer left unpunished while she tidies.
        if (dispatcher.plan(data, little, false).pick() == null) return null;
        return new Candidate(PRIORITY, little, little.getLocation(), "discipline");
    }

    @Override
    public Result act(NannyEntity nanny, NannyData data, Player little) {
        // Defensive — gates should already have filtered, but a guard avoids
        // an NPE if the arbiter dispatched and the engine was torn down between.
        if (engine == null) return Result.DONE;
        DisciplineDispatcher dispatcher = engine.getManager().getDisciplineDispatcher();
        if (dispatcher == null) return Result.DONE;
        dispatcher.pickAndEnactFromScore(data, little);
        return Result.DONE;
    }
}
