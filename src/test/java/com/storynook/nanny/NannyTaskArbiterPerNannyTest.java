package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.storynook.nanny.tasks.Candidate;
import com.storynook.nanny.tasks.NannyTask;
import com.storynook.nanny.tasks.ReactiveDisciplineTask;
import com.storynook.nanny.tasks.Result;
import java.util.List;
import java.util.UUID;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

/** Two Nannies sharing one arbiter must not affect each other. */
public class NannyTaskArbiterPerNannyTest {

    private ServerMock server;
    private PlayerMock little;
    private final UUID nannyA = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private final UUID nannyB = UUID.fromString("00000000-0000-0000-0000-0000000000b2");
    private NannyData dataA;
    private NannyData dataB;
    private NannyTaskArbiter arbiter;

    @BeforeEach
    public void setUp() {
        server = MockBukkit.mock();
        little = server.addPlayer();
        dataA = new NannyData(nannyA, little.getUniqueId(), "A", null);
        dataB = new NannyData(nannyB, little.getUniqueId(), "B", null);
        arbiter = new NannyTaskArbiter();
    }

    @AfterEach
    public void tearDown() { MockBukkit.unmock(); }

    private List<NannyTaskArbiter.ScoredCandidate> candidates(UUID id, NannyData data) {
        return arbiter.buildAndSortCandidates(id, null, data, List.of((Player) little));
    }

    @Test
    public void latchOfOneNannyDoesNotTouchTheOther() {
        arbiter.register(new Fixed("work", 50));
        arbiter.applyLatch(nannyA, candidates(nannyA, dataA));
        assertEquals("work", arbiter.activeTaskId(nannyA));
        assertTrue(arbiter.isIdle(nannyB));

        // B has nothing to do this cycle: clearing B must not clear A.
        arbiter.applyLatch(nannyB, List.of());
        assertEquals("work", arbiter.activeTaskId(nannyA));
        assertTrue(arbiter.isIdle(nannyB));

        // B finishing a task must not clear A either.
        arbiter.applyLatch(nannyB, candidates(nannyB, dataB));
        assertEquals("work", arbiter.activeTaskId(nannyB));
        arbiter.applyActResult(nannyB, Result.DONE);
        assertTrue(arbiter.isIdle(nannyB));
        assertEquals("work", arbiter.activeTaskId(nannyA));
    }

    @Test
    public void higherPriorityActiveTaskOfOneNannyDoesNotBlockTheOther() {
        arbiter.register(new Fixed("high", 90));
        arbiter.applyLatch(nannyA, candidates(nannyA, dataA));
        assertEquals(90, arbiter.getActivePriority(nannyA));
        // B latches on a lower-priority task even though A holds a priority-90 one.
        arbiter.applyLatch(nannyB, List.of(new NannyTaskArbiter.ScoredCandidate(
                new Fixed("low", 20), new Candidate(20, little, null, "t"))));
        assertEquals("low", arbiter.activeTaskId(nannyB));
        assertEquals("high", arbiter.activeTaskId(nannyA));
    }

    @Test
    public void injectedTaskRunsOnlyForTheNannyItWasInjectedFor() {
        arbiter.injectReactive(nannyA, new Fixed("reaction", 100), 3);
        assertEquals(1, arbiter.transientCount(nannyA));
        assertEquals(0, arbiter.transientCount(nannyB));

        assertTrue(candidates(nannyB, dataB).isEmpty());
        assertEquals(1, candidates(nannyA, dataA).size());

        arbiter.applyLatch(nannyB, candidates(nannyB, dataB));
        assertTrue(arbiter.isIdle(nannyB));
        arbiter.applyLatch(nannyA, candidates(nannyA, dataA));
        assertEquals("reaction", arbiter.activeTaskId(nannyA));
    }

    @Test
    public void transientExpiryIsCountedPerNanny() {
        arbiter.injectReactive(nannyA, new Fixed("reaction", 100), 2);
        arbiter.injectReactive(nannyB, new Fixed("reaction", 100), 2);

        // B's cycles must not use up A's time-to-live.
        for (int i = 0; i < 5; i++) arbiter.tickTransientTTL(nannyB);
        assertEquals(0, arbiter.transientCount(nannyB));
        assertEquals(1, arbiter.transientCount(nannyA));
        assertEquals(1, candidates(nannyA, dataA).size());

        arbiter.tickTransientTTL(nannyA);
        assertEquals(1, arbiter.transientCount(nannyA));
        arbiter.tickTransientTTL(nannyA);
        assertEquals(0, arbiter.transientCount(nannyA));
        assertTrue(candidates(nannyA, dataA).isEmpty());
    }

    @Test
    public void failureCooldownIsPerNanny() {
        arbiter.register(new Fixed("flaky", 50));
        arbiter.applyLatch(nannyA, candidates(nannyA, dataA));
        arbiter.applyActResult(nannyA, Result.FAIL_GIVEUP);
        assertTrue(candidates(nannyA, dataA).isEmpty(), "A is on cooldown");
        assertEquals(1, candidates(nannyB, dataB).size(), "B is not");
        assertEquals(1, arbiter.failureCooldownSize(nannyA));
        assertEquals(0, arbiter.failureCooldownSize(nannyB));
    }

    @Test
    public void failRetryKeepsOnlyThatNanniesTask() {
        arbiter.register(new Fixed("work", 50));
        arbiter.applyLatch(nannyA, candidates(nannyA, dataA));
        arbiter.applyLatch(nannyB, candidates(nannyB, dataB));
        arbiter.applyActResult(nannyA, Result.FAIL_RETRY);
        arbiter.applyActResult(nannyB, Result.DONE);
        assertEquals("work", arbiter.activeTaskId(nannyA));
        assertTrue(arbiter.isIdle(nannyB));
    }

    @Test
    public void removeNannyForgetsHerStateOnly() {
        arbiter.register(new Fixed("work", 50));
        arbiter.applyLatch(nannyA, candidates(nannyA, dataA));
        arbiter.applyLatch(nannyB, candidates(nannyB, dataB));
        arbiter.injectReactive(nannyA, new Fixed("reaction", 100), 5);
        assertEquals(2, arbiter.trackedNannyCount());

        arbiter.removeNanny(nannyA);
        assertEquals(1, arbiter.trackedNannyCount());
        assertTrue(arbiter.isIdle(nannyA));
        assertEquals(0, arbiter.transientCount(nannyA));
        assertEquals("work", arbiter.activeTaskId(nannyB));
        // Read-only queries never create state for an unknown Nanny.
        arbiter.isIdle(UUID.randomUUID());
        assertEquals(1, arbiter.trackedNannyCount());
    }

    @Test
    public void reactiveDisciplineTaskIsBoundToItsNanny() {
        ReactiveDisciplineTask task = new ReactiveDisciplineTask(
                null, null, nannyA, little.getUniqueId(),
                ReactiveDisciplineTask.Severity.MODERATE, "nanny_assaulted");
        assertNotNull(task.evaluate(null, dataA, little));
        assertNull(task.evaluate(null, dataB, little));
        // Old constructor: not bound to a Nanny.
        ReactiveDisciplineTask unbound = new ReactiveDisciplineTask(
                null, null, little.getUniqueId(),
                ReactiveDisciplineTask.Severity.MODERATE, "x");
        assertNotNull(unbound.evaluate(null, dataB, little));
        assertFalse(unbound.evaluate(null, dataA, little) == null);
    }

    static class Fixed implements NannyTask {
        private final String id;
        private final int priority;
        Fixed(String id, int priority) { this.id = id; this.priority = priority; }
        @Override public String id() { return id; }
        @Override public Candidate evaluate(NannyEntity n, NannyData d, Player w) {
            return new Candidate(priority, w, null, "test");
        }
        @Override public Result act(NannyEntity n, NannyData d, Player w) { return Result.DONE; }
    }
}
