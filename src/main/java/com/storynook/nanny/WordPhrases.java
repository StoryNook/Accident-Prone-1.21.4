package com.storynook.nanny;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Approved phrasings of the Nanny's trigger words (pure Java, unit tested). Each word has a short list of
 * phrases ("right" : "right now", "all right", ...); an edit that works the word into a line is only spoken
 * when the word sits inside one of them. A word with no entry (a custom player word) is not checked. The
 * lists live under {@code nanny_word_phrases} in HyponosisWords.yml; a server whose file lacks the key uses
 * the list bundled in the jar ({@link #resolve}).
 */
public final class WordPhrases {

    /** The yaml key. */
    public static final String KEY = "nanny_word_phrases";

    private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\p{N}]+(?:'[\\p{L}\\p{N}]+)*");
    private static final WordPhrases EMPTY = new WordPhrases(new LinkedHashMap<>());

    private final Map<String, List<String>> map;

    private WordPhrases(Map<String, List<String>> map) { this.map = map; }

    public static WordPhrases empty() { return EMPTY; }

    /** Builds the table from word -> phrases: lower-cased, blanks and repeats dropped, words without a phrase left out. */
    public static WordPhrases of(Map<String, ? extends List<String>> raw) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        if (raw != null) {
            for (Map.Entry<String, ? extends List<String>> e : raw.entrySet()) {
                if (e.getKey() == null || e.getValue() == null) continue;
                String w = e.getKey().trim().toLowerCase(Locale.ROOT);
                List<String> list = new ArrayList<>();
                for (String p : e.getValue()) {
                    if (p == null) continue;
                    String t = p.trim().toLowerCase(Locale.ROOT).replace('’', '\'');
                    if (!w.isEmpty() && !tokens(t).isEmpty() && !list.contains(t)) list.add(t);
                }
                if (!w.isEmpty() && !list.isEmpty()) out.put(w, List.copyOf(list));
            }
        }
        return new WordPhrases(out);
    }

    /** The configured table when it holds anything, otherwise the bundled one. */
    public static WordPhrases resolve(WordPhrases configured, WordPhrases bundled) {
        if (configured != null && !configured.isEmpty()) return configured;
        return bundled == null ? EMPTY : bundled;
    }

    public boolean isEmpty() { return map.isEmpty(); }

    /** The approved phrases of the word, lower case; empty when it has none. */
    public List<String> phrasesFor(String word) {
        if (word == null) return List.of();
        List<String> l = map.get(word.trim().toLowerCase(Locale.ROOT));
        return l == null ? List.of() : l;
    }

    /** True when the word has an entry that is just the bare word (any use fits). */
    public boolean anyUseFits(String word) {
        String w = word == null ? "" : word.trim().toLowerCase(Locale.ROOT);
        for (String p : phrasesFor(w)) if (tokens(p).equals(List.of(w))) return true;
        return false;
    }

    /**
     * True when the word has no entry, or when every occurrence of the word in the line lies inside an
     * occurrence of one of its phrases (whole words, case-insensitive, only blanks between a phrase's words).
     */
    public boolean fits(String word, String line) {
        List<String> phrases = phrasesFor(word);
        if (phrases.isEmpty()) return true;
        if (anyUseFits(word)) return true;
        String w = word.trim().toLowerCase(Locale.ROOT);
        List<String> tok = new ArrayList<>();
        List<int[]> pos = new ArrayList<>();
        String norm = line == null ? "" : line.toLowerCase(Locale.ROOT).replace('’', '\'');
        Matcher m = TOKEN.matcher(norm);
        while (m.find()) { tok.add(m.group()); pos.add(new int[] {m.start(), m.end()}); }
        boolean any = false;
        for (int i = 0; i < tok.size(); i++) {
            if (!tok.get(i).equals(w)) continue;
            any = true;
            if (!covered(i, tok, pos, norm, phrases)) return false;
        }
        return any;
    }

    private static boolean covered(int at, List<String> tok, List<int[]> pos, String norm, List<String> phrases) {
        for (String p : phrases) {
            List<String> pt = tokens(p);
            for (int s = Math.max(0, at - pt.size() + 1); s <= at && s + pt.size() <= tok.size(); s++) {
                boolean ok = true;
                for (int k = 0; k < pt.size() && ok; k++) {
                    if (!tok.get(s + k).equals(pt.get(k))) ok = false;
                    else if (k > 0 && !norm.substring(pos.get(s + k - 1)[1], pos.get(s + k)[0]).trim().isEmpty()) ok = false;
                }
                if (ok) return true;
            }
        }
        return false;
    }

    private static List<String> tokens(String s) {
        List<String> out = new ArrayList<>();
        Matcher m = TOKEN.matcher(s.toLowerCase(Locale.ROOT).replace('’', '\''));
        while (m.find()) out.add(m.group());
        return out;
    }
}
