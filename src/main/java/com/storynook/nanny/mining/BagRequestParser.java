package com.storynook.nanny.mining;

import java.util.Collection;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Pure knowledge: recognises a chat message that asks the Nanny about what she
 * carries ("what are you carrying?", "give me everything", "hand me the iron",
 * "can you hold this"). No Bukkit imports so it is unit-testable directly.
 */
public final class BagRequestParser {

    private BagRequestParser() {}

    /** What the message is asking for. */
    public enum Kind { LIST, GIVE, GIVE_ALL, TAKE }

    /**
     * A parsed request. {@code item} is only set for {@link Kind#GIVE}: the
     * upper-case material name she is being asked to hand over.
     */
    public record Request(Kind kind, String item, int count) {
        /** {@code count} 0 means "all of it". */
        public Request(Kind kind, String item) { this(kind, item, 0); }
    }

    /** "what are you carrying?", "what have you got?" */
    private static final Pattern LIST_CARRYING = Pattern.compile(
            "\\bwhat\\b[^.?!]{0,30}\\b(carrying|holding|got|have)\\b");

    /** "show me your bag", "check the pack" */
    private static final Pattern LIST_BAG = Pattern.compile(
            "\\b(show|check)\\b[^.?!]{0,20}\\b(bag|pack)\\b");

    /** "give me everything", "hand over the lot" */
    private static final Pattern GIVE_ALL_THINGS = Pattern.compile(
            "\\b(give|hand|pass)\\b[^.?!]{0,30}"
            + "\\b(everything|it all|all of it|the lot)\\b");

    /** "empty your bag", "empty the pack" */
    private static final Pattern GIVE_ALL_EMPTY = Pattern.compile(
            "\\bempty (your|the) (bag|pack)\\b");

    /** The verb that says she should hand something over. */
    private static final Pattern GIVE_VERB = Pattern.compile(
            "\\b(give|hand|pass|bring|fetch)\\b|\\b(can|could|may) i (have|get|take|borrow)\\b"
            + "|\\bi (need|want|would like|'d like)\\b|\\bget me\\b");

    /** "2 glass bottles", "a torch": how many she is asked for. */
    private static final Pattern NUMBER = Pattern.compile("\\b(\\d{1,3})\\b");
    private static final Pattern ONE = Pattern.compile("\\b(a|an|one)\\b");

    /** How many were asked for: a number in the message, 1 for "a"/"an"/"one", otherwise 0 (all of it). */
    static int amount(String msg) {
        java.util.regex.Matcher m = NUMBER.matcher(msg);
        if (m.find()) return Math.max(1, Math.min(999, Integer.parseInt(m.group(1))));
        return ONE.matcher(msg).find() ? 1 : 0;
    }

    /** "can you hold this", "take these for me" */
    private static final Pattern TAKE = Pattern.compile(
            "\\b(hold|take|carry|keep)\\b[^.?!]{0,15}\\b(this|these)\\b");

    /**
     * "hold it", "take them": only a request when it is plainly put to her ("can you hold it",
     * "take them for me"). On their own these are everyday talk: "I can't hold it", "hold it in",
     * "I can't take it any more", "keep it up".
     */
    private static final Pattern TAKE_VAGUE = Pattern.compile(
            "\\b(hold|take|carry|keep)\\b[^.?!]{0,15}\\b(it|them)\\b");

    private static final Pattern ASKING_HER = Pattern.compile(
            "\\b(can|could|will|would) (you|u)\\b|\\bfor me\\b");

    /** Holding it in is never about her bag. */
    private static final Pattern HOLD_IT_IN = Pattern.compile("\\bhold(ing)? (it|them) in\\b|\\bhold(ing)? in\\b");

    /**
     * Parses a chat message into a request, or null when it is not a request
     * about her bag (also for a null/blank message).
     */
    public static Request parse(String message, Collection<String> carried) {
        if (message == null || message.isBlank()) return null;
        String msg = message.toLowerCase(Locale.ROOT).replace('\u2019', '\'');

        if (LIST_CARRYING.matcher(msg).find() || LIST_BAG.matcher(msg).find()) {
            return new Request(Kind.LIST, null);
        }
        if (GIVE_ALL_THINGS.matcher(msg).find()
                || GIVE_ALL_EMPTY.matcher(msg).find()) {
            return new Request(Kind.GIVE_ALL, null);
        }
        if (GIVE_VERB.matcher(msg).find()) {
            String item = findCarried(msg, carried);
            if (item != null) return new Request(Kind.GIVE, item, amount(msg));
            return null;
        }
        if (HOLD_IT_IN.matcher(msg).find()) return null;
        if (TAKE.matcher(msg).find()) return new Request(Kind.TAKE, null);
        if (TAKE_VAGUE.matcher(msg).find() && ASKING_HER.matcher(msg).find()) {
            return new Request(Kind.TAKE, null);
        }
        return null;
    }

    /**
     * The carried name with the longest matching phrase, ties going to the
     * first in iteration order; null when she carries nothing that is named.
     */
    private static String findCarried(String msg, Collection<String> carried) {
        if (carried == null) return null;
        String best = null;
        int bestLen = -1;
        for (String name : carried) {
            if (name == null) continue;
            int len = longestPhrase(name, msg);
            if (len > bestLen) {
                best = name;
                bestLen = len;
            }
        }
        return best;
    }

    /**
     * The length of the longest phrase for {@code name} that the message
     * contains as whole words (optionally plural with s/es), or -1 when none
     * of them is mentioned.
     */
    private static int longestPhrase(String name, String msg) {
        String upper = name.toUpperCase(Locale.ROOT);
        int best = -1;
        for (String phrase : phrases(upper)) {
            String words = phrase.toLowerCase(Locale.ROOT).replace('_', ' ');
            Pattern p = Pattern.compile("\\b" + Pattern.quote(words) + "(s|es)?\\b");
            if (p.matcher(msg).find() && words.length() > best) best = words.length();
        }
        return best;
    }

    /**
     * The phrases a carried name may be called by: the name itself, plus the
     * same with a leading {@code raw } or a trailing {@code ore}/{@code ingot}
     * removed, so "the iron" matches RAW_IRON, IRON_ORE or IRON_INGOT.
     */
    private static java.util.List<String> phrases(String upper) {
        java.util.List<String> out = new java.util.ArrayList<>();
        out.add(upper);
        String bare = upper;
        if (bare.startsWith("RAW_")) bare = bare.substring("RAW_".length());
        for (String suffix : new String[] {"_ORE", "_INGOT"}) {
            if (bare.endsWith(suffix)) {
                bare = bare.substring(0, bare.length() - suffix.length());
                break;
            }
        }
        if (!bare.isEmpty() && !out.contains(bare)) out.add(bare);
        return out;
    }
}
