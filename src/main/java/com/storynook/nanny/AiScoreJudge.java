package com.storynook.nanny;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Decides in code how much of a model's SCORE tag really counts (pure, no Bukkit, unit tested).
 * The model is not trusted to be fair: one chat judgment is limited to a small step, and some
 * messages can never cost points at all (a need or a question, an answer to her own question,
 * her remark on her own action, an accident that nobody could help).
 * A little who keeps being rude can still lose points without limit, one capped step per message.
 */
public final class AiScoreJudge {
    private AiScoreJudge() {}

    /** The default size of one judgment: -2 to +2. */
    public static final int DEFAULT_MAX_STEP = 2;

    private static final Pattern EVENT_PROMPT = Pattern.compile("^\\s*\\*\\s*event:\\s*([a-z0-9_]+)");

    /** The event name inside one of the plugin's own "*event: name ..." prompts, or null for ordinary chat. */
    public static String eventCategory(String userMessage) {
        if (userMessage == null) return null;
        Matcher m = EVENT_PROMPT.matcher(userMessage.toLowerCase(Locale.ROOT));
        return m.find() ? m.group(1) : null;
    }

    /** accident_reaction, bedwetting_reaction and their _encouraging variants. */
    public static boolean isAccidentCategory(String category) {
        return category != null
                && (category.startsWith("accident_reaction") || category.startsWith("bedwetting_reaction"));
    }

    /** bedwetting_reaction and its _encouraging variant (the little was asleep). */
    public static boolean isBedwettingCategory(String category) {
        return category != null && category.startsWith("bedwetting_reaction");
    }

    /** Limits a judgment to -maxStep..+maxStep (a step below 1 counts as 1). */
    public static int clampStep(int delta, int maxStep) {
        int step = Math.max(1, maxStep);
        return Math.max(-step, Math.min(step, delta));
    }

    /**
     * True when the little's own message is openly rude: swearing, insults, name-calling,
     * "shut up", "I hate you". The list lives in nanny_behavior_words.yml (naughty_phrases and
     * rude_phrases); this only recognises the little's words and never makes her say any.
     */
    public static boolean isRude(String message, java.util.List<String> rudePhrases) {
        return BehaviorSignals.containsAnyPhrase(message, rudePhrases);
    }

    /**
     * The score change that is really applied.
     * Positive steps are capped at {@code maxStep}. A negative step is capped at {@code maxStep}
     * (protests, whining, mild sass) unless the code itself found the message rude, then at
     * {@code maxRudeStep}. The model's own number only decides within that cap.
     *
     * @param eventCategory   the event name when the prompt was the plugin's own, else null
     * @param punished        the little is serving a diaper punishment
     * @param statedNeed      the little's message asks for / states a need (PermissionLedger.askedAbout)
     * @param answerToHerAsk  the little's message answers a question she just asked
     * @param rude            the little's message is openly rude ({@link #isRude})
     */
    public static int judge(int rawDelta, int maxStep, int maxRudeStep, String eventCategory,
                            boolean punished, boolean statedNeed, boolean answerToHerAsk, boolean rude) {
        return judge(rawDelta, maxStep, maxRudeStep, eventCategory, punished, statedNeed, answerToHerAsk, rude, false);
    }

    private static final Pattern PLEA = Pattern.compile(
            "\\b(please|pretty please|i would rather|i'd rather|i am trying|i'm trying|i am really trying|i'm really trying|"
          + "can i|may i|could i|can we|may we|i wish|i do not understand|i don't understand)\\b");

    /**
     * True when the message is plainly a question or a plea: it ends in a question mark, or asks, begs,
     * states a preference or says they are trying. A model's negative tag on such a message is vetoed
     * (unless the message is also rude, see {@link #judge}).
     */
    public static boolean isPlea(String message) {
        if (message == null) return false;
        String m = message.trim().toLowerCase(Locale.ROOT);
        if (m.isEmpty()) return false;
        return m.endsWith("?") || PLEA.matcher(m).find();
    }

    /** As above, with {@code plea}: the message is a question or a plea ({@link #isPlea}); it never costs points unless it is also rude. */
    public static int judge(int rawDelta, int maxStep, int maxRudeStep, String eventCategory,
                            boolean punished, boolean statedNeed, boolean answerToHerAsk, boolean rude, boolean plea) {
        if (rawDelta >= 0) return Math.min(rawDelta, Math.max(1, maxStep));
        if (eventCategory != null) {
            // Her own reactions are a remark on what she does, never on what the little did.
            // Accidents are involuntary; wetting in sleep is nobody's fault at all.
            if (isBedwettingCategory(eventCategory)) return 0;
            if (isAccidentCategory(eventCategory)) return punished ? 0 : clampStep(rawDelta, maxStep);
            return 0;
        }
        // A need, a potty request or an answer to her question never costs points, unless the
        // same message is also rude.
        if ((statedNeed || answerToHerAsk || plea) && !rude) return 0;
        int cap = rude ? Math.max(maxStep, maxRudeStep) : maxStep;
        return clampStep(rawDelta, cap);
    }
}
