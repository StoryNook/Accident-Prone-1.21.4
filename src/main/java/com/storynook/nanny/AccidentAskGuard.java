package com.storynook.nanny;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Keeps the Nanny from telling a little to "tell me before you have an accident" (pure, no Bukkit,
 * unit tested). The ask-first rule is about choosing to use the toilet; an accident, and above all
 * wetting in sleep, is involuntary, so such a demand makes no sense. When a reply to an accident
 * (an accident event, or a message about one) contains that idea, it is swapped for a written line,
 * the same way {@link TaskPromiseGuard} swaps empty promises.
 */
public final class AccidentAskGuard {
    private AccidentAskGuard() {}

    /** "tell/ask/warn/let me know ... before/first ... accident/wetting/it happens". */
    private static final Pattern TELL_BEFORE = Pattern.compile(
            "\\b(tell|ask|warn|inform|notify|alert|say|speak|let|call|signal)\\b[^.?!]{0,30}"
            + "\\b(before|beforehand|in advance|ahead of time|first)\\b[^.?!]{0,40}"
            + "\\b(accident|accidents|wet|wets|wetting|wetted|mess|messing|soak|soaking|leak|leaking|happen|happens|happening)\\b");

    /** "before an accident ... tell me", "you should have told me before". */
    private static final Pattern BEFORE_ACCIDENT_TELL = Pattern.compile(
            "\\bbefore\\b[^.?!]{0,25}\\b(accident|accidents|wet yourself|wetting yourself|wetting the bed|wet the bed|it happens)\\b"
            + "[^.?!]{0,30}\\b(tell|ask|warn|inform|let)\\b");

    private static final Pattern SHOULD_HAVE_TOLD = Pattern.compile(
            "\\b(should have|ought to have|must have|could have|should've|shoulda)\\b[^.?!]{0,10}"
            + "\\b(told|asked|warned|said|called|let)\\b[^.?!]{0,20}\\b(me|nanny|nana)\\b");

    /** The little's message is about an accident (they had one, or could not help it). */
    private static final Pattern ACCIDENT_TALK = Pattern.compile(
            "\\b(accident|accidents|wet myself|wet the bed|wet my|peed myself|peed my|pooped myself|messed myself|messed my"
            + "|couldn'?t (control|help|hold|stop)|could not (control|help|hold|stop)|didn'?t mean to|did not mean to"
            + "|i was asleep|was sleeping|in my sleep|bedwetting|leaked|leaking|soaked)\\b");

    private static final Pattern ASLEEP_TALK = Pattern.compile(
            "\\b(asleep|sleeping|in my sleep|bedwetting|wet the bed|wet my bed|woke up wet|nap)\\b");

    private static String norm(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replace('’', '\'');
    }

    /** True when the reply asks the little to tell/ask her BEFORE an accident (or blames them for not doing so). */
    public static boolean demandsTellingBeforeAccident(String reply) {
        String r = norm(reply);
        if (r.isBlank()) return false;
        return TELL_BEFORE.matcher(r).find() || BEFORE_ACCIDENT_TELL.matcher(r).find();
    }

    /** True when the little's message is about an accident or about not being able to help it. */
    public static boolean isAccidentTalk(String message) {
        return ACCIDENT_TALK.matcher(norm(message)).find();
    }

    /** True when the little's message says it happened in their sleep. */
    public static boolean isAsleepTalk(String message) {
        return ASLEEP_TALK.matcher(norm(message)).find();
    }

    /**
     * True when this reply must be replaced: the context is an accident (the plugin's accident or
     * bedwetting event, or a message about an accident) and the reply demands being told first.
     *
     * @param eventCategory the event name for the plugin's own prompts, else null
     * @param message       what the little said (null or the event prompt for automatic reactions)
     */
    public static boolean shouldReplace(String eventCategory, String message, String reply) {
        boolean context = AiScoreJudge.isAccidentCategory(eventCategory)
                || (eventCategory == null && isAccidentTalk(message));
        if (!context) return false;
        if (demandsTellingBeforeAccident(reply)) return true;
        // Blaming them for not telling her: only when they plainly could not help it (asleep / involuntary).
        return (AiScoreJudge.isBedwettingCategory(eventCategory) || isAccidentTalk(message))
                && SHOULD_HAVE_TOLD.matcher(norm(reply)).find();
    }

    /**
     * The message category holding the replacement lines: for a bedwetting or an accident, and
     * for the server's pro-diaper stance (the "_encouraging" lines when it is on).
     */
    public static String lineCategory(boolean accidentEncouragement) {
        return accidentEncouragement ? "accident_no_blame_encouraging" : "accident_no_blame";
    }
}
