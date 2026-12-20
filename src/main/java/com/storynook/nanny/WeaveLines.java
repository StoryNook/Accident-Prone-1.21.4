package com.storynook.nanny;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Written tiers: which of her template lines can carry a due trigger word (pure Java, unit tested).
 * The word is not added to a line and no remark is made for it: she prefers a line of the category
 * she was about to use that already contains it as an ordinary word. If none does she says a normal
 * line and the word stays due.
 */
public final class WeaveLines {

    private WeaveLines() {}

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{[A-Za-z_]+}");

    /** Categories that never carry a word: refusals, redirects, her laxative talk, toilet answers and reminders. */
    private static final String[] NEVER = {
        "language_redirect", "care_request_", "lax_", "potty_", "weave_", "no_crib_for_bed", "cant_carry",
        "change_refused", "mob_warning", "ward_attacked", "ward_low_health", "lava_warning", "hypnotized_ward"
    };

    /** True when a line of this category may carry a due word. */
    public static boolean eligible(String category) {
        if (category == null || category.isEmpty()) return false;
        for (String n : NEVER) if (category.startsWith(n)) return false;
        return true;
    }

    /** The line holds the word as a whole word (any case); placeholders such as {little} are ignored. */
    public static boolean carries(String line, String word) {
        if (line == null || word == null) return false;
        return TriggerWeave.said(PLACEHOLDER.matcher(line).replaceAll(" "), word);
    }

    /** The lines that hold the word and are not in {@code excluded} (lines she used lately). */
    public static List<String> candidates(List<String> lines, String word, java.util.Collection<String> excluded) {
        List<String> out = new ArrayList<>();
        if (lines == null) return out;
        for (String l : lines) {
            if (excluded != null && excluded.contains(l)) continue;
            if (carries(l, word)) out.add(l);
        }
        return out;
    }
}
