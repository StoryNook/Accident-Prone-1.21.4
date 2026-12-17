package com.storynook.nanny;

import com.storynook.nanny.tasks.Candidate;
import com.storynook.nanny.tasks.NannyTask;
import com.storynook.nanny.tasks.Result;
import com.storynook.nanny.tasks.TransientTask;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/**
 * Owns task selection and navigation gating for every Nanny. The list of registered
 * tasks is shared (the tasks hold no per-Nanny state), but everything that changes while
 * a Nanny works is kept per Nanny, keyed by her UUID: the active task (latch), the
 * injected (transient) tasks with their time-to-live, the failure cooldowns and the
 * navigator. One Nanny's latch, injected task or failure can therefore never block or
 * leak into another Nanny. Call {@link #removeNanny(UUID)} when a Nanny is despawned.
 * See docs/superpowers/specs/2026-05-16-nanny-task-dispatch-design.md.
 */
public class NannyTaskArbiter {

    /** Everything the arbiter remembers about one Nanny. Main-thread only, like the care loop. */
    private static final class NannyState {
        final List<TransientTask> transients = new ArrayList<>();
        final Map<String, Long> failureCooldown = new java.util.HashMap<>();
        NannyNavigator navigator;
        /**
         * Active-task reference. In-memory only: re-evaluated on server restart, which is
         * correct (don't try to resume a half-walked path that may no longer be reachable).
         */
        ActiveTaskRef activeTask;
    }

    private final List<NannyTask> registered = new ArrayList<>();
    private final Map<UUID, NannyState> states = new ConcurrentHashMap<>();

    private NannyState state(UUID nannyId) {
        if (nannyId == null) throw new IllegalArgumentException("nannyId");
        return states.computeIfAbsent(nannyId, k -> new NannyState());
    }

    /** Read-only lookup: does not create state for a Nanny the arbiter has not seen. */
    private NannyState peek(UUID nannyId) {
        return nannyId == null ? null : states.get(nannyId);
    }

    public void register(NannyTask task) {
        registered.add(task);
    }

    /**
     * Forget everything held for this Nanny (active task, injected tasks, cooldowns,
     * navigator). Call when she is despawned or deleted.
     */
    public void removeNanny(UUID nannyId) {
        if (nannyId != null) states.remove(nannyId);
    }

    /** Package-private test accessor: number of Nannies the arbiter currently holds state for. */
    int trackedNannyCount() {
        return states.size();
    }

    /**
     * Inject the navigator of one Nanny. NannyManager creates the navigator after the NPC
     * entity exists, so the engine re-sets it on each care cycle (it is replaced when a
     * Nanny is despawned and respawned).
     */
    public void setNavigator(UUID nannyId, NannyNavigator nav) {
        if (nannyId == null) return;
        if (nav == null && peek(nannyId) == null) return;
        state(nannyId).navigator = nav;
    }

    /**
     * True iff Nanny is in the same world as activeTask.target AND within the
     * task's actionRangeBlocks. Targetless tasks (e.g. RecycleCursedPantsTask)
     * are always "in range" — they act immediately. Returns false when no
     * activeTask is set.
     */
    public boolean withinActionRange(UUID nannyId, NannyEntity nanny) {
        NannyState st = peek(nannyId);
        ActiveTaskRef activeTask = st == null ? null : st.activeTask;
        if (activeTask == null) return false;
        Location target = activeTask.target();
        if (target == null) return true;
        Location here = nanny == null ? null : nanny.getLocation();
        if (here == null) return false;
        if (here.getWorld() == null || target.getWorld() == null) return false;
        if (!here.getWorld().equals(target.getWorld())) return false;
        double range = activeTask.task().actionRangeBlocks();
        if (here.distanceSquared(target) <= range * range) return true;
        // Working at a chest, hive or work block she stands on the spot beside it. Her walk stops a
        // step or so short of that spot, which could leave her just outside the reach the task
        // allows from the block itself, standing still. Being at the spot (within 1.75 blocks)
        // counts as being there.
        Location beside = StandBeside.of(target);
        return beside != target && here.getWorld().equals(beside.getWorld())
                && here.distanceSquared(beside) <= 1.75 * 1.75;
    }

    /**
     * Issue navigation toward the active task's target. No-op when activeTask is
     * null, has no target, or the navigator has not been wired. Uses the existing
     * isNavigatingToward no-thrash guard so re-issuing every tick is safe.
     */
    public void navigateToActiveTarget(UUID nannyId) {
        NannyState st = peek(nannyId);
        if (st == null) return;
        ActiveTaskRef activeTask = st.activeTask;
        if (activeTask == null) return;
        if (activeTask.target() == null) return;
        NannyNavigator navigator = st.navigator;
        if (navigator == null) return;
        // She works at a chest, hive or work block from beside it, never from on top of it.
        Location go = StandBeside.of(activeTask.target());
        boolean beside = go != activeTask.target();
        // Also set off again when the walk ended short of the target (she is not in reach yet,
        // or this method would not have been called).
        if (!navigator.isNavigatingToward(go, 3.0) || (beside && !navigator.isNavigating())) {
            if (beside) navigator.navigateToExact(go);
            else navigator.navigateTo(go);
        }
    }

    /** Inject a one-off task for this Nanny only. It is never offered to any other Nanny. */
    public void injectReactive(UUID nannyId, NannyTask task, int ttlTicks) {
        state(nannyId).transients.add(new TransientTask(task, ttlTicks));
    }

    /**
     * Decrement all transient TTLs by 1; remove expired. Also sweep expired entries from
     * the failure-cooldown map (otherwise entries for targets that stopped producing
     * candidates — e.g. little walked away, washer broken — would sit forever). Call once
     * per arbiter tick.
     */
    public void tickTransientTTL(UUID nannyId) {
        NannyState st = peek(nannyId);
        if (st == null) return;
        for (TransientTask t : st.transients) t.decrement();
        st.transients.removeIf(TransientTask::expired);
        long now = System.currentTimeMillis();
        st.failureCooldown.entrySet().removeIf(e -> e.getValue() <= now);
    }

    /** Package-private test accessor — current size of this Nanny's failure-cooldown map. */
    int failureCooldownSize(UUID nannyId) {
        NannyState st = peek(nannyId);
        return st == null ? 0 : st.failureCooldown.size();
    }

    /** Package-private test accessor — number of injected tasks still waiting for this Nanny. */
    int transientCount(UUID nannyId) {
        NannyState st = peek(nannyId);
        return st == null ? 0 : st.transients.size();
    }

    public List<NannyTask> registered() {
        return List.copyOf(registered);
    }

    /** True when this Nanny has no activeTask. The next cycle will rebuild candidates from scratch. */
    public boolean isIdle(UUID nannyId) {
        return getActiveTask(nannyId) == null;
    }

    /** Active-task reference of one Nanny. */
    public record ActiveTaskRef(NannyTask task, Player little, Location target, int priority) {}

    public String activeTaskId(UUID nannyId) {
        ActiveTaskRef a = getActiveTask(nannyId);
        return a == null ? null : a.task().id();
    }

    /** This Nanny's current activeTask reference (null if idle). Consumed by Phase E nav integration. */
    public ActiveTaskRef getActiveTask(UUID nannyId) {
        NannyState st = peek(nannyId);
        return st == null ? null : st.activeTask;
    }

    /** Package-private test accessor — current activeTask target (may be null). */
    Location getActiveTarget(UUID nannyId) {
        ActiveTaskRef a = getActiveTask(nannyId);
        return a == null ? null : a.target();
    }

    /** Package-private test accessor — current activeTask priority, or -1 if idle. */
    int getActivePriority(UUID nannyId) {
        ActiveTaskRef a = getActiveTask(nannyId);
        return a == null ? -1 : a.priority();
    }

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
    public void applyLatch(UUID nannyId, List<ScoredCandidate> sorted) {
        NannyState st = state(nannyId);
        ActiveTaskRef activeTask = st.activeTask;
        if (sorted.isEmpty()) {
            ActiveTaskRef previous = activeTask;
            st.activeTask = null;
            logTaskEnd(previous, "cleared");
            return;
        }
        ScoredCandidate winner = sorted.get(0);

        if (activeTask == null) {
            st.activeTask = toActive(winner);
            return;
        }
        if (winner.priority() > activeTask.priority()) {
            ActiveTaskRef previous = activeTask;
            st.activeTask = toActive(winner);
            if (isDifferentTask(previous, st.activeTask)) {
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
                st.activeTask = new ActiveTaskRef(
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
                st.activeTask = new ActiveTaskRef(activeTask.task(), activeTask.little(),
                        sc.candidate().target(), activeTask.priority());
                return;
            }
        }
        // Incumbent gone → take winner
        ActiveTaskRef previous = activeTask;
        st.activeTask = toActive(winner);
        if (isDifferentTask(previous, st.activeTask)) {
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
    public void applyActResult(UUID nannyId, Result result) {
        NannyState st = peek(nannyId);
        if (st == null) return;
        ActiveTaskRef activeTask = st.activeTask;
        if (activeTask == null) return;
        switch (result) {
            case DONE -> {
                if (com.storynook.debug.TestEvents.isEnabled()) {
                    com.storynook.debug.TestEvents.event("nanny_task_end",
                            com.storynook.debug.TestNames.of(activeTask.little()),
                            "task", activeTask.task().id(),
                            "result", result.name());
                }
                st.activeTask = null;
            }
            case CONTINUE -> { /* keep activeTask */ }
            case FAIL_RETRY -> { /* keep activeTask */ }
            case FAIL_GIVEUP -> {
                long expiry = System.currentTimeMillis() + activeTask.task().failureCooldownMs();
                st.failureCooldown.put(cooldownKey(activeTask.task().id(), activeTask.target()), expiry);
                if (com.storynook.debug.TestEvents.isEnabled()) {
                    com.storynook.debug.TestEvents.event("nanny_task_end",
                            com.storynook.debug.TestNames.of(activeTask.little()),
                            "task", activeTask.task().id(),
                            "result", result.name());
                }
                st.activeTask = null;
            }
        }
    }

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
            UUID nannyId, Location nannyLoc, NannyEntity nanny, NannyData data, List<Player> littles) {
        List<ScoredCandidate> out = new ArrayList<>();
        NannyState st = state(nannyId);
        Map<String, Long> failureCooldown = st.failureCooldown;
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
            for (TransientTask t : st.transients) {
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
            UUID nannyId, NannyEntity nanny, NannyData data, List<Player> littles) {
        return buildAndSortCandidatesAt(nannyId, null, nanny, data, littles);
    }
}
