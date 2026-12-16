package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

public class ProtectionCacheTest {

    private final AtomicLong now = new AtomicLong(1_000_000L);
    private final ProtectionCache cache = new ProtectionCache(now::get);
    private final UUID nanny = UUID.randomUUID();

    @Test
    public void allowAndDenyAreRememberedForFiveMinutesThenExpire() {
        cache.put(nanny, "a", true);
        cache.put(nanny, "b", false);
        now.addAndGet(4 * 60_000L);
        assertEquals(Boolean.TRUE, cache.get(nanny, "a"));
        assertEquals(Boolean.FALSE, cache.get(nanny, "b"));
        now.addAndGet(60_000L + 1);
        assertNull(cache.get(nanny, "a"));
        assertNull(cache.get(nanny, "b"));
        assertEquals(0, cache.size());
    }

    @Test
    public void forgetDropsOnlyThatNanny() {
        UUID other = UUID.randomUUID();
        cache.put(nanny, "a", true);
        cache.put(other, "a", false);
        cache.forget(nanny);
        assertNull(cache.get(nanny, "a"));
        assertEquals(Boolean.FALSE, cache.get(other, "a"));
    }

    @Test
    public void sayOnceThrottlesPerNannyForTenMinutes() {
        UUID other = UUID.randomUUID();
        assertTrue(cache.sayOnce(nanny));
        assertFalse(cache.sayOnce(nanny));
        assertTrue(cache.sayOnce(other));
        now.addAndGet(9 * 60_000L);
        assertFalse(cache.sayOnce(nanny));
        now.addAndGet(60_000L);
        assertTrue(cache.sayOnce(nanny));
        cache.forget(nanny);
        assertTrue(cache.sayOnce(nanny));
    }

    @Test
    public void warnOnceThrottlesToOnceAMinute() {
        assertTrue(cache.warnOnce());
        assertFalse(cache.warnOnce());
        now.addAndGet(60_000L);
        assertTrue(cache.warnOnce());
    }

    @Test
    public void expiredEntriesAreSweptWhenTheCacheGrows() {
        for (int i = 0; i < ProtectionCache.PRUNE_AT + 1; i++) cache.put(nanny, "k" + i, true);
        now.addAndGet(ProtectionCache.ANSWER_TTL_MS + 1);
        cache.put(nanny, "fresh", true); // size is over the limit, so this sweeps first
        assertEquals(1, cache.size());
    }
}
