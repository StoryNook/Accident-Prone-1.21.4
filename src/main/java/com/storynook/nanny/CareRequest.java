package com.storynook.nanny;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Pure helpers for "the little asked for a drink / food / a change". No Bukkit imports.
 */
public final class CareRequest {

    private CareRequest() {}

    public enum Kind { DRINK, FOOD, CHANGE }

    private static final Pattern REFUSAL = Pattern.compile(
            "\\b(not|don't|dont|do not|no more|never)\\b[^.?!]{0,20}\\b(thirsty|hungry|drink|water|food|eat|change|changed)\\b");
    private static final Pattern CHANGE = Pattern.compile(
            "\\b(change me|change my|need a change|need changing|needs changing|need to be changed|diaper change|nappy change|can you change|please change)\\b");
    private static final Pattern DRINK_STATE = Pattern.compile("\\b(thirsty|parched)\\b");
    private static final Pattern DRINK_WORD = Pattern.compile("\\b(drink|water|bottle|juice|milk|sippy)\\b");
    private static final Pattern FOOD_STATE = Pattern.compile("\\b(hungry|starving)\\b");
    private static final Pattern FOOD_WORD = Pattern.compile("\\b(food|eat|snack|lunch|dinner|breakfast)\\b");
    private static final Pattern REQUEST_PHRASE = Pattern.compile(
            "\\b(can i|may i|could i|can you|could you|please|i need|i want|i'd like|give me|get me|some|have a|something to)\\b");

    public static Kind detect(String message) {
        if (message == null || message.isBlank()) return null;
        String m = message.toLowerCase(Locale.ROOT).replace('’', '\'');
        if (REFUSAL.matcher(m).find()) return null;
        if (CHANGE.matcher(m).find()) return Kind.CHANGE;
        boolean asks = REQUEST_PHRASE.matcher(m).find();
        if (DRINK_STATE.matcher(m).find() || (DRINK_WORD.matcher(m).find() && asks)) return Kind.DRINK;
        if (FOOD_STATE.matcher(m).find() || (FOOD_WORD.matcher(m).find() && asks)) return Kind.FOOD;
        return null;
    }

    public static Kind fromTag(String action) {
        if (action == null) return null;
        switch (action.trim().toLowerCase(Locale.ROOT)) {
            case "drink": return Kind.DRINK;
            case "food": return Kind.FOOD;
            case "change": return Kind.CHANGE;
            default: return null;
        }
    }

    /** Whether a written-line (non-AI) Nanny of this mood agrees to a request at this score. */
    public static boolean grantsWithoutAi(String mood, int score) {
        if (mood == null) return true;
        switch (mood.toUpperCase(Locale.ROOT)) {
            case "STRICT": return score >= -10;
            case "WARDEN": return score >= 0;
            default: return true;
        }
    }
}
