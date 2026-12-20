package com.storynook.nanny;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.storynook.nanny.NannyData.MoodTier;

/**
 * Decides WHEN a Nanny slips her little's hypnosis trigger word into what she says, and WHICH of
 * their words (pure Java, unit tested). The wording is left to her reply (the AI tier) or to a
 * written line that already holds the word ({@link WeaveLines}, the written tiers); the choice is kept here so it stays rare and hard to
 * predict.
 *
 * <ul>
 *   <li>Each reply to the little has a small chance of carrying a word (more while they are
 *       punished, more for a stricter mood and a worse score band).</li>
 *   <li>After a use, and after the hypnosis itself, she leaves the words alone for a few minutes
 *       with jitter (shorter for a stricter mood and a worse band).</li>
 *   <li>Never in two consecutive lines: the line after a request is always left alone.</li>
 *   <li>Never while the little is asleep, and never when they have not opted in.</li>
 *   <li>With two active words she alternates rather than repeating the last one.</li>
 *   <li>A word counts as used only when her line really contains it (whole word, any case):
 *       {@link #said}. If the reply left it out it stays wanted.</li>
 * </ul>
 */
public final class TriggerWeave {

    /** The chance on one reply, in ordinary times and while the little is under punishment. */
    public static final double CHANCE = 0.10;
    public static final double CHANCE_PUNISHED = 0.25;
    /** The most the chance can grow to. */
    public static final double CHANCE_MAX = 0.60;

    /** After the hypnosis, and after each use, she does not use the word for this long (before the mood scale). */
    static final long REST_MIN_MS = 3 * 60_000L;
    static final long REST_MAX_MS = 9 * 60_000L;
    /** A request nobody honoured is dropped after this long (the next one starts a new rest). */
    static final long PENDING_MAX_MS = 15 * 60_000L;

    /** What the policy needs to know about this moment (the wiring reads it from the game). */
    public record Context(MoodTier tier, DisciplineDispatcher.Band band, boolean punished, boolean asleep, int permission) {
        /** Calm, awake, opted in (mostly for tests). */
        public static Context plain() {
            return new Context(MoodTier.CARING, DisciplineDispatcher.Band.NONE, false, false, 2);
        }
    }

    private static final class State {
        long notBefore;
        boolean pending;
        long pendingSince;
        boolean skipNext;
        String lastWord;
    }

    private final Map<String, State> states = new ConcurrentHashMap<>();
    private final Random random;

    public TriggerWeave() { this(new Random()); }

    public TriggerWeave(Random random) { this.random = random; }

    private static String key(UUID nanny, UUID little) { return nanny + ":" + little; }

    /** How much more often she uses the words: 1.0 for a gentle mood and a good record, up to about 2.2. */
    public static double boost(MoodTier tier, DisciplineDispatcher.Band band) {
        double t = tier == MoodTier.WARDEN ? 1.6 : tier == MoodTier.STRICT ? 1.3 : 1.0;
        double b;
        if (band == null) b = 1.0;
        else switch (band) {
            case MODERATE: b = 1.1; break;
            case SERIOUS:  b = 1.2; break;
            case SEVERE:
            case FLOOR:    b = 1.4; break;
            default:       b = 1.0; break;
        }
        return t * b;
    }

    /** The chance that one reply carries a word. */
    public static double chanceFor(Context c) {
        double base = c.punished() ? CHANCE_PUNISHED : CHANCE;
        return Math.min(CHANCE_MAX, base * boost(c.tier(), c.band()));
    }

    /** The old form: the caller gives the chance and the calm context applies. */
    public String due(UUID nanny, UUID little, List<String> triggers, long now, double chance) {
        return due(nanny, little, triggers, now, chance, 1.0, Context.plain());
    }

    /** Called once for each line she is about to say to this little. Returns the word to work into it, or null. */
    public String due(UUID nanny, UUID little, List<String> triggers, long now, Context ctx) {
        return due(nanny, little, triggers, now, chanceFor(ctx), boost(ctx.tier(), ctx.band()), ctx);
    }

    private String due(UUID nanny, UUID little, List<String> triggers, long now, double chance, double boost, Context ctx) {
        if (nanny == null || little == null) return null;
        String k = key(nanny, little);
        List<String> words = new ArrayList<>();
        if (triggers != null) {
            for (String t : triggers) {
                String w = sayable(t);
                if (w != null && !words.contains(w)) words.add(w);
            }
        }
        if (words.isEmpty() || ctx.permission() <= 0) {   // nothing to use, or they did not opt in
            states.remove(k);
            return null;
        }
        State s = states.get(k);
        if (s == null) {
            s = new State();
            s.notBefore = now + rest(boost);
            states.put(k, s);
            return null;
        }
        if (ctx.asleep()) return null;                       // not while they sleep: nothing is counted either
        if (s.skipNext) { s.skipNext = false; return null; }   // never in two lines in a row
        if (s.pending && now - s.pendingSince > PENDING_MAX_MS) {
            s.pending = false;
            s.notBefore = now + rest(boost);
        }
        if (!s.pending) {
            if (now < s.notBefore || random.nextDouble() >= chance) return null;
            s.pending = true;
            s.pendingSince = now;
        }
        List<String> pool = new ArrayList<>(words);
        if (pool.size() > 1 && s.lastWord != null) pool.remove(s.lastWord);   // alternate between two words
        String word = pool.get(random.nextInt(pool.size()));
        s.lastWord = word;
        s.skipNext = true;
        return word;
    }

    /** She said the word: she leaves it alone for a few minutes. */
    public void used(UUID nanny, UUID little, long now) {
        used(nanny, little, now, 1.0);
    }

    public void used(UUID nanny, UUID little, long now, double boost) {
        if (nanny == null || little == null) return;
        State s = states.computeIfAbsent(key(nanny, little), x -> new State());
        s.pending = false;
        s.notBefore = now + rest(boost);
    }

    /** True once she has started keeping track for this little. */
    public boolean knows(UUID nanny, UUID little) {
        return nanny != null && little != null && states.containsKey(key(nanny, little));
    }

    /** True while she wants to say a word that she has not said yet. */
    public boolean pending(UUID nanny, UUID little) {
        State s = nanny == null || little == null ? null : states.get(key(nanny, little));
        return s != null && s.pending;
    }

    private long rest(double boost) {
        double scale = 1.0 / Math.max(1.0, boost);
        long base = REST_MIN_MS + (long) (random.nextDouble() * (REST_MAX_MS - REST_MIN_MS));
        return Math.round(base * scale);
    }

    /** Her line really contains the word (a whole word, any case; "/" alternatives each count). */
    public static boolean said(String line, String trigger) {
        return com.storynook.Event_Listeners.HypnoMatcher.matches(line, trigger, true, false);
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
