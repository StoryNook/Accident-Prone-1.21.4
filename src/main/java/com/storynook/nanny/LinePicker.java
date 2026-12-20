package com.storynook.nanny;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Picks one of her written lines so that she does not repeat herself: a line she used recently
 * for the same situation is not picked again until others have had their turn. Pure, unit tested.
 */
public final class LinePicker {
    /** She never repeats any of her last this-many lines of one situation (fewer when the situation has few lines). */
    public static final int MEMORY = 4;
    /** Situations remembered per speaker before the oldest is forgotten. */
    private static final int MAX_KEYS = 4000;

    private final Map<String, Deque<String>> recent = new ConcurrentHashMap<>();

    /** How many recent lines are kept out for a situation with {@code size} lines: at most half of them. */
    static int window(int size) {
        return Math.max(0, Math.min(MEMORY, size / 2));
    }

    /**
     * @param key   who is speaking and about what, e.g. "nannyId:idle_night:CARING"
     * @param lines the lines to choose from
     */
    public String pick(String key, List<String> lines, Random random) {
        if (lines == null || lines.isEmpty()) return null;
        int window = window(lines.size());
        if (window == 0) return lines.get(random.nextInt(lines.size()));
        if (recent.size() > MAX_KEYS) recent.clear();
        Deque<String> used = recent.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (used) {
            String choice = null;
            for (int tries = 0; tries < 12; tries++) {
                choice = lines.get(random.nextInt(lines.size()));
                if (!used.contains(choice)) break;
                choice = null;
            }
            if (choice == null) {
                for (String l : lines) if (!used.contains(l)) { choice = l; break; }
            }
            if (choice == null) choice = lines.get(random.nextInt(lines.size()));
            used.addLast(choice);
            while (used.size() > window) used.removeFirst();
            return choice;
        }
    }

    /**
     * Like {@link #pick}, but only among the lines that carry {@code word} (see {@link WeaveLines}) and
     * that she has not used lately for this situation. Null when there is no such line: the caller then
     * takes a normal pick and the word stays due.
     */
    public String pickWith(String key, List<String> lines, String word, Random random) {
        if (lines == null || lines.isEmpty() || word == null) return null;
        int window = window(lines.size());
        Deque<String> used = window == 0 ? null : recent.computeIfAbsent(key, k -> new ArrayDeque<>());
        List<String> options;
        if (used == null) {
            options = WeaveLines.candidates(lines, word, null);
            if (options.isEmpty()) return null;
            return options.get(random.nextInt(options.size()));
        }
        synchronized (used) {
            options = WeaveLines.candidates(lines, word, used);
            if (options.isEmpty()) return null;
            String choice = options.get(random.nextInt(options.size()));
            used.addLast(choice);
            while (used.size() > window) used.removeFirst();
            return choice;
        }
    }

    /** Forget everything a speaker said (she was removed). */
    public void forget(String keyPrefix) {
        recent.keySet().removeIf(k -> k.startsWith(keyPrefix));
    }
}
