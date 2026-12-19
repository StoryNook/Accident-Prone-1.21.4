package com.storynook.nanny;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Keeps cursing out of what she says, in any mood (pure code, no Bukkit, unit tested).
 *
 * The prompt tells the model once ({@link PromptText#CONTENT_RULE}); this is the same rule enforced in
 * code, because a small model sometimes ignores a prompt. A reply that contains one of the listed
 * words (whole words only, any case, light disguises such as f*ck or sh1t included) is swapped for a
 * written line in her mood's voice. The list is {@code forbidden_output_words} in nanny_behavior_words.yml.
 */
public final class LanguageGuard {

    /** Used when the yaml has no list (an old data-folder copy). */
    public static final List<String> DEFAULT_WORDS = List.of(
            "fuck", "fucking", "fucked", "fucker", "motherfucker", "shit", "shitty", "bullshit", "bitch", "bitches",
            "bastard", "asshole", "dumbass", "jackass", "dickhead", "cunt", "damn", "damned", "goddamn", "hell",
            "piss", "pissed", "wtf", "stfu");

    private final Pattern pattern;
    private final int size;

    public LanguageGuard(Collection<String> words) {
        List<String> clean = new ArrayList<>();
        if (words != null) for (String w : words) if (w != null && !w.isBlank()) clean.add(w.trim().toLowerCase(Locale.ROOT));
        clean.sort(Comparator.comparingInt(String::length).reversed());
        this.size = clean.size();
        if (clean.isEmpty()) {
            this.pattern = null;
        } else {
            StringBuilder re = new StringBuilder("(?<![a-z0-9])(?:");
            for (int i = 0; i < clean.size(); i++) {
                if (i > 0) re.append('|');
                re.append(Pattern.quote(clean.get(i)));
            }
            re.append(")(?![a-z0-9])");
            this.pattern = Pattern.compile(re.toString());
        }
    }

    public int size() { return size; }

    /** Plain-letter form of common disguises: f*ck, sh1t, f u c k is not handled (too many false hits). */
    static String normalise(String text) {
        String t = text.toLowerCase(Locale.ROOT).replace('’', '\'');
        StringBuilder sb = new StringBuilder(t.length());
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            boolean insideWord = i > 0 && i < t.length() - 1
                    && Character.isLetter(t.charAt(i - 1)) && Character.isLetter(t.charAt(i + 1));
            switch (c) {
                case '*': case '@': case '$': case '#':
                    sb.append(insideWord ? 'u' : c);
                    break;
                case '1': case '!':
                    sb.append(insideWord ? 'i' : c);
                    break;
                case '0':
                    sb.append(insideWord ? 'o' : c);
                    break;
                default:
                    sb.append(c);
            }
        }
        return sb.toString();
    }

    /** True when the text holds a listed word. */
    public boolean violates(String text) {
        if (pattern == null || text == null || text.isEmpty()) return false;
        return pattern.matcher(text.toLowerCase(Locale.ROOT)).find() || pattern.matcher(normalise(text)).find();
    }
}
