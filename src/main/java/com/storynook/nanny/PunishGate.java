package com.storynook.nanny;

import java.util.List;

/**
 * Whether a {@code <PUNISH:x>} tag from the model is carried out (pure Java, no Bukkit, unit tested).
 * A model sometimes ordered a punishment on a harmless line ("did you give me a laxative?"). The rule:
 * on a reply to a player's chat line the tag counts only when code itself found the line to be
 * misbehaviour: the rude/naughty phrase check flagged it, or the model's own score for the same reply
 * is -2 or lower AFTER {@link AiScoreJudge} had its say (a plea or a question is judged to 0, so it can
 * never carry a punishment). On an event reaction (no player line) the tag never counts: events are
 * decided by code already. The reply text is spoken either way; REWARD tags are not touched.
 */
public final class PunishGate {
    private PunishGate() {}

    /** The judged score at or below which a model's punishment tag is believed. */
    public static final int MIN_SCORE = -2;

    /** The verdict and a short reason for the log. */
    public record Verdict(boolean allowed, String why) {}

    /**
     * @param playerLine   the reply answers a player's chat line (false for her own event prompts)
     * @param rude         the code-side rude/naughty phrase check flagged that line
     * @param judgedScore  the model's score for this reply after the AiScoreJudge limits; null when it gave none
     */
    public static Verdict decide(boolean playerLine, boolean rude, Integer judgedScore) {
        if (!playerLine) return new Verdict(false, "event reaction, decided by code");
        if (rude) return new Verdict(true, "line flagged rude by code");
        if (judgedScore != null && judgedScore <= MIN_SCORE) return new Verdict(true, "judged score " + judgedScore);
        return new Verdict(false, "harmless line (judged score " + (judgedScore == null ? "none" : judgedScore) + ")");
    }

    /** The lowest of the judged scores of one reply; null when there are none. */
    public static Integer lowest(List<Integer> judged) {
        Integer low = null;
        if (judged != null) for (Integer j : judged) if (j != null && (low == null || j < low)) low = j;
        return low;
    }
}
