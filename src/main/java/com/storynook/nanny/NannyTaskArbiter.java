package com.storynook.nanny;

import com.storynook.nanny.tasks.Candidate;
import com.storynook.nanny.tasks.NannyTask;
import com.storynook.nanny.tasks.Result;
import com.storynook.nanny.tasks.TransientTask;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/**
 * Owns task selection and navigation gating for one Nanny. Built incrementally —
 * this skeleton just holds the registered-tasks list and reports idle state. See
 * docs/superpowers/specs/2026-05-16-nanny-task-dispatch-design.md.
 */
public class NannyTaskArbiter {

    private final List<NannyTask> registered = new ArrayList<>();
    private final List<TransientTask> transients = new ArrayList<>();
    private NannyNavigator navigator;

    public void register(NannyTask task) {
        registered.add(task);
    }

    /**
     * Inject the per-Nanny navigator. Set once per Nanny when its arbiter is wired —
     * NannyManager creates the navigator after the NPC entity exists, so the
     * constructor-injection alternative would order this badly.
     */
    public void setNavigator(NannyNavigator nav) {
        this.navigator = nav;
    }

    /**
     * True iff Nanny is in the same world as activeTask.target AND within the
     * task's actionRangeBlocks. Targetless tasks (e.g. RecycleCursedPantsTask)
     * are always "in range" — they act immediately. Returns false when no
     * activeTask is set.
     */
    public boolean withinActionRange(NannyEntity nanny) {
        if (activeTask == null) return false;
        Location target = activeTask.target();
        if (target == null) return true;
        Location here = nanny == null ? null : nanny.getLocation();
        if (here == null) return false;
        if (here.getWorld() == null || target.getWorld() == null) return false;
        if (!here.getWorld().equals(target.getWorld())) return false;
        double range = activeTask.task().actionRangeBlocks();
        return here.distanceSquared(target) <= range * range;
    }

    /**
     * Issue navigation toward the active task's target. No-op when activeTask is
     * null, has no target, or the navigator has not been wired. Uses the existing
     * isNavigatingToward no-thrash guard so re-issuing every tick is safe.
     */
    public void navigateToActiveTarget() {
        if (activeTask == null) return;
        if (activeTask.target() == null) return;
        if (navigator == null) return;
        if (!navigator.isNavigatingToward(activeTask.target(), 3.0)) {
            navigator.navigateTo(activeTask.target());
        }
    }

    public void injectReactive(NannyTask task, int ttlTicks) {
        transients.add(new TransientTask(task, ttlTicks));
    }

    /**
     * Decrement all transient TTLs by 1; remove expired. Also sweep expired entries from
     * the failure-cooldown map (otherwise entries for targets that stopped producing
     * candidates — e.g. little walked away, washer broken — would sit forever). Call once
     * per arbiter tick.
     */
    public void tickTransientTTL() {
        for (TransientTask t : transients) t.decrement();
        transients.removeIf(TransientTask::expired);
        failureCooldown.entrySet().removeIf(e -> e.getValue() <= System.currentTimeMillis());
    }

    /** Package-private test accessor — current size of the failure-cooldown map. */
    int failureCooldownSize() {
        return failureCooldown.size();
    }

    public List<NannyTask> registered() {
        return List.copyOf(registered);
    }

    /** True when no activeTask is set. The next tickFor will rebuild candidates from scratch. */
    public boolean isIdle() {
        return activeTask == null;
    }

    /**
     * Per-Nanny active-task reference. In-memory only — re-evaluated on server
     * restart, which is correct (don't try to resume a half-walked path that
     * may no longer be reachable).
     */
    public record ActiveTaskRef(NannyTask task, Player little, Location target, int priority) {}

    private ActiveTaskRef activeTask;

    public String activeTaskId() { return activeTask == null ? null : activeTask.task().id(); }

    /** Current activeTask reference (may be null if idle). Consumed by Phase E nav integration. */
    public ActiveTaskRef getActiveTask() { return activeTask; }

    /** Package-private test accessor — current activeTask target (may be null). */
    Location getActiveTarget() { return activeTask == null ? null : activeTask.target(); }

    /** Package-private test accessor — current activeTask priority, or -1 if idle. */
    int getActivePriority() { return activeTask == null ? -1 : activeTask.priority(); }

    /**
     * Apply the hybrid latch rule against a sorted candidate list. Mutates activeTask.
     *
     * Rules in order:
     *   1. No activeTask → switch to winner.
     *   2. No winner → clear activeTask.
     *   3. winner.priority > activeTask.priority → PREEMPT.
     *   4. winner is same task + same target as activeTask → stay (refresh).
     *   5. activeTask still in candidates (same priority tier or below) → stay.
     *   6. activeTask no longer in candidates → switch.
     */
    public void applyLatch(List<ScoredCandidate> sorted) {
        if (sorted.isEmpty()) {
            ActiveTaskRef previous = activeTask;
            activeTask = null;
            logTaskEnd(previous, "cleared");
            return;
        }
        ScoredCandidate winner = sorted.get(0);

        if (activeTask == null) {
            ActiveTaskRef previous = activeTask;
            activeTask = toActive(winner);
            logTaskEnd(previous, "replaced");
            return;
        }
        if (winner.priority() > activeTask.priority()) {
            ActiveTaskRef previous = activeTask;
            activeTask = toActive(winner);
            if (isDifferentTask(previous, activeTask)) {
                logTaskEnd(previous, "replaced");
            }
            return;
        }
        // Same task & same target as activeTask → stay. Do NOT overwrite activeTask with the
        // winner's (possibly lower) priority — that would weaken the preemption barrier for
        // the next tick. Only refresh the little reference if it has changed.
        if (winner.task().id().equals(activeTask.task().id())
                && sameTarget(winner.candidate().target(), activeTask.target())) {
            Player winnerLittle = winner.little();
            if (winnerLittle != activeTask.little()) {
                activeTask = new ActiveTaskRef(
                        activeTask.task(), winnerLittle, activeTask.target(), activeTask.priority());
            }
            return;
        }
        // Incumbent still present in the sorted list → stay (refreshing target only).
        // The matching candidate may have a different target than activeTask.target (e.g.
        // little walked to a different ChangingTable); preserve priority + little but refresh
        // target so navigation points at the current intended block.
        for (ScoredCandidate sc : sorted) {
            if (sc.task().id().equals(activeTask.task().id())
                    && (activeTask.little() == null
                        || (sc.little() != null && sc.little().getUniqueId().equals(activeTask.little().getUniqueId())))) {
                activeTask = new ActiveTaskRef(activeTask.task(), activeTask.little(),
                        sc.candidate().target(), activeTask.priority());
                return;
            }
        }
        // Incumbent gone → take winner
        ActiveTaskRef previous = activeTask;
        activeTask = toActive(winner);
        if (isDifferentTask(previous, activeTask)) {
            logTaskEnd(previous, "replaced");
        }
    }

    /**
     * True when the two references point at genuinely different work — a different
     * task id, or the same task bound to a different little. Used to decide whether
     * a latch switch ends the incumbent task (result "replaced") or is just a
     * re-selection of the very same task.
     */
    private static boolean isDifferentTask(ActiveTaskRef a, ActiveTaskRef b) {
        if (a == null || b == null) return a != b;
        if (!a.task().id().equals(b.task().id())) return true;
        return a.little() != b.little();
    }

    /**
     * Write the "nanny_task_end" line for a task that left the active slot without
     * going through applyActResult (dropped or replaced by applyLatch). No-op when
     * there was no previous task or the event log is disabled.
     */
    private void logTaskEnd(ActiveTaskRef old, String result) {
        if (old == null) return;
        if (!com.storynook.debug.TestEvents.isEnabled()) return;
        com.storynook.debug.TestEvents.event("nanny_task_end",
                com.storynook.debug.TestNames.of(old.little()),
                "task", old.task().id(),
                "result", result);
    }

    private ActiveTaskRef toActive(ScoredCandidate sc) {
        ActiveTaskRef ref = new ActiveTaskRef(sc.task(), sc.little(), sc.candidate().target(), sc.priority());
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("nanny_task_start",
                    com.storynook.debug.TestNames.of(sc.little()),
                    "task", sc.task().id(),
                    "priority", String.valueOf(sc.priority()));
        }
        return ref;
    }

    private static boolean sameTarget(Location a, Location b) {
        if (a == null && b == null) return true;
        if (a == null || b == null) return false;
        if (a.getWorld() != b.getWorld()) return false;
        return a.distanceSquared(b) < 1.0;
    }

    /**
     * Process the Result of activeTask.act(). Mutates activeTask and (for
     * FAIL_GIVEUP) failureCooldown.
     */
    public void applyActResult(Result result) {
        if (activeTask == null) return;
        switch (result) {
            case DONE -> {
                if (com.storynook.debug.TestEvents.isEnabled()) {
                    com.storynook.debug.TestEvents.event("nanny_task_end",
                            com.storynook.debug.TestNames.of(activeTask.little()),
                            "task", activeTask.task().id(),
                            "result", result.name());
                }
                activeTask = null;
            }
            case CONTINUE -> { /* keep activeTask */ }
            case FAIL_RETRY -> { /* keep activeTask */ }
            case FAIL_GIVEUP -> {
                long expiry = System.currentTimeMillis() + activeTask.task().failureCooldownMs();
                failureCooldown.put(cooldownKey(activeTask.task().id(), activeTask.target()), expiry);
                if (com.storynook.debug.TestEvents.isEnabled()) {
                    com.storynook.debug.TestEvents.event("nanny_task_end",
                            com.storynook.debug.TestNames.of(activeTask.little()),
                            "task", activeTask.task().id(),
                            "result", result.name());
                }
                activeTask = null;
            }
        }
    }

    private final java.util.Map<String, Long> failureCooldown = new java.util.HashMap<>();

    private static String cooldownKey(String taskId, Location target) {
        if (target == null) return taskId + "@<no-target>";
        return taskId + "@" + target.getWorld().getName()
                + "," + target.getBlockX() + "," + target.getBlockY() + "," + target.getBlockZ();
    }

    /**
     * Snapshot of a task's evaluate() result bound to the task itself.
     * Used internally by tickFor.
     */
    public record ScoredCandidate(NannyTask task, Candidate candidate) {
        public int priority() { return candidate.priority(); }
        public Player little() { return candidate.little(); }
    }

    /** Caller-provided origin (Nanny location) for distance tie-break. */
    public List<ScoredCandidate> buildAndSortCandidatesAt(
            Location nannyLoc, NannyEntity nanny, NannyData data, List<Player> littles) {
        List<ScoredCandidate> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Player little : littles) {
            for (NannyTask task : registered) {
                Candidate c = task.evaluate(nanny, data, little);
                if (c == null) continue;
                Long expiry = failureCooldown.get(cooldownKey(task.id(), c.target()));
                if (expiry != null && expiry > now) continue;  // on cooldown
                if (expiry != null && expiry <= now) failureCooldown.remove(cooldownKey(task.id(), c.target()));
                out.add(new ScoredCandidate(task, c));
            }
        }
        // Transient (event-injected) tasks
        for (Player little : littles) {
            for (TransientTask t : transients) {
                Candidate c = t.task().evaluate(nanny, data, little);
                if (c == null) continue;
                Long expiry = failureCooldown.get(cooldownKey(t.task().id(), c.target()));
                if (expiry != null && expiry > now) continue;
                out.add(new ScoredCandidate(t.task(), c));
            }
        }
        UUID ownerUUID = data == null ? null : data.getOwnerUUID();
        out.sort(Comparator
                .comparingInt(ScoredCandidate::priority).reversed()
                .thenComparingInt((ScoredCandidate sc) -> {
                    if (ownerUUID == null || sc.little() == null) return 1;
                    return sc.little().getUniqueId().equals(ownerUUID) ? 0 : 1;
                })
                .thenComparingDouble((ScoredCandidate sc) -> {
                    Location t = sc.candidate().target();
                    if (nannyLoc == null || t == null) return Double.MAX_VALUE;
                    if (t.getWorld() != nannyLoc.getWorld()) return Double.MAX_VALUE;
                    return t.distanceSquared(nannyLoc);
                }));
        return out;
    }

    /** Convenience overload for tests that don't need distance tie-break. Delegates with null origin. */
    public List<ScoredCandidate> buildAndSortCandidates(
            NannyEntity nanny, NannyData data, List<Player> littles) {
        return buildAndSortCandidatesAt(null, nanny, data, littles);
    }
}
