package com.storynook.nanny;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure knowledge: recognises a chat message that asks the Nanny to make a
 * number of diapers ("Nana, make 10 diapers", "can you craft me a few
 * diapers", "stop making diapers", "how many diapers are left to make?").
 * No Bukkit imports so it is unit-testable directly.
 */
public final class DiaperOrderParser {

    private DiaperOrderParser() {}

    /** What the message is asking for. */
    public enum Kind { MAKE, STOP, STATUS }

    /**
     * A parsed request. {@code count} is the number of diapers she should make
     * (already clamped to 1..{@value #MAX_ORDER}); it is meaningless for
     * {@link Kind#STOP} and {@link Kind#STATUS}.
     */
    public record Request(Kind kind, int count, boolean thick) {
        public Request(Kind kind, int count) { this(kind, count, false); }
    }

    /** "a thick diaper", "3 thicker diapers", "extra thick nappies". */
    private static final Pattern THICK = Pattern.compile("\\bthick(er)?\\b");

    /** The most diapers she will take on in one order. */
    public static final int MAX_ORDER = 64;

    /** What she calls the thing she makes. */
    private static final Pattern DIAPER_WORD = Pattern.compile(
            "\\b(diapers?|napp(y|ies))\\b");

    /** "stop making diapers", "cancel the diapers", "no more diapers thanks". */
    private static final Pattern STOP = Pattern.compile(
            "\\b(stop|cancel|no more)\\b[^.?!]{0,25}\\b(making|crafting)?\\s*"
            + "\\b(diapers?|napp(y|ies))\\b");

    /** One of the words that alone says she should stop. */
    private static final Pattern STOP_WORD = Pattern.compile(
            "\\b(stop|cancel|no more)\\b");

    /** "how many diapers are left to make?". */
    private static final Pattern STATUS = Pattern.compile(
            "\\bhow many\\b[^.?!]{0,30}\\b(diapers?|napp(y|ies))\\b"
            + "[^.?!]{0,30}\\b(left to make|to make|still making|making)\\b");

    /** The verb that says she should make them. */
    private static final Pattern MAKE_VERB = Pattern.compile(
            "\\b(make|craft|sew|put together)\\b");

    /** The first number in the message, at most three digits. */
    private static final Pattern NUMBER = Pattern.compile("(\\d{1,3})");

    /** "a dozen". */
    private static final Pattern DOZEN = Pattern.compile("\\ba dozen\\b");

    /** "a few". */
    private static final Pattern FEW = Pattern.compile("\\ba few\\b");

    /** "some" / "more" with no number at all. */
    private static final Pattern SOME = Pattern.compile("\\b(some|more)\\b");

    /** "a diaper" / "one diaper": exactly one. */
    private static final Pattern ONE = Pattern.compile(
            "\\b(a|one) (thick(er)? )?(diaper|nappy)\\b");

    /** How many she makes when the message names no amount. */
    private static final int DEFAULT_COUNT = 4;

    /**
     * Parses a chat message into a request, or null when it is not a request
     * about diapers (also for a null/blank message).
     */
    public static Request parse(String message) {
        if (message == null || message.isBlank()) return null;
        String msg = message.toLowerCase(Locale.ROOT).replace('\u2019', '\'');
        if (!DIAPER_WORD.matcher(msg).find()) return null;

        if (STOP.matcher(msg).find() && STOP_WORD.matcher(msg).find()) {
            return new Request(Kind.STOP, 0);
        }
        if (STATUS.matcher(msg).find()) {
            return new Request(Kind.STATUS, 0);
        }
        if (MAKE_VERB.matcher(msg).find()) {
            return new Request(Kind.MAKE, amount(msg), THICK.matcher(msg).find());
        }
        return null;
    }

    /**
     * How many diapers the message asks for: the first number it contains, or
     * "a dozen" (12), "a few" (3), "some"/"more" (4), a bare "a diaper" or
     * "one diaper" (1), or the default when no amount is named at all.
     */
    private static int amount(String msg) {
        Matcher number = NUMBER.matcher(msg);
        if (number.find()) {
            return clamp(Integer.parseInt(number.group(1)));
        }
        if (DOZEN.matcher(msg).find()) return clamp(12);
        if (FEW.matcher(msg).find()) return clamp(3);
        if (SOME.matcher(msg).find()) return clamp(DEFAULT_COUNT);
        if (ONE.matcher(msg).find()) return 1;
        return clamp(DEFAULT_COUNT);
    }

    /** The count she can act on: at least 1, at most {@value #MAX_ORDER}. */
    private static int clamp(int count) {
        return Math.max(1, Math.min(MAX_ORDER, count));
    }
}