package com.storynook.nanny.house;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure knowledge: recognises a chat message that asks the Nanny for furnace
 * work ("I need 1,000 smooth stone", "stop the smelting", "how is the
 * smelting going?"). No Bukkit imports so it is unit-testable directly.
 */
public final class HouseRequestParser {

    private HouseRequestParser() {}

    /** What the message is asking for. */
    public enum Kind { MAKE, CANCEL, STATUS }

    /**
     * A parsed request. For {@link Kind#MAKE}, {@code count} of 0 means "no
     * amount was said".
     */
    public record Request(Kind kind, String output, int count) {}

    /** "stop the smelting", "cancel the cooking job", "never mind the furnace". */
    private static final Pattern CANCEL = Pattern.compile(
            "\\b(stop|cancel|forget|never mind|nevermind)\\b[^.?!]{0,40}"
            + "\\b(smelting|cooking|furnace|furnaces|job|order)\\b");

    /** "how is the smelting going?", "done yet with the furnace?" */
    private static final Pattern STATUS = Pattern.compile(
            "\\b(how|status|progress|done yet|finished)\\b[^.?!]{0,40}"
            + "\\b(smelting|cooking|furnace|furnaces|job|order)\\b");

    /** The asking phrase that marks a MAKE request. */
    private static final Pattern ASKING = Pattern.compile(
            "\\b(i need|we need|i want|we want|i'd like|make|smelt|cook|bake"
            + "|get me|can you|could you|please)\\b");

    /** The verb that says furnace work is wanted. */
    private static final Pattern FURNACE_VERB = Pattern.compile("\\b(smelt|cook|bake)\\b");

    /** A plain number, with optional comma thousands separators. */
    private static final Pattern NUMBER = Pattern.compile("(\\d{1,3}(?:,\\d{3})+|\\d+)");

    /** An amount may be followed by k or stack(s), with optional spaces. */
    private static final Pattern AMOUNT_SUFFIX = Pattern.compile("\\s*(k|stacks?|K|STACKS?)?");

    /** Never ask for more than this at once. */
    private static final int MAX_COUNT = 10000;

    /**
     * Parses a chat message into a request, or null when it is not a request
     * for furnace work (also for a null/blank message or null book).
     */
    public static Request parse(String message, SmeltBook book) {
        if (message == null || message.isBlank() || book == null) return null;
        String msg = message.toLowerCase(Locale.ROOT).replace('\u2019', '\'');

        if (CANCEL.matcher(msg).find()) return new Request(Kind.CANCEL, null, 0);
        if (STATUS.matcher(msg).find()) return new Request(Kind.STATUS, null, 0);

        if (!ASKING.matcher(msg).find()) return null;

        String item = findItem(msg, book);
        if (item == null) return null;

        int count = findCount(msg);
        boolean verb = FURNACE_VERB.matcher(msg).find();
        if (count == 0 && !verb) return null;

        String output;
        if (verb && book.isInput(item)) {
            output = book.outputOf(item);
        } else if (book.isOutput(item)) {
            output = item;
        } else {
            output = book.outputOf(item);
        }
        if (output == null) return null;
        return new Request(Kind.MAKE, output, count);
    }

    /**
     * The longest item phrase the message contains as whole words (optionally
     * plural with s/es), upper-cased; null when no known item is mentioned.
     */
    private static String findItem(String msg, SmeltBook book) {
        String best = null;
        int bestLen = -1;
        for (String name : book.outputs()) {
            if (matches(name, msg) && name.length() > bestLen) {
                best = name;
                bestLen = name.length();
            }
        }
        for (String name : book.inputs()) {
            if (matches(name, msg) && name.length() > bestLen) {
                best = name;
                bestLen = name.length();
            }
        }
        return best;
    }

    /** True when the message contains {@code name} as whole words, optionally plural. */
    private static boolean matches(String name, String msg) {
        String phrase = name.toLowerCase(Locale.ROOT).replace('_', ' ');
        Pattern p = Pattern.compile("\\b" + Pattern.quote(phrase) + "(s|es)?\\b");
        return p.matcher(msg).find();
    }

    /**
     * The amount the message asks for, capped at 10000; 0 when no amount was
     * said. Understands "half a stack" (32), "a stack"/"one stack" (64), and
     * numbers with optional comma separators, optionally followed by k (x1000)
     * or stack(s) (x64).
     */
    private static int findCount(String msg) {
        Matcher half = Pattern.compile("\\bhalf a stack\\b").matcher(msg);
        if (half.find()) return 32;
        Matcher one = Pattern.compile("\\b(a|one) stack\\b").matcher(msg);
        if (one.find()) return 64;
        Matcher num = NUMBER.matcher(msg);
        while (num.find()) {
            long value = Long.parseLong(num.group(1).replace(",", ""));
            Matcher suffix = AMOUNT_SUFFIX.matcher(msg);
            suffix.region(num.end(), msg.length());
            if (suffix.lookingAt()) {
                String s = suffix.group(1);
                if (s == null) s = "";
                s = s.toLowerCase(Locale.ROOT);
                if (s.equals("k")) value *= 1000;
                else if (s.startsWith("stack")) value *= 64;
            }
            if (value > MAX_COUNT) return MAX_COUNT;
            return (int) value;
        }
        return 0;
    }
}
