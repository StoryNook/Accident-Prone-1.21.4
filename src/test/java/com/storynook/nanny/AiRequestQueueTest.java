package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;

class AiRequestQueueTest {

    private static void await(CountDownLatch latch) throws InterruptedException {
        assertTrue(latch.await(2, TimeUnit.SECONDS), "latch timed out");
    }

    /** A job that signals {@code started} and then blocks until {@code release}. */
    private static Runnable blocker(CountDownLatch started, CountDownLatch release) {
        return () -> {
            started.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        };
    }

    @Test
    void runsWork() throws Exception {
        AiRequestQueue queue = new AiRequestQueue(2, 10, 5000);
        try {
            CountDownLatch ran = new CountDownLatch(1);
            assertTrue(queue.submit(AiRequestQueue.Priority.USER, ran::countDown, null));
            await(ran);
            long deadline = System.currentTimeMillis() + 1000;
            while (queue.stats().completed != 1 && System.currentTimeMillis() < deadline) {
                Thread.sleep(10);
            }
            assertEquals(1, queue.stats().completed);
        } finally {
            queue.shutdown();
        }
    }

    @Test
    void userBeforeEvent() throws Exception {
        AiRequestQueue queue = new AiRequestQueue(1, 10, 5000);
        try {
            CountDownLatch started = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            assertTrue(queue.submit(AiRequestQueue.Priority.USER, blocker(started, release), null));
            await(started);

            List<String> order = Collections.synchronizedList(new ArrayList<>());
            CountDownLatch done = new CountDownLatch(3);
            Runnable e1 = () -> { order.add("e1"); done.countDown(); };
            Runnable u1 = () -> { order.add("u1"); done.countDown(); };
            Runnable e2 = () -> { order.add("e2"); done.countDown(); };
            assertTrue(queue.submit(AiRequestQueue.Priority.EVENT, e1, null));
            assertTrue(queue.submit(AiRequestQueue.Priority.USER, u1, null));
            assertTrue(queue.submit(AiRequestQueue.Priority.EVENT, e2, null));

            release.countDown();
            await(done);
            assertEquals(Arrays.asList("u1", "e1", "e2"), order);
        } finally {
            queue.shutdown();
        }
    }

    @Test
    void refusesWhenFull() throws Exception {
        AiRequestQueue queue = new AiRequestQueue(1, 4, 5000);
        CountDownLatch release = new CountDownLatch(1);
        try {
            CountDownLatch started = new CountDownLatch(1);
            assertTrue(queue.submit(AiRequestQueue.Priority.USER, blocker(started, release), null));
            await(started);

            Runnable noop = () -> { };
            assertTrue(queue.submit(AiRequestQueue.Priority.EVENT, noop, null));
            assertTrue(queue.submit(AiRequestQueue.Priority.EVENT, noop, null));
            assertFalse(queue.submit(AiRequestQueue.Priority.EVENT, noop, null));
            assertTrue(queue.submit(AiRequestQueue.Priority.USER, noop, null));
            assertTrue(queue.submit(AiRequestQueue.Priority.USER, noop, null));
            assertFalse(queue.submit(AiRequestQueue.Priority.USER, noop, null));

            AiRequestQueue.Stats s = queue.stats();
            assertEquals(2, s.rejected);
            assertEquals(4, s.waiting);
        } finally {
            release.countDown();
            queue.shutdown();
        }
    }

    @Test
    void expires() throws Exception {
        AiRequestQueue queue = new AiRequestQueue(1, 10, 1000);
        try {
            CountDownLatch started = new CountDownLatch(1);
            assertTrue(queue.submit(AiRequestQueue.Priority.USER, () -> {
                started.countDown();
                try {
                    Thread.sleep(1300);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }, null));
            await(started);

            AtomicBoolean ran = new AtomicBoolean(false);
            CountDownLatch expiredLatch = new CountDownLatch(1);
            assertTrue(queue.submit(AiRequestQueue.Priority.USER,
                    () -> ran.set(true), expiredLatch::countDown));
            assertTrue(expiredLatch.await(3, TimeUnit.SECONDS), "onExpired never ran");
            assertFalse(ran.get());
            assertEquals(1, queue.stats().expired);
        } finally {
            queue.shutdown();
        }
    }

    @Test
    void survivesExceptions() throws Exception {
        AiRequestQueue queue = new AiRequestQueue(1, 10, 5000);
        try {
            assertTrue(queue.submit(AiRequestQueue.Priority.USER,
                    () -> { throw new RuntimeException("boom"); }, null));
            CountDownLatch ok = new CountDownLatch(1);
            assertTrue(queue.submit(AiRequestQueue.Priority.USER, ok::countDown, null));
            await(ok);
        } finally {
            queue.shutdown();
        }
    }

    @Test
    void usageTotals() {
        AiRequestQueue queue = new AiRequestQueue(1, 10, 5000);
        try {
            queue.recordUsage(100, 20, 300);
            queue.recordUsage(50, 10, 100);
            AiRequestQueue.Stats s = queue.stats();
            assertEquals(150, s.promptTokens);
            assertEquals(30, s.completionTokens);
            assertEquals(200, s.avgLatencyMs);
        } finally {
            queue.shutdown();
        }
    }

    @Test
    void rejectsAfterShutdown() {
        AiRequestQueue queue = new AiRequestQueue(1, 10, 5000);
        queue.shutdown();
        assertFalse(queue.submit(AiRequestQueue.Priority.USER, () -> { }, null));
    }
}
