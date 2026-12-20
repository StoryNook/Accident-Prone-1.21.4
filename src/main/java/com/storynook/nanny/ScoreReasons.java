package com.storynook.nanny;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Why the behaviour score fell, in short plain phrases (pure Java, unit tested). The model is told
 * these as facts, so it never has to invent a reason for a punishment.
 *
 * <p>One instance per Nanny; it keeps the last {@link #KEEP} reasons per little, in memory only
 * (a restart forgets them, and only the last {@link #RECENT_MS} count anyway).
 * {@link BehaviorScoreboard} adds a reason whenever a signal lowers the score.
 */
public final class ScoreReasons {

    /** Entries kept per little. */
    public static final int KEEP = 5;
    /** How long a reason still counts as recent. */
    public static final long RECENT_MS = 30L * 60_000L;

    /** One reason with the time it happened. */
    public record Entry(long at, String phrase) {}

    private final Map<UUID, Deque<Entry>> byLittle = new HashMap<>();

    /**
     * The phrase for a score signal (the tag BehaviorScoreboard.record gets), or null when the signal
     * is no deed of the little's (a debug change, her own threat, a reward).
     */
    public static String phraseFor(String signal) {
        if (signal == null) return null;
        switch (signal) {
            case "potty_disobeyed":              return "used the toilet after you said no";
            case "potty_without_asking":         return "used the toilet without asking you";
            case "diaper_punishment_violated":   return "used the toilet during the diaper punishment";
            case "changed_self_to_less":         return "changed themselves without asking";
            case "left_crib_without_leave":      return "left the crib you put them in";
            case "laxative_cleared":             return "got rid of the laxative you gave them";
            case "nanny_assaulted":              return "hit you";
            case "diaper_order_ignored":         return UseDiaperOrder.SCORE_REASON;
            case "chat_naughty":                 return "used rude or naughty words";
            case "ai_judgment":                  return "talked back to you";
            default:                             return null;
        }
    }

    /** Adds the reason for a signal that lowered the score (nothing when delta is not negative or the signal has no phrase). */
    public synchronized void addSignal(UUID little, long now, String signal, int delta) {
        if (delta >= 0) return;
        String phrase = phraseFor(signal);
        if (phrase != null) add(little, now, phrase);
    }

    /** Longest quote of the little's own words in a reason. */
    static final int SAID_MAX = 60;

    /**
     * The phrase for a signal that lowered the score by {@code delta}, knowing what the little said.
     * A -1 from {@code ai_judgment} records nothing at all (too small to be a deed); worse records
     * what they actually said, shortened.
     */
    public static String phraseFor(String signal, int delta, String said) {
        if ("ai_judgment".equals(signal)) {
            if (delta > -2) return null;
            String q = shorten(said);
            return q == null ? "talked back to you" : "said \"" + q + "\"";
        }
        return phraseFor(signal);
    }

    /** The message cut to {@link #SAID_MAX} characters, whitespace squeezed; null when empty. */
    static String shorten(String said) {
        if (said == null) return null;
        String t = said.replaceAll("\\s+", " ").trim();
        if (t.isEmpty()) return null;
        return t.length() <= SAID_MAX ? t : t.substring(0, SAID_MAX - 3).trim() + "...";
    }

    /** As {@link #addSignal(UUID, long, String, int)}, knowing what the little said (null when unknown). */
    public synchronized void addSignal(UUID little, long now, String signal, int delta, String said) {
        if (delta >= 0) return;
        String phrase = phraseFor(signal, delta, said);
        if (phrase != null) add(little, now, phrase);
    }

    public synchronized void add(UUID little, long now, String phrase) {
        if (little == null || phrase == null || phrase.isBlank()) return;
        Deque<Entry> q = byLittle.computeIfAbsent(little, k -> new ArrayDeque<>());
        q.addFirst(new Entry(now, phrase));
        while (q.size() > KEEP) q.removeLast();
    }

    /** The recent reasons for the prompt, newest first, repeats merged ("... (3 times)"). */
    public synchronized List<String> recent(UUID little, long now) {
        Deque<Entry> q = byLittle.get(little);
        return q == null ? List.of() : format(new ArrayList<>(q), now);
    }

    /** Pure part: entries newest first in, phrases out. Reasons older than {@link #RECENT_MS} are left out. */
    static List<String> format(List<Entry> newestFirst, long now) {
        Map<String, Integer> counts = new LinkedHashMap<>();   // keeps the order of first (newest) sighting
        for (Entry e : newestFirst) {
            if (e == null || now - e.at() > RECENT_MS) continue;
            counts.merge(e.phrase(), 1, Integer::sum);
        }
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Integer> c : counts.entrySet()) {
            out.add(c.getValue() > 1 ? c.getKey() + " (" + c.getValue() + " times)" : c.getKey());
        }
        return out;
    }
}
