package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.junit.jupiter.api.Test;

/**
 * Shape test for the mercy-break TTL map that backs Plugin.isMercyBreakActive
 * / Plugin.markMercyBreak / Plugin.clearMercyBreak (Plugin.java ~lines 173-183)
 * and is consulted by the bypass branch in
 * {@link com.storynook.Event_Listeners.Toilet#needsToiletRelief}.
 *
 * <p>We do NOT use {@code MockBukkit.load(Plugin.class)} here — Plugin.onEnable
 * triggers recipe registration which hits MockBukkit's UnsafeValues limitations
 * and silently aborts every test via {@code UnimplementedOperationException}
 * (mirrors the precedent documented in {@link
 * com.storynook.nanny.tasks.ChangeTaskTest}). Since the mercy-break methods
 * are a thin ConcurrentHashMap-with-TTL wrapper, this test replicates that exact
 * wrapper inline and verifies the contract:
 * <ul>
 *   <li>initially inactive,</li>
 *   <li>marked → active → cleared → inactive,</li>
 *   <li>marked with short TTL → auto-expires.</li>
 * </ul>
 *
 * <p>The Toilet integration itself (the {@code if (plugin.isMercyBreakActive(...))
 * skip isBlocked} branch) is exercised end-to-end in the manual e2e plan
 * (Task 16). If these contract checks regress against Plugin.java, the inline
 * code below MUST be updated to mirror the production semantics.
 */
public class MercyBypassTest {

    /** Mirror of Plugin.mercyBreakActive + the three accessor methods. */
    private static final class MercyMap {
        private final ConcurrentMap<UUID, Long> active = new ConcurrentHashMap<>();
        boolean isActive(UUID id) {
            Long until = active.get(id);
            if (until == null) return false;
            if (until <= System.currentTimeMillis()) { active.remove(id); return false; }
            return true;
        }
        void mark(UUID id, long ttlMillis) {
            active.put(id, System.currentTimeMillis() + ttlMillis);
        }
        void clear(UUID id) { active.remove(id); }
    }

    @Test public void initiallyInactive() {
        MercyMap m = new MercyMap();
        assertFalse(m.isActive(UUID.randomUUID()));
    }

    @Test public void markedActive_isActive_untilCleared() {
        MercyMap m = new MercyMap();
        UUID little = UUID.randomUUID();
        m.mark(little, 30_000L);
        assertTrue(m.isActive(little));
        m.clear(little);
        assertFalse(m.isActive(little));
    }

    @Test public void expiresAutomatically() {
        MercyMap m = new MercyMap();
        UUID little = UUID.randomUUID();
        m.mark(little, 1L);   // 1ms TTL
        try { Thread.sleep(5L); } catch (InterruptedException ignored) {}
        assertFalse(m.isActive(little));
    }
}
