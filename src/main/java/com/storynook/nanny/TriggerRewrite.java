package com.storynook.nanny;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * AI tier, second chance for a due trigger word (pure Java, unit tested). When the model's reply leaves the
 * word out and no written line can replace it ({@link TriggerSwap}), ONE more tiny call asks the model to
 * edit that single line so the word sits in it. This class holds the prompt, the request body and the
 * acceptance check; the engine does the calling. The edited line is spoken only when {@link #check} accepts
 * it; otherwise the original line is spoken and the word stays due.
 */
public final class TriggerRewrite {
    private TriggerRewrite() {}

    /** The instruction of the rewrite call (no persona, no history). */
    public static final String SYSTEM =
            "You edit one line of dialogue so that it contains the given word exactly once, as ordinary speech. "
          + "Only add: slip the word in, or add a few words (six at most) before, inside or after the line. "
          + "Never remove, replace or reorder any of the line's own words, and never change its tense. "
          + "The line must stay true and natural. Output only the edited line. "
          + "If the word cannot be added so that the line stays natural and true, output exactly NONE.";

    public static final int MAX_TOKENS = 120;
    public static final double TEMPERATURE = 0.3;

    /** Length of the edited line against the original, and the words it may add. */
    static final double MIN_LENGTH = 0.60, MAX_LENGTH = 1.60;
    static final int EXTRA_WORDS = 12;
    /** At least this share of the original's content words must still be there; at most this many new ones. */
    static final double MIN_KEPT = 0.5;
    static final int MAX_NEW_WORDS = 3;

    /** The user message of the rewrite call. */
    public static String userMessage(String word, String line) {
        return userMessage(word, line, null);
    }

    /** The same, plus (when the word has approved phrasings and is not allowed bare) the forms it must be used in. */
    public static String userMessage(String word, String line, WordPhrases phrases) {
        String msg = "Word: " + word + "\nLine: " + line;
        if (phrases != null && !phrases.phrasesFor(word).isEmpty() && !phrases.anyUseFits(word))
            msg += "\nUse it as one of: " + String.join(", ", phrases.phrasesFor(word));
        return msg;
    }

    /** The request body (model, two messages, low max_tokens and temperature); the caller adds the reasoning effort. */
    public static String requestBody(String model, String word, String line) {
        return requestBody(model, word, line, null);
    }

    public static String requestBody(String model, String word, String line, WordPhrases phrases) {
        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.addProperty("temperature", TEMPERATURE);
        body.addProperty("max_tokens", MAX_TOKENS);
        JsonArray messages = new JsonArray();
        messages.add(message("system", SYSTEM));
        messages.add(message("user", userMessage(word, line, phrases)));
        body.add("messages", messages);
        return body.toString();
    }

    private static JsonObject message(String role, String content) {
        JsonObject m = new JsonObject();
        m.addProperty("role", role);
        m.addProperty("content", content);
        return m;
    }

    /** The model's answer as a bare line: trimmed, a leading "Line:" and quotes around the whole line removed. */
    public static String clean(String raw) {
        if (raw == null) return null;
        String t = raw.trim();
        if (t.regionMatches(true, 0, "Line:", 0, 5)) t = t.substring(5).trim();
        if (t.length() >= 2) {
            char a = t.charAt(0), b = t.charAt(t.length() - 1);
            boolean wrapped = (a == '"' && b == '"') || (a == '“' && b == '”');
            String inner = wrapped ? t.substring(1, t.length() - 1) : "";
            if (wrapped && inner.indexOf('"') < 0 && inner.indexOf('“') < 0 && inner.indexOf('”') < 0) t = inner.trim();
        }
        return t;
    }

    /** The outcome of the check: accepted, or the short reason it was not (used in the log and the test event). */
    public record Verdict(boolean accepted, String why) {
        static Verdict yes() { return new Verdict(true, "ok"); }
        static Verdict no(String why) { return new Verdict(false, why); }
        /** "accepted" or "rejected:<why>". */
        public String outcome() { return accepted ? "accepted" : "rejected:" + why; }
    }

    private static final Pattern MARKUP = Pattern.compile("[<>\\[\\]{}*]");
    private static final Pattern TRIGGER_TALK = Pattern.compile("\\b(trigger\\w*|hypno\\w*|words?)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+(?:['’-][\\p{L}\\p{N}]+)*");
    private static final String QUOTES = "\"'`“”‘’«»";
    private static final Set<String> STOP = Set.of("the", "and", "but", "you", "your", "are", "was", "were", "for", "with",
            "that", "this", "have", "has", "had", "not", "can", "will", "just", "now", "very", "all", "too", "its",
            "from", "they", "them", "their", "there", "then", "than", "what", "when", "who", "how", "she", "her", "him",
            "his", "our", "out", "off", "get", "got", "let", "one", "some", "any", "been", "being", "into");

    /**
     * Accepts the edited line only when it is plainly the original with the word worked in.
     *
     * @param foul true when a line holds a listed foul word (the same guard the replies pass)
     */
    public static Verdict check(String word, String original, String edited, Predicate<String> foul) {
        return check(word, original, edited, foul, null);
    }

    /** As above; with phrases, the word must also sit inside one of its approved phrasings (reason "phrasing"), checked last. */
    public static Verdict check(String word, String original, String edited, Predicate<String> foul, WordPhrases phrases) {
        if (word == null || word.isBlank() || original == null || original.isBlank()) return Verdict.no("input");
        if (edited == null || edited.isBlank()) return Verdict.no("empty");
        String e = edited.trim();
        String o = original.trim();
        if (isDeclined(e)) return Verdict.no("declined");
        if (e.indexOf('\n') >= 0) return Verdict.no("several_lines");
        if (MARKUP.matcher(e).find()) return Verdict.no("markup");
        if (e.equalsIgnoreCase("<SKIP>")) return Verdict.no("markup");
        // the word: whole word, exactly once
        Matcher m = Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(word.trim()) + "(?![\\p{L}\\p{N}])",
                Pattern.CASE_INSENSITIVE).matcher(e);
        if (!m.find()) return Verdict.no("word_missing");
        int start = m.start(), end = m.end();
        if (m.find() || !TriggerWeave.said(e, word)) return Verdict.no("word_count");
        String shown = e.substring(start, end);
        if (shown.length() > 1 && shown.equals(shown.toUpperCase(Locale.ROOT)) && !shown.equals(shown.toLowerCase(Locale.ROOT)))
            return Verdict.no("capitals");
        if (start > 0 && QUOTES.indexOf(e.charAt(start - 1)) >= 0) return Verdict.no("quoted");
        if (end < e.length() && QUOTES.indexOf(e.charAt(end)) >= 0) return Verdict.no("quoted");
        if (!hasLetter(e.substring(0, start))) return Verdict.no("first_word");
        if (!hasLetter(e.substring(end))) return Verdict.no("last_word");
        // size
        double ratio = (double) e.length() / o.length();
        if (ratio < MIN_LENGTH || ratio > MAX_LENGTH) return Verdict.no("length");
        if (words(e).size() > words(o).size() + EXTRA_WORDS) return Verdict.no("too_many_words");
        // the meaning: most of the original's content words survive, hardly any new ones appear
        Set<String> before = content(o), after = content(e);
        after.remove(word.trim().toLowerCase(Locale.ROOT));
        if (!before.isEmpty()) {
            int kept = 0;
            for (String w : before) if (after.contains(w)) kept++;
            if ((double) kept / before.size() < MIN_KEPT) return Verdict.no("meaning");
        }
        int added = 0;
        for (String w : after) if (!before.contains(w)) added++;
        if (added > MAX_NEW_WORDS) return Verdict.no("meaning");
        // nothing she must not say
        Matcher t = TRIGGER_TALK.matcher(e);
        while (t.find()) {
            if (!Pattern.compile("\\b" + Pattern.quote(t.group()) + "\\b", Pattern.CASE_INSENSITIVE).matcher(o).find()
                    && !t.group().equalsIgnoreCase(word.trim())) return Verdict.no("mentions_trigger");
        }
        if (foul != null && foul.test(e)) return Verdict.no("language");
        // only additions: every word of her own line is still there, in the same order
        List<String> ow = words(o.toLowerCase(Locale.ROOT)), ew = words(e.toLowerCase(Locale.ROOT));
        int at = 0;
        for (String w : ew) if (at < ow.size() && w.equals(ow.get(at))) at++;
        if (at < ow.size()) return Verdict.no("changed_words");
        if (phrases != null && !phrases.fits(word.trim(), e)) return Verdict.no("phrasing");
        return Verdict.yes();
    }

    /** True when the edit is just NONE (any case; blanks, quotes and trailing punctuation around it ignored). */
    static boolean isDeclined(String e) {
        String t = e.trim();
        int a = 0, b = t.length();
        while (a < b && (QUOTES.indexOf(t.charAt(a)) >= 0 || Character.isWhitespace(t.charAt(a)))) a++;
        while (b > a && (QUOTES.indexOf(t.charAt(b - 1)) >= 0 || Character.isWhitespace(t.charAt(b - 1))
                || ".!?,;:".indexOf(t.charAt(b - 1)) >= 0)) b--;
        return t.substring(a, b).equalsIgnoreCase("NONE");
    }

    private static boolean hasLetter(String s) {
        for (int i = 0; i < s.length(); i++) if (Character.isLetterOrDigit(s.charAt(i))) return true;
        return false;
    }

    private static List<String> words(String s) {
        List<String> out = new ArrayList<>();
        Matcher m = WORD.matcher(s);
        while (m.find()) out.add(m.group());
        return out;
    }

    /** Lower-case words of 3 or more letters that are not everyday filler. */
    private static Set<String> content(String s) {
        Set<String> out = new LinkedHashSet<>();
        for (String w : words(s)) {
            String l = w.toLowerCase(Locale.ROOT).replace('’', '\'');
            if (l.length() >= 3 && !STOP.contains(l)) out.add(l);
        }
        return out;
    }
}
