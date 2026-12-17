package com.storynook.nanny;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Decides WHEN a Nanny slips her little's hypnosis trigger word into what she says. The wording is
 * left to her reply; the timing is kept here so it stays rare and hard to spot: a first use some
 * minutes after she notices the suggestion, then long, uneven gaps. Any line of hers that happens to
 * contain the word counts as a use and starts the next gap. Pure Java, no Bukkit.
 */
public final class TriggerWeave {

    static final long FIRST_MIN_MS = 8 * 60_000L;
    static final long FIRST_MAX_MS = 20 * 60_000L;
    static final long NEXT_MIN_MS = 25 * 60_000L;
    static final long NEXT_MAX_MS = 70 * 60_000L;

    private final Map<String, Long> nextDue = new ConcurrentHashMap<>();
    private final Random random;

    public TriggerWeave() { this(new Random()); }

    public TriggerWeave(Random random) { this.random = random; }

    private static String key(UUID nanny, UUID little) { return nanny + ":" + little; }

    /**
     * The word she should work into her next line, or null when it is not time (or there is none she
     * can say). Asking does not use the turn up: call {@link #used} once she has really said it.
     */
    public String due(UUID nanny, UUID little, List<String> triggers, long now) {
        if (nanny == null || little == null) return null;
        String k = key(nanny, little);
        List<String> words = new ArrayList<>();
        if (triggers != null) {
            for (String t : triggers) {
                String w = sayable(t);
                if (w != null && !words.contains(w)) words.add(w);
            }
        }
        if (words.isEmpty()) {
            nextDue.remove(k);
            return null;
        }
        Long at = nextDue.get(k);
        if (at == null) {
            nextDue.put(k, now + between(FIRST_MIN_MS, FIRST_MAX_MS));
            return null;
        }
        if (now < at) return null;
        return words.get(random.nextInt(words.size()));
    }

    /** She said the word: the next use is a long, uneven while away. */
    public void used(UUID nanny, UUID little, long now) {
        if (nanny == null || little == null) return;
        nextDue.put(key(nanny, little), now + between(NEXT_MIN_MS, NEXT_MAX_MS));
    }

    /** True once she has started keeping time for this little. */
    public boolean knows(UUID nanny, UUID little) {
        return nanny != null && little != null && nextDue.containsKey(key(nanny, little));
    }

    private long between(long min, long max) {
        return min + (long) (random.nextDouble() * (max - min));
    }

    /**
     * The form of a trigger she can say in a sentence: the first of its "/" alternatives made of
     * letters only ("owo/uwu/:3" gives "owo"); null when there is none.
     */
    public static String sayable(String trigger) {
        if (trigger == null) return null;
        for (String raw : trigger.split("/")) {
            String alt = raw.trim();
            if (alt.length() < 2) continue;
            boolean letters = true;
            for (int i = 0; i < alt.length(); i++) {
                char c = alt.charAt(i);
                if (!Character.isLetter(c) && c != ' ' && c != '-' && c != (char) 39) { letters = false; break; }
            }
            if (letters) return alt;
        }
        return null;
    }
}
