package com.storynook.nanny;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a chat line as an order about the trap: "put Alex in the trap" or
 * "let Alex out". Pure text work with no server calls, so it can be tested
 * on its own.
 */
public final class TrapRequestParser {

    private TrapRequestParser() {}

    public enum Kind { HOLD, RELEASE }

    /** What was asked. {@code name} is lower-case, "me" for the speaker, null when none was said. */
    public record Request(Kind kind, String name) {}

    private static final Pattern RELEASE_OUT = Pattern.compile(
            "\\b(let|release|free)\\b[^.?!]{0,30}\\b(out|go|free)\\b");
    private static final Pattern RELEASE_OPEN = Pattern.compile(
            "\\b(open|release)\\b[^.?!]{0,20}\\btrap\\b");
    private static final Pattern RELEASE_NAME = Pattern.compile(
            "\\b(let|release)\\s+(\\w+)\\s+out\\b");
    /** A little shut in who asks for help: "i'm stuck", "help i am stuck". */
    private static final Pattern STUCK = Pattern.compile("\\b(i'?m|i am)\\s+stuck\\b");
    private static final Pattern TRAP_WORD = Pattern.compile("\\btrap\\b");

    private static final Pattern HOLD_IN = Pattern.compile(
            "\\b(put|lock|stick|throw|shut|trap)\\b[^.?!]{0,40}\\b(in|into)\\s+(the\\s+)?(trap|time ?out)\\b");
    private static final Pattern HOLD_TIMEOUT = Pattern.compile("\\btime ?out\\s+for\\s+(\\w+)\\b");
    private static final Pattern HOLD_NAME = Pattern.compile(
            "\\b(put|lock|stick|throw|shut)\\s+(\\w+)\\s+(in|into)\\b");

    /** The request in the message, or null when it is not about the trap. */
    public static Request parse(String message) {
        if (message == null) return null;
        String m = message.toLowerCase(Locale.ROOT).replace('’', '\'');

        Matcher rn = RELEASE_NAME.matcher(m);
        boolean release = (RELEASE_OUT.matcher(m).find() && TRAP_WORD.matcher(m).find())
                || RELEASE_OPEN.matcher(m).find()
                || rn.find();
        if (release) {
            String name = null;
            rn.reset();
            if (rn.find()) name = cleanName(rn.group(2));
            return new Request(Kind.RELEASE, name);
        }
        if (STUCK.matcher(m).find()) return new Request(Kind.RELEASE, "me");

        Matcher to = HOLD_TIMEOUT.matcher(m);
        boolean hold = HOLD_IN.matcher(m).find();
        boolean timeOutFor = to.find();
        if (hold || timeOutFor) {
            String name = null;
            Matcher hn = HOLD_NAME.matcher(m);
            if (hold && hn.find()) name = cleanName(hn.group(2));
            if (name == null && timeOutFor) name = cleanName(to.group(1));
            return new Request(Kind.HOLD, name);
        }
        return null;
    }

    /** Null for pronouns that name nobody; "myself" becomes "me". */
    private static String cleanName(String word) {
        if (word == null) return null;
        switch (word) {
            case "them": case "him": case "her": case "it": case "the":
                return null;
            case "myself":
                return "me";
            default:
                return word;
        }
    }
}
