package com.storynook.nanny;

import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * Bounded, prioritised queue for AI chat requests.
 *
 * <p>Replaces the old single-thread executor so that a slow model can no
 * longer make every reply on the server arrive minutes late. Requests are
 * served in {@link Priority} order (all USER before any EVENT, oldest first
 * within the same priority). A request that has waited longer than
 * {@code maxWaitMs} is dropped when a worker picks it up — a late reply is
 * worse than a simple one — and its {@code onExpired} hook runs instead of
 * the work.
 *
 * <p>Pure Java: only {@code java.util} / {@code java.util.concurrent}.
 */
public final class AiRequestQueue {

    /** USER is served before EVENT. */
    public enum Priority { USER, EVENT }

    /** Immutable snapshot of the queue's counters and averages. */
    public static final class Stats {
        public final int waiting;
        public final int running;
        public final long completed;
        public final long rejected;
        public final long expired;
        public final long promptTokens;
        public final long completionTokens;
        public final long avgWaitMs;
        public final long avgLatencyMs;
        public final int maxConcurrent;
        public final int maxQueued;

        Stats(int waiting, int running, long completed, long rejected, long expired,
              long promptTokens, long completionTokens, long avgWaitMs, long avgLatencyMs,
              int maxConcurrent, int maxQueued) {
            this.waiting = waiting;
            this.running = running;
            this.completed = completed;
            this.rejected = rejected;
            this.expired = expired;
            this.promptTokens = promptTokens;
            this.completionTokens = completionTokens;
            this.avgWaitMs = avgWaitMs;
            this.avgLatencyMs = avgLatencyMs;
            this.maxConcurrent = maxConcurrent;
            this.maxQueued = maxQueued;
        }
    }

    /** One queued request: priority + arrival order + the two callbacks. */
    private static final class Entry implements Comparable<Entry> {
        final Priority priority;
        final long sequence;
        final long enqueuedAtMs;
        final Runnable work;
        final Runnable onExpired;

        Entry(Priority priority, long sequence, long enqueuedAtMs,
              Runnable work, Runnable onExpired) {
            this.priority = priority;
            this.sequence = sequence;
            this.enqueuedAtMs = enqueuedAtMs;
            this.work = work;
            this.onExpired = onExpired;
        }

        @Override
        public int compareTo(Entry other) {
            // Lower priority ordinal (USER) first; ties broken by arrival order.
            int c = Integer.compare(this.priority.ordinal(), other.priority.ordinal());
            if (c != 0) return c;
            return Long.compare(this.sequence, other.sequence);
        }
    }

    private final int maxConcurrent;
    private final int maxQueued;
    private final long maxWaitMs;

    private final PriorityBlockingQueue<Entry> queue = new PriorityBlockingQueue<>();
    private final AtomicLong sequence = new AtomicLong();
    private final AtomicReferenceArray<Thread> workers;
    private volatile boolean shutdown;

    // Counters — all thread-safe.
    private final java.util.concurrent.atomic.AtomicInteger running =
            new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicLong completed =
            new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong rejected =
            new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong expired =
            new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong promptTokens =
            new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong completionTokens =
            new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong latencyCount =
            new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong latencyTotalMs =
            new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong waitCount =
            new java.util.concurrent.atomic.AtomicLong();
    private final java.util.concurrent.atomic.AtomicLong waitTotalMs =
            new java.util.concurrent.atomic.AtomicLong();

    /**
     * @param maxConcurrent number of worker threads; values below 1 are raised to 1.
     * @param maxQueued     maximum number of waiting requests; values below 1 are raised to 1.
     * @param maxWaitMs     a request waiting longer than this is expired; below 1000 is raised to 1000.
     */
    public AiRequestQueue(int maxConcurrent, int maxQueued, long maxWaitMs) {
        this.maxConcurrent = Math.max(1, maxConcurrent);
        this.maxQueued = Math.max(1, maxQueued);
        this.maxWaitMs = Math.max(1000L, maxWaitMs);
        this.workers = new AtomicReferenceArray<>(this.maxConcurrent);
        for (int i = 0; i < this.maxConcurrent; i++) {
            Thread t = new Thread(this::workerLoop, "AccidentProne-AI-" + i);
            t.setDaemon(true);
            workers.set(i, t);
            t.start();
        }
    }

    /**
     * Enqueues a request.
     *
     * @return false (and runs nothing) when the queue is shut down, when an
     *         EVENT request arrives with {@code maxQueued / 2} or more waiting,
     *         or when {@code maxQueued} requests are already waiting. A
     *         rejected request counts in {@link Stats#rejected}.
     */
    public boolean submit(Priority priority, Runnable work, Runnable onExpired) {
        if (shutdown) {
            rejected.incrementAndGet();
            return false;
        }
        int waiting = queue.size();
        if (priority == Priority.EVENT && waiting >= maxQueued / 2) {
            rejected.incrementAndGet();
            return false;
        }
        if (waiting >= maxQueued) {
            rejected.incrementAndGet();
            return false;
        }
        queue.offer(new Entry(priority, sequence.getAndIncrement(),
                System.currentTimeMillis(), work, onExpired));
        return true;
    }

    /** Adds to the running token/latency totals. Thread-safe. */
    public void recordUsage(long promptTokens, long completionTokens, long latencyMs) {
        this.promptTokens.addAndGet(promptTokens);
        this.completionTokens.addAndGet(completionTokens);
        latencyCount.incrementAndGet();
        latencyTotalMs.addAndGet(latencyMs);
    }

    /** Immutable snapshot of the counters and averages. */
    public Stats stats() {
        long wc = waitCount.get();
        long wt = waitTotalMs.get();
        long avgWait = wc == 0 ? 0L : wt / wc;
        long lc = latencyCount.get();
        long lt = latencyTotalMs.get();
        long avgLatency = lc == 0 ? 0L : lt / lc;
        return new Stats(queue.size(), running.get(), completed.get(),
                rejected.get(), expired.get(), promptTokens.get(),
                completionTokens.get(), avgWait, avgLatency,
                maxConcurrent, maxQueued);
    }

    /** Stops accepting, interrupts workers, clears the queue (nothing runs). */
    public void shutdown() {
        shutdown = true;
        queue.clear();
        for (int i = 0; i < workers.length(); i++) {
            Thread t = workers.get(i);
            if (t != null) t.interrupt();
        }
    }

    private void workerLoop() {
        while (!shutdown) {
            Entry e;
            try {
                e = queue.take();
            } catch (InterruptedException ie) {
                if (shutdown) return;
                continue;
            }
            long waited = System.currentTimeMillis() - e.enqueuedAtMs;
            waitCount.incrementAndGet();
            waitTotalMs.addAndGet(Math.max(0L, waited));
            if (waited > maxWaitMs) {
                expired.incrementAndGet();
                if (e.onExpired != null) {
                    try {
                        e.onExpired.run();
                    } catch (Throwable t) {
                        // A worker never dies — swallow and move on.
                    }
                }
                continue;
            }
            running.incrementAndGet();
            try {
                e.work.run();
                completed.incrementAndGet();
            } catch (Throwable t) {
                // A worker never dies — swallow and move on.
            } finally {
                running.decrementAndGet();
            }
        }
    }
}