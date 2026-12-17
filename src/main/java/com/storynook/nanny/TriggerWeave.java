package com.storynook.nanny;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Decides WHEN a Nanny slips her little's hypnosis trigger word into what she says. The wording is
 * left to her reply; the choice is kept here so it stays rare and hard to predict. There is no
 * clock to learn: each reply to her little has a small chance of carrying the word (a larger one
 * while the little is being punished), and after a use she leaves it alone for a few minutes. Any
 * line of hers that happens to contain the word counts as a use. Pure Java, no Bukkit.
 */
public final class TriggerWeave {

    /** The chance on one reply, in ordinary times and while the little is under punishment. */
    public static final double CHANCE = 0.10;
    public static final double CHANCE_PUNISHED = 0.25;

    /** After the hypnosis, and after each use, she does not use the word for this long. */
    static final long REST_MIN_MS = 3 * 60_000L;
    static final long REST_MAX_MS = 9 * 60_000L;

    private static final class State {
        long notBefore;
        boolean pending;
    }

    private final Map<String, State> states = new ConcurrentHashMap<>();
    private final Random random;

    public TriggerWeave() { this(new Random()); }

    public TriggerWeave(Random random) { this.random = random; }

    private static String key(UUID nanny, UUID little) { return nanny + ":" + little; }

    /**
     * Called once for each reply she is about to make to this little. Returns the word to work
     * into it, or null. Once a reply has been chosen the word stays wanted (also for the replies
     * after it) until {@link #used} says she really said it.
     */
    public String due(UUID nanny, UUID little, List<String> triggers, long now, double chance) {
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
            states.remove(k);
            return null;
        }
        State s = states.get(k);
        if (s == null) {
            s = new State();
            s.notBefore = now + rest();
            states.put(k, s);
            return null;
        }
        if (!s.pending) {
            if (now < s.notBefore || random.nextDouble() >= chance) return null;
            s.pending = true;
        }
        return words.get(random.nextInt(words.size()));
    }

    /** She said the word: she leaves it alone for a few minutes. */
    public void used(UUID nanny, UUID little, long now) {
        if (nanny == null || little == null) return;
        State s = states.computeIfAbsent(key(nanny, little), x -> new State());
        s.pending = false;
        s.notBefore = now + rest();
    }

    /** True once she has started keeping track for this little. */
    public boolean knows(UUID nanny, UUID little) {
        return nanny != null && little != null && states.containsKey(key(nanny, little));
    }

    private long rest() {
        return REST_MIN_MS + (long) (random.nextDouble() * (REST_MAX_MS - REST_MIN_MS));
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
