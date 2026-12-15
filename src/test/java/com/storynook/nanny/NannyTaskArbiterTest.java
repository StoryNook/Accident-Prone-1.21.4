package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.storynook.nanny.tasks.Candidate;
import com.storynook.nanny.tasks.NannyTask;
import com.storynook.nanny.tasks.Result;
import java.util.List;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

public class NannyTaskArbiterTest {

    private ServerMock server;
    private static final UUID NANNY = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private UUID ownerUUID;

    @BeforeEach
    public void setupServer() {
        server = MockBukkit.mock();
        ownerUUID = UUID.randomUUID();
    }

    @AfterEach
    public void teardownServer() {
        MockBukkit.unmock();
    }

    @Test
    public void freshArbiter_isIdle() {
        NannyTaskArbiter arbiter = new NannyTaskArbiter();
        assertTrue(arbiter.isIdle(NANNY));
    }

    @Test
    public void registerTask_increasesRegisteredCount() {
        NannyTaskArbiter arbiter = new NannyTaskArbiter();
        arbiter.register(new NoopTask());
        assertFalse(arbiter.registered().isEmpty());
    }

    @Test
    public void buildCandidates_sortsByPriorityDesc() {
        NannyTaskArbiter arbiter = new NannyTaskArbiter();
        arbiter.register(new FixedPriorityTask("low", 30));
        arbiter.register(new FixedPriorityTask("high", 70));
        arbiter.register(new FixedPriorityTask("mid", 50));

        List<NannyTaskArbiter.ScoredCandidate> sorted =
                arbiter.buildAndSortCandidates(NANNY, null, null, java.util.Collections.singletonList((Player) null));

        // null-tolerant: tasks evaluate without crashing on null little
        assertEquals(3, sorted.size());
        assertEquals("high", sorted.get(0).task().id());
        assertEquals("mid", sorted.get(1).task().id());
        assertEquals("low", sorted.get(2).task().id());
    }

    @Test
    public void tieBreak_ownerLittleWinsOverNonOwner() {
        PlayerMock owner = server.addPlayer();
        PlayerMock other = server.addPlayer();
        // NannyData ctor in this branch is (UUID nannyUUID, UUID ownerUUID, String name, Plugin plugin).
        // Plugin is null-safe inside the constructor.
        NannyData data = new NannyData(UUID.randomUUID(), owner.getUniqueId(), "TestNanny", null);

        NannyTaskArbiter arbiter = new NannyTaskArbiter();
        arbiter.register(new FixedPriorityTask("change", 50));

        List<NannyTaskArbiter.ScoredCandidate> sorted =
                arbiter.buildAndSortCandidates(NANNY, null, data, List.of((Player) other, (Player) owner));

        // Both tasks evaluate to priority 50. Owner-tie-break should put owner-target first.
        assertEquals(2, sorted.size());
        assertEquals(owner.getUniqueId(), sorted.get(0).little().getUniqueId());
    }

    @Test
    public void tieBreak_closerTargetWinsWhenLittleAndPriorityTie() {
        PlayerMock owner = server.addPlayer();
        World world = server.addSimpleWorld("test");
        NannyData data = new NannyData(UUID.randomUUID(), owner.getUniqueId(), "TestNanny", null);
        // Pretend the Nanny is at origin
        Location nannyLoc = new Location(world, 0, 64, 0);

        NannyTaskArbiter arbiter = new NannyTaskArbiter();
        // Two tasks with same priority + same little but different target distances
        arbiter.register(new FixedTargetTask("far", 50, owner, new Location(world, 100, 64, 0)));
        arbiter.register(new FixedTargetTask("near", 50, owner, new Location(world, 10, 64, 0)));

        List<NannyTaskArbiter.ScoredCandidate> sorted =
                arbiter.buildAndSortCandidatesAt(NANNY, nannyLoc, null, data, List.of((Player) owner));

        assertEquals(2, sorted.size());
        assertEquals("near", sorted.get(0).task().id());
    }

    static class FixedTargetTask implements NannyTask {
        private final String id;
        private final int priority;
        private final Player littleOverride;
        private final Location target;
        FixedTargetTask(String id, int priority, Player little, Location target) {
            this.id = id; this.priority = priority; this.littleOverride = little; this.target = target;
        }
        @Override public String id() { return id; }
        @Override public Candidate evaluate(NannyEntity n, NannyData d, Player w) {
            return new Candidate(priority, littleOverride, target, "test");
        }
        @Override public Result act(NannyEntity n, NannyData d, Player w) { return Result.DONE; }
    }

    @Test
    public void latch_incumbentWinsTies() {
        PlayerMock owner = server.addPlayer();
        PlayerMock other = server.addPlayer();
        NannyData data = new NannyData(UUID.randomUUID(), owner.getUniqueId(), "TestNanny", null);
        NannyTaskArbiter arbiter = new NannyTaskArbiter();

        NannyTask incumbent = new FixedPriorityTask("incumbent", 50);
        NannyTask challenger = new FixedPriorityTask("challenger", 50);
        arbiter.register(incumbent);
        arbiter.register(challenger);

        // First tick: pick one as activeTask (priority-tie + non-owner → uses iteration order)
        arbiter.applyLatch(NANNY, arbiter.buildAndSortCandidates(NANNY, null, data, List.of((Player) other)));
        String firstWinner = arbiter.activeTaskId(NANNY);
        assertNotNull(firstWinner);

        // Second tick: same candidates. Incumbent should stay.
        arbiter.applyLatch(NANNY, arbiter.buildAndSortCandidates(NANNY, null, data, List.of((Player) other)));
        assertEquals(firstWinner, arbiter.activeTaskId(NANNY));
    }

    @Test
    public void latch_preemptOnHigherPriority() {
        PlayerMock little = server.addPlayer();
        NannyData data = new NannyData(UUID.randomUUID(), little.getUniqueId(), "TestNanny", null);
        NannyTaskArbiter arbiter = new NannyTaskArbiter();

        NannyTask low = new FixedPriorityTask("low", 30);
        NannyTask high = new FixedPriorityTask("high", 70);
        arbiter.register(low);

        // Tick 1: only "low" is registered → it becomes activeTask
        arbiter.applyLatch(NANNY, arbiter.buildAndSortCandidates(NANNY, null, data, List.of((Player) little)));
        assertEquals("low", arbiter.activeTaskId(NANNY));

        // Add "high" mid-run
        arbiter.register(high);

        // Tick 2: high preempts low
        arbiter.applyLatch(NANNY, arbiter.buildAndSortCandidates(NANNY, null, data, List.of((Player) little)));
        assertEquals("high", arbiter.activeTaskId(NANNY));
    }

    @Test
    public void latch_falsesIncumbentIfNoLongerEligible() {
        PlayerMock little = server.addPlayer();
        NannyData data = new NannyData(UUID.randomUUID(), little.getUniqueId(), "TestNanny", null);
        NannyTaskArbiter arbiter = new NannyTaskArbiter();

        // Use a toggleable task — eligible on first tick, not on second
        ToggleableTask change = new ToggleableTask("change", 90);
        NannyTask feed = new FixedPriorityTask("feed", 70);
        arbiter.register(change);
        arbiter.register(feed);

        arbiter.applyLatch(NANNY, arbiter.buildAndSortCandidates(NANNY, null, data, List.of((Player) little)));
        assertEquals("change", arbiter.activeTaskId(NANNY));

        change.setEligible(false);
        arbiter.applyLatch(NANNY, arbiter.buildAndSortCandidates(NANNY, null, data, List.of((Player) little)));
        assertEquals("feed", arbiter.activeTaskId(NANNY));
    }

    static class ToggleableTask implements NannyTask {
        private final String id;
        private final int priority;
        private boolean eligible = true;
        ToggleableTask(String id, int priority) { this.id = id; this.priority = priority; }
        void setEligible(boolean v) { this.eligible = v; }
        @Override public String id() { return id; }
        @Override public Candidate evaluate(NannyEntity n, NannyData d, Player w) {
            return eligible ? new Candidate(priority, w, null, "test") : null;
        }
        @Override public Result act(NannyEntity n, NannyData d, Player w) { return Result.DONE; }
    }

    @Test
    public void applyActResult_DONE_clearsActiveTask() {
        NannyTaskArbiter arbiter = new NannyTaskArbiter();
        PlayerMock little = server.addPlayer();
        arbiter.register(new FixedPriorityTask("x", 50));
        NannyData data = new NannyData(UUID.randomUUID(), little.getUniqueId(), "TN", null);
        arbiter.applyLatch(NANNY, arbiter.buildAndSortCandidates(NANNY, null, data, List.of((Player) little)));
        assertEquals("x", arbiter.activeTaskId(NANNY));
        arbiter.applyActResult(NANNY, Result.DONE);
        assertNull(arbiter.activeTaskId(NANNY));
    }

    @Test
    public void applyActResult_CONTINUE_keepsActiveTask() {
        NannyTaskArbiter arbiter = new NannyTaskArbiter();
        PlayerMock little = server.addPlayer();
        arbiter.register(new FixedPriorityTask("x", 50));
        NannyData data = new NannyData(UUID.randomUUID(), little.getUniqueId(), "TN", null);
        arbiter.applyLatch(NANNY, arbiter.buildAndSortCandidates(NANNY, null, data, List.of((Player) little)));
        arbiter.applyActResult(NANNY, Result.CONTINUE);
        assertEquals("x", arbiter.activeTaskId(NANNY));
    }

    @Test
    public void applyActResult_FAIL_GIVEUP_clearsAndSetsCooldown() {
        NannyTaskArbiter arbiter = new NannyTaskArbiter();
        PlayerMock little = server.addPlayer();
        arbiter.register(new FixedPriorityTask("x", 50));
        NannyData data = new NannyData(UUID.randomUUID(), little.getUniqueId(), "TN", null);
        arbiter.applyLatch(NANNY, arbiter.buildAndSortCandidates(NANNY, null, data, List.of((Player) little)));
        arbiter.applyActResult(NANNY, Result.FAIL_GIVEUP);
        assertNull(arbiter.activeTaskId(NANNY));
        // The (taskId, target=null) tuple should now be on cooldown — verified in Task 10 test.
    }

    @Test
    public void cooldown_excludesTaskAfterFailGiveup() {
        NannyTaskArbiter arbiter = new NannyTaskArbiter();
        PlayerMock little = server.addPlayer();
        arbiter.register(new FixedPriorityTask("a", 50));
        arbiter.register(new FixedPriorityTask("b", 30));
        NannyData data = new NannyData(UUID.randomUUID(), little.getUniqueId(), "TN", null);

        arbiter.applyLatch(NANNY, arbiter.buildAndSortCandidates(NANNY, null, data, List.of((Player) little)));
        assertEquals("a", arbiter.activeTaskId(NANNY));
        arbiter.applyActResult(NANNY, Result.FAIL_GIVEUP);

        // Next tick: "a" should be on cooldown, "b" should win
        arbiter.applyLatch(NANNY, arbiter.buildAndSortCandidates(NANNY, null, data, List.of((Player) little)));
        assertEquals("b", arbiter.activeTaskId(NANNY));
    }

    @Test
    public void transient_eligibleForTTLThenDropped() {
        NannyTaskArbiter arbiter = new NannyTaskArbiter();
        PlayerMock little = server.addPlayer();
        NannyData data = new NannyData(UUID.randomUUID(), little.getUniqueId(), "TN", null);

        // Inject a transient task with TTL = 2 ticks
        arbiter.injectReactive(NANNY, new FixedPriorityTask("transient", 100), 2);

        // Tick 1: should win (priority 100)
        arbiter.applyLatch(NANNY, arbiter.buildAndSortCandidates(NANNY, null, data, List.of((Player) little)));
        assertEquals("transient", arbiter.activeTaskId(NANNY));
        arbiter.tickTransientTTL(NANNY);

        // Tick 2: still eligible
        arbiter.applyLatch(NANNY, arbiter.buildAndSortCandidates(NANNY, null, data, List.of((Player) little)));
        assertEquals("transient", arbiter.activeTaskId(NANNY));
        arbiter.tickTransientTTL(NANNY);

        // Tick 3: dropped
        arbiter.applyLatch(NANNY, arbiter.buildAndSortCandidates(NANNY, null, data, List.of((Player) little)));
        assertNull(arbiter.activeTaskId(NANNY));
    }

    @Test
    public void latch_sameTaskSameTargetLowerPriority_doesNotRegressPriority() {
        PlayerMock little = server.addPlayer();
        NannyData data = new NannyData(UUID.randomUUID(), little.getUniqueId(), "TN", null);
        NannyTaskArbiter arbiter = new NannyTaskArbiter();

        // Same id + same target (null), priority drops from 95 → 50 across ticks.
        VariablePriorityTask varTask = new VariablePriorityTask("var", 95, 50);
        arbiter.register(varTask);

        // Tick 1: var evaluates to 95 → activeTask priority=95
        arbiter.applyLatch(NANNY, arbiter.buildAndSortCandidates(NANNY, null, data, List.of((Player) little)));
        assertEquals("var", arbiter.activeTaskId(NANNY));

        // Tick 2: var evaluates to 50 (same id+target) → rule 4 fires. Stored priority must
        // stay 95, otherwise a priority-60 challenger could preempt.
        arbiter.applyLatch(NANNY, arbiter.buildAndSortCandidates(NANNY, null, data, List.of((Player) little)));
        assertEquals("var", arbiter.activeTaskId(NANNY));

        // Tick 3: register a priority-60 task. If rule 4 had regressed activeTask.priority to 50,
        // the new task would preempt. With the fix, "var" (still stored at 95) holds the latch.
        arbiter.register(new FixedPriorityTask("challenger60", 60));
        arbiter.applyLatch(NANNY, arbiter.buildAndSortCandidates(NANNY, null, data, List.of((Player) little)));
        assertEquals("var", arbiter.activeTaskId(NANNY));
    }

    /** Test fixture: same id + same target, but priority varies between ticks. */
    static class VariablePriorityTask implements NannyTask {
        private final String id;
        private final int[] priorities;
        private int tick = 0;
        VariablePriorityTask(String id, int... priorities) {
            this.id = id;
            this.priorities = priorities;
        }
        @Override public String id() { return id; }
        @Override public Candidate evaluate(NannyEntity n, NannyData d, Player w) {
            int p = priorities[Math.min(tick, priorities.length - 1)];
            tick++;
            return new Candidate(p, w, null, "test");
        }
        @Override public Result act(NannyEntity n, NannyData d, Player w) { return Result.DONE; }
    }

    @Test
    public void cooldown_expiredEntriesAreSweptOnTickTransientTTL() throws InterruptedException {
        NannyTaskArbiter arbiter = new NannyTaskArbiter();
        PlayerMock little = server.addPlayer();
        NannyData data = new NannyData(UUID.randomUUID(), little.getUniqueId(), "TN", null);

        // Task with a very short failure cooldown (20ms) so we can sleep past it cheaply.
        arbiter.register(new ShortCooldownTask("flaky", 50, 20L));

        // Tick 1: pick "flaky" as activeTask, then FAIL_GIVEUP → entry lands in cooldown map.
        arbiter.applyLatch(NANNY, arbiter.buildAndSortCandidates(NANNY, null, data, List.of((Player) little)));
        assertEquals("flaky", arbiter.activeTaskId(NANNY));
        arbiter.applyActResult(NANNY, Result.FAIL_GIVEUP);
        assertEquals(1, arbiter.failureCooldownSize(NANNY));

        // Sleep past the cooldown expiry.
        Thread.sleep(40L);

        // tickTransientTTL should sweep the expired entry even though nothing re-evaluated
        // at that exact (taskId, target) key.
        arbiter.tickTransientTTL(NANNY);
        assertEquals(0, arbiter.failureCooldownSize(NANNY));
    }

    /** Test fixture with a configurable, short failure-cooldown duration. */
    static class ShortCooldownTask implements NannyTask {
        private final String id;
        private final int priority;
        private final long cooldownMs;
        ShortCooldownTask(String id, int priority, long cooldownMs) {
            this.id = id; this.priority = priority; this.cooldownMs = cooldownMs;
        }
        @Override public String id() { return id; }
        @Override public Candidate evaluate(NannyEntity n, NannyData d, Player w) {
            return new Candidate(priority, w, null, "test");
        }
        @Override public Result act(NannyEntity n, NannyData d, Player w) { return Result.FAIL_GIVEUP; }
        @Override public long failureCooldownMs() { return cooldownMs; }
    }

    @Test
    public void latch_sameTaskSameLittleNewTarget_refreshesTarget() {
        PlayerMock little = server.addPlayer();
        World world = server.addSimpleWorld("test");
        NannyData data = new NannyData(UUID.randomUUID(), little.getUniqueId(), "TN", null);
        NannyTaskArbiter arbiter = new NannyTaskArbiter();

        Location target1 = new Location(world, 0, 64, 0);
        Location target2 = new Location(world, 20, 64, 0);
        MovableTargetTask movable = new MovableTargetTask("movable", 50, little, target1, target2);
        arbiter.register(movable);
        // Add a second task with the same priority + same little but different target so the
        // incumbent has to win rule 5 (rule 4 is gated on same-target).
        arbiter.register(new FixedTargetTask("decoy", 50, little, new Location(world, 50, 64, 0)));

        // Tick 1: movable evaluates to target1 (priority 50). It will win or tie; in case of
        // tie, the latch will still pick one as activeTask.
        arbiter.applyLatch(NANNY, arbiter.buildAndSortCandidates(NANNY, null, data, List.of((Player) little)));
        // Force movable to be the activeTask by clearing and re-running deterministically:
        // We'll just verify whichever wins and then for the next tick assert the right state.
        // To keep this test deterministic, we re-set: if activeTask isn't "movable", switch
        // the priority a tick to make it preempt.
        if (!"movable".equals(arbiter.activeTaskId(NANNY))) {
            // Re-register movable at higher priority so it preempts.
            arbiter = new NannyTaskArbiter();
            movable = new MovableTargetTask("movable", 80, little, target1, target2);
            arbiter.register(movable);
            arbiter.register(new FixedTargetTask("decoy", 50, little, new Location(world, 50, 64, 0)));
            arbiter.applyLatch(NANNY, arbiter.buildAndSortCandidates(NANNY, null, data, List.of((Player) little)));
        }
        assertEquals("movable", arbiter.activeTaskId(NANNY));
        assertEquals(target1.getBlockX(), arbiter.getActiveTarget(NANNY).getBlockX());
        assertEquals(target1.getBlockZ(), arbiter.getActiveTarget(NANNY).getBlockZ());
        int priorityAfterTick1 = arbiter.getActivePriority(NANNY);

        // Tick 2: movable now reports target2. Same id + same little → rule 5 should fire.
        // Target must be refreshed; priority must be preserved.
        arbiter.applyLatch(NANNY, arbiter.buildAndSortCandidates(NANNY, null, data, List.of((Player) little)));
        assertEquals("movable", arbiter.activeTaskId(NANNY));
        assertEquals(target2.getBlockX(), arbiter.getActiveTarget(NANNY).getBlockX());
        assertEquals(target2.getBlockZ(), arbiter.getActiveTarget(NANNY).getBlockZ());
        assertEquals(priorityAfterTick1, arbiter.getActivePriority(NANNY));
    }

    /** Test fixture: same id + same little, but target moves between ticks. */
    static class MovableTargetTask implements NannyTask {
        private final String id;
        private final int priority;
        private final Player littleOverride;
        private final Location[] targets;
        private int tick = 0;
        MovableTargetTask(String id, int priority, Player little, Location... targets) {
            this.id = id; this.priority = priority; this.littleOverride = little; this.targets = targets;
        }
        @Override public String id() { return id; }
        @Override public Candidate evaluate(NannyEntity n, NannyData d, Player w) {
            Location t = targets[Math.min(tick, targets.length - 1)];
            tick++;
            return new Candidate(priority, littleOverride, t, "test");
        }
        @Override public Result act(NannyEntity n, NannyData d, Player w) { return Result.DONE; }
    }

    @Test
    public void cooldown_isPerTargetNotPerTaskId_failedTargetExcludedOthersEligible() {
        PlayerMock little = server.addPlayer();
        World world = server.addSimpleWorld("test");
        NannyData data = new NannyData(UUID.randomUUID(), little.getUniqueId(), "TN", null);
        Location nannyLoc = new Location(world, 0, 64, 0);

        // Two task instances sharing the same id ("laundry_load") + same priority but
        // pointing at different target blocks (Washer A vs. Washer B). The cooldown map keys
        // by (taskId, target-coords) — failing one target must not block the other.
        Location washerA = new Location(world, 0, 64, 0);
        Location washerB = new Location(world, 50, 64, 0);
        NannyTaskArbiter arbiter = new NannyTaskArbiter();
        arbiter.register(new FixedTargetTask("laundry_load", 50, little, washerA));
        arbiter.register(new FixedTargetTask("laundry_load", 50, little, washerB));

        // Tick 1: distance tie-break picks washerA (closer to nannyLoc).
        arbiter.applyLatch(NANNY, 
                arbiter.buildAndSortCandidatesAt(NANNY, nannyLoc, null, data, List.of((Player) little)));
        assertEquals("laundry_load", arbiter.activeTaskId(NANNY));
        assertEquals(washerA.getBlockX(), arbiter.getActiveTarget(NANNY).getBlockX());

        // Fail-giveup → only the (laundry_load, washerA) tuple goes on cooldown.
        arbiter.applyActResult(NANNY, Result.FAIL_GIVEUP);
        assertNull(arbiter.activeTaskId(NANNY));

        // Tick 2: washerA is on cooldown, washerB candidate remains. The Washer B instance
        // must still win arbitration — proves cooldown is per-target, not per-taskId.
        arbiter.applyLatch(NANNY, 
                arbiter.buildAndSortCandidatesAt(NANNY, nannyLoc, null, data, List.of((Player) little)));
        assertEquals("laundry_load", arbiter.activeTaskId(NANNY));
        assertEquals(washerB.getBlockX(), arbiter.getActiveTarget(NANNY).getBlockX());
    }

    /** Minimal test fixture — a task that never evaluates to anything. */
    static class NoopTask implements NannyTask {
        @Override public String id() { return "noop"; }
        @Override public Candidate evaluate(NannyEntity n, NannyData d, Player w) { return null; }
        @Override public Result act(NannyEntity n, NannyData d, Player w) { return Result.DONE; }
    }

    /** Test fixture returning a fixed priority Candidate regardless of inputs. */
    static class FixedPriorityTask implements NannyTask {
        private final String id;
        private final int priority;
        FixedPriorityTask(String id, int priority) { this.id = id; this.priority = priority; }
        @Override public String id() { return id; }
        @Override public Candidate evaluate(NannyEntity n, NannyData d, Player w) {
            return new Candidate(priority, w, null, "test");
        }
        @Override public Result act(NannyEntity n, NannyData d, Player w) { return Result.DONE; }
    }

    // ---------------------------------------------------------------
    // Phase E — arbiter owns nav (withinActionRange, navigateToActiveTarget)
    // ---------------------------------------------------------------

    @Test
    public void withinActionRange_noActiveTask_returnsFalse() {
        NannyTaskArbiter arbiter = new NannyTaskArbiter();
        assertFalse(arbiter.withinActionRange(NANNY, null));
    }

    @Test
    public void withinActionRange_targetlessActiveTask_returnsTrue() {
        // Targetless tasks (e.g. inventory-routing) act immediately regardless of nanny location.
        PlayerMock little = server.addPlayer();
        NannyData data = new NannyData(UUID.randomUUID(), little.getUniqueId(), "TN", null);
        NannyTaskArbiter arbiter = new NannyTaskArbiter();
        arbiter.register(new FixedPriorityTask("targetless", 50));  // FixedPriorityTask targets null
        arbiter.applyLatch(NANNY, arbiter.buildAndSortCandidates(NANNY, null, data, List.of((Player) little)));
        assertEquals("targetless", arbiter.activeTaskId(NANNY));
        // Even with nanny=null, targetless task is in range.
        assertTrue(arbiter.withinActionRange(NANNY, null));
    }

    @Test
    public void navigateToActiveTarget_noNavigator_isNoOp() {
        // The arbiter without a navigator (e.g. early in NannyManager wiring) must
        // tolerate the call without throwing. Just verifies the null-guard.
        NannyTaskArbiter arbiter = new NannyTaskArbiter();
        // No setNavigator call → navigator field is null.
        arbiter.navigateToActiveTarget(NANNY);  // should not throw
    }

    @Test
    public void navigateToActiveTarget_noActiveTask_isNoOp() {
        NannyTaskArbiter arbiter = new NannyTaskArbiter();
        arbiter.navigateToActiveTarget(NANNY);  // activeTask null → no-op, no NPE
    }
}
