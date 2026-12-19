package com.storynook.nanny;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Holds messages that her owner or a little sent to a Nanny while she could not answer yet
 * (she was still busy with another AI request, or inside her short reply cooldown), so the
 * message is answered a moment later instead of being lost. Pure Java, no Bukkit, unit tested.
 *
 * <p>Rules: per Nanny and per speaker only the newest few messages are kept (an older one is
 * pushed out rather than queueing many); when she gets to answer, one speaker's held
 * messages are handed over together as ONE turn so she answers the lot in one reply; a message
 * that has waited longer than the limit is dropped (a very late answer is worse than none).
 * It also keeps the hard per-speaker cap per minute that protects against spam.
 *
 * <p>All methods are synchronized: the chat handler runs on the main thread, but an AI worker
 * thread asks {@link #hasPending} to skip an automatic reaction that has not been sent yet.
 */
public final class PendingChat {

    /** How many messages from one speaker are kept (the newest ones). */
    public static final int MAX_HELD_PER_SPEAKER = 3;
    private static final long MINUTE_MS = 60_000L;

    private static final class Held {
        final String category;
        final String text;
        final long atMs;
        Held(String category, String text, long atMs) {
            this.category = category;
            this.text = text;
            this.atMs = atMs;
        }
    }

    /** What she answers next: one speaker's held messages, joined into one turn. */
    public static final class Batch {
        public final UUID speaker;
        public final String category;
        public final String text;
        public final int count;
        Batch(UUID speaker, String category, String text, int count) {
            this.speaker = speaker;
            this.category = category;
            this.text = text;
            this.count = count;
        }
    }

    /** Nanny -> speaker -> held messages (oldest first). Insertion order = who waited first. */
    private final Map<UUID, LinkedHashMap<UUID, Deque<Held>>> held = new HashMap<>();
    /** "nanny:speaker" -> times of the messages she took on in the last minute. */
    private final Map<String, Deque<Long>> recent = new HashMap<>();

    /** Holds a message; the oldest one of this speaker is pushed out beyond the limit. */
    public synchronized void hold(UUID nanny, UUID speaker, String category, String text, long now) {
        if (nanny == null || speaker == null || text == null || text.isBlank()) return;
        Deque<Held> q = held.computeIfAbsent(nanny, k -> new LinkedHashMap<>())
                .computeIfAbsent(speaker, k -> new ArrayDeque<>());
        q.addLast(new Held(category, text, now));
        while (q.size() > MAX_HELD_PER_SPEAKER) q.removeFirst();
    }

    /** True when a message that has not waited too long is held for this Nanny. */
    public synchronized boolean hasPending(UUID nanny, long now, long maxWaitMs) {
        purge(nanny, now, maxWaitMs);
        LinkedHashMap<UUID, Deque<Held>> m = held.get(nanny);
        return m != null && !m.isEmpty();
    }

    /** Takes the speaker who has waited longest with all their held messages; null when none. */
    public synchronized Batch take(UUID nanny, long now, long maxWaitMs) {
        purge(nanny, now, maxWaitMs);
        LinkedHashMap<UUID, Deque<Held>> m = held.get(nanny);
        if (m == null || m.isEmpty()) return null;
        UUID best = null;
        long bestAt = Long.MAX_VALUE;
        for (Map.Entry<UUID, Deque<Held>> e : m.entrySet()) {
            long at = e.getValue().peekFirst().atMs;
            if (at < bestAt) { bestAt = at; best = e.getKey(); }
        }
        Deque<Held> q = m.remove(best);
        if (m.isEmpty()) held.remove(nanny);
        List<String> parts = new ArrayList<>();
        String category = null;
        for (Held h : q) {
            parts.add(h.text);
            category = h.category; // the newest message decides
        }
        return new Batch(best, category, String.join("\n", parts), parts.size());
    }

    /** Drops what has waited too long; returns how many messages were dropped. */
    public synchronized int purge(UUID nanny, long now, long maxWaitMs) {
        LinkedHashMap<UUID, Deque<Held>> m = held.get(nanny);
        if (m == null) return 0;
        int dropped = 0;
        java.util.Iterator<Map.Entry<UUID, Deque<Held>>> it = m.entrySet().iterator();
        while (it.hasNext()) {
            Deque<Held> q = it.next().getValue();
            while (!q.isEmpty() && now - q.peekFirst().atMs > maxWaitMs) {
                q.removeFirst();
                dropped++;
            }
            if (q.isEmpty()) it.remove();
        }
        if (m.isEmpty()) held.remove(nanny);
        return dropped;
    }

    /**
     * The hard cap against spam: counts one message of this speaker for this Nanny and says
     * whether it is still within {@code maxPerMinute} in the last minute (0 or less = no cap).
     * A refused message is not counted.
     */
    public synchronized boolean allowMessage(UUID nanny, UUID speaker, long now, int maxPerMinute) {
        if (maxPerMinute <= 0) return true;
        String key = nanny + ":" + speaker;
        Deque<Long> q = recent.computeIfAbsent(key, k -> new ArrayDeque<>());
        while (!q.isEmpty() && now - q.peekFirst() >= MINUTE_MS) q.removeFirst();
        if (q.size() >= maxPerMinute) return false;
        q.addLast(now);
        if (recent.size() > 2000) {
            recent.values().removeIf(d -> d.isEmpty() || now - d.peekLast() >= MINUTE_MS);
        }
        return true;
    }

    /** Forgets everything held for one Nanny (when she is removed). */
    public synchronized void forget(UUID nanny) {
        held.remove(nanny);
        String prefix = nanny + ":";
        recent.keySet().removeIf(k -> k.startsWith(prefix));
    }
}
