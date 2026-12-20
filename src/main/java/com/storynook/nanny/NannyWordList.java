package com.storynook.nanny;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The words a Nanny may choose when she hypnotises a little (pure Java, unit tested). They are
 * everyday words that fit a sentence about anything (now, just, still, ...), so she never has to
 * steer the talk to a topic to say one. The list lives under {@code nanny_words} in
 * HyponosisWords.yml; a server whose file lacks that key (or has it empty) uses the list bundled
 * in the jar, so it works without the file being re-copied. The ordinary {@code words} list
 * (players' clocks, /hypno tab completion) is not touched by any of this.
 */
public final class NannyWordList {

    private NannyWordList() {}

    /** The yaml key. */
    public static final String KEY = "nanny_words";

    /** A word must be at least this long (letters only) to be usable. */
    static final int MIN_LETTERS = 3;

    /** What is used: the configured list when it holds a usable word, otherwise the bundled one. */
    public static List<String> resolve(List<String> configured, List<String> bundled) {
        List<String> c = clean(configured);
        return c.isEmpty() ? clean(bundled) : c;
    }

    /** Keeps the plain single words (letters only, 3 or more), lower case, without repeats. */
    public static List<String> clean(List<String> words) {
        List<String> out = new ArrayList<>();
        if (words == null) return out;
        for (String w : words) {
            if (w == null) continue;
            String t = w.trim().toLowerCase(Locale.ROOT);
            if (t.length() < MIN_LETTERS || !t.matches("[a-z]+")) continue;
            if (!out.contains(t)) out.add(t);
        }
        return out;
    }
}
