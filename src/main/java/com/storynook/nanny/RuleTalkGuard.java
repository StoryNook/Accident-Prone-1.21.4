package com.storynook.nanny;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keeps the Nanny from quoting the rulebook at every turn (pure, no Bukkit, unit tested).
 *
 * <p>The rules are given to the AI so SHE can judge behaviour; she should talk like a person and
 * name a rule only when the little has just broken one or asks about them. The prompt says so. This
 * is the safety net for when the model leans on the boilerplate anyway ("You know the rules,
 * little one."): in the reply right after one that already used the word, or in her own event
 * reactions, that stock clause is cut out and the rest of the reply stays as it was. A reply is
 * never replaced and never emptied; when cutting would leave nothing it is left alone.
 */
public final class RuleTalkGuard {

    private RuleTalkGuard() {}

    private static final Pattern RULE_WORD = Pattern.compile("\\brules?\\b", Pattern.CASE_INSENSITIVE);

    private static final String CORE =
            "^\\s*(?:you (?:already )?know|remember|don'?t forget|as you know)(?: very well)?,? "
            + "(?:the|my|nanny'?s|these|our|house) rules?\\b";
    /** A pet-name or the little's name after the stock phrase ("..., little one"). */
    private static final String VOCATIVE =
            "(?:,\\s*(?:little one|little|sweetheart|sweetie|dear|darling|lovebug|honey|(?-i:[A-Z][\\w\u00a7]{1,20})))?";
    /** The stock phrase as a sentence of its own ("You know the rules, little one."). */
    private static final Pattern LEADING_SENTENCE = Pattern.compile(
            CORE + VOCATIVE + "\\s*[.!?]?\\s*$", Pattern.CASE_INSENSITIVE);
    /** The stock phrase opening a longer sentence ("You know the rules, ask first."). */
    private static final Pattern LEADING_CLAUSE = Pattern.compile(
            CORE + "[,;:]\\s*", Pattern.CASE_INSENSITIVE);
    /** A whole sentence that only says it ("Rules are rules.", "The rules are the rules, little one."). */
    private static final Pattern WHOLE = Pattern.compile(
            "^\\s*(?:the )?rules are (?:the )?rules\\b[^.!?]{0,20}[.!?]?\\s*$", Pattern.CASE_INSENSITIVE);
    /** The stock phrase tacked on at the end ("..., you know the rules."). */
    private static final Pattern TRAILING = Pattern.compile(
            "[,;]?\\s*(?:as )?you know (?:the|my|nanny'?s) rules[^,.;:!?]{0,12}(?=[.!?]?\\s*$)",
            Pattern.CASE_INSENSITIVE);

    /** True when the text uses the word "rule" or "rules". */
    public static boolean mentionsRule(String reply) {
        return reply != null && RULE_WORD.matcher(reply).find();
    }

    /**
     * The reply with the stock "you know the rules" clause cut out, or the reply itself when
     * nothing needs cutting, when nothing would be left, or when {@code active} is false.
     *
     * @param active true when the guard applies: the previous reply to this little already said
     *               "rule(s)", or this is her own reaction to an event; false when the little asked
     *               about the rules
     */
    public static String strip(String reply, boolean active) {
        if (!active || reply == null || !mentionsRule(reply)) return reply;
        String[] sentences = reply.split("(?<=[.!?])\\s+");
        StringBuilder out = new StringBuilder();
        for (String sentence : sentences) {
            String s = sentence;
            if (WHOLE.matcher(s).matches() || LEADING_SENTENCE.matcher(s).find()) continue;
            Matcher lead = LEADING_CLAUSE.matcher(s);
            if (lead.find()) s = capitalise(s.substring(lead.end()));
            s = TRAILING.matcher(s).replaceFirst("");
            s = s.trim();
            if (s.isEmpty() || s.matches("[.!?,;:\\s]*")) continue;
            if (!s.matches(".*[.!?]$") && sentence.matches(".*[.!?]\\s*$")) s = s + sentence.trim().charAt(sentence.trim().length() - 1);
            if (out.length() > 0) out.append(' ');
            out.append(s);
        }
        String result = out.toString().trim();
        return result.isEmpty() ? reply : result;
    }

    private static final Pattern NUMBERED = Pattern.compile("(?:^|\\s)\\(?\\d{1,2}[.)]\\s+\\S");
    private static final String FALLBACK = "Behave yourself, little one.";

    /**
     * A reply that lists numbered items (a rulebook read out) is cut at the first item: the list is
     * only ever given by the scripted recital when the little asks. Replies with fewer than two
     * numbered items, or that do not mention rules at all, are left alone. When nothing is left
     * before the list a short line stands in, so she is never silent mid-conversation.
     */
    public static String stripRuleList(String reply) {
        if (reply == null || !mentionsRule(reply)) return reply;
        Matcher m = NUMBERED.matcher(reply);
        int first = -1;
        int count = 0;
        while (m.find()) {
            if (count == 0) first = m.start();
            count++;
        }
        if (count < 2) return reply;
        String before = reply.substring(0, first).trim();
        // A lead-in like "These are my rules:" goes with the list.
        int cut = Math.max(before.lastIndexOf(". "), Math.max(before.lastIndexOf("! "), before.lastIndexOf("? ")));
        if (mentionsRule(before) && before.endsWith(":")) before = cut >= 0 ? before.substring(0, cut + 1).trim() : "";
        return before.isEmpty() ? FALLBACK : before;
    }

    private static String capitalise(String s) {
        String t = s.trim();
        if (t.isEmpty()) return t;
        return t.substring(0, 1).toUpperCase(Locale.ROOT) + t.substring(1);
    }
}
