package com.storynook.nanny;

/**
 * AI tier: a due hypnosis trigger word must not depend on the model's obedience (pure Java, unit tested).
 * When a word was asked for and the reply does not hold it, an EVENT reaction (a category with written
 * lines) may be swapped for a written line of that category and mood that already holds the word
 * (the caller picks it with the same rules as the written tiers, {@link WeaveLines}). A reply to a
 * player's chat line is never swapped (a canned line would not answer what they said);
 * {@link #rewriteWanted} and {@link TriggerRewrite} cover that case and the events without a written line. Nothing is swapped when the reply carried a state-changing tag that code accepted, for a
 * category on the deny list ({@link WeaveLines#eligible}), or when another guard already replaced it.
 * A reply that holds the word (once or more) is left alone and counts once.
 */
public final class TriggerSwap {
    private TriggerSwap() {}

    public enum Decision { SWAP, KEEP_NO_WORD, KEEP_EMPTY, KEEP_HAS_WORD, KEEP_CHAT, KEEP_TAG, KEEP_GUARD, KEEP_DENIED }

    /**
     * @param dueWord           the word she was asked to use in this reply (null: none was due)
     * @param reply             the reply as it would be said now (tags already removed; may be null or {@code <SKIP>})
     * @param eventCategory     the written-line category of an event reaction; null for a reply to a player's line
     * @param stateTagAccepted  the reply carried a punishment, reward, care or permission tag that code carried out
     * @param replacedByGuard   another guard already swapped the reply for its own line
     */
    public static Decision decide(String dueWord, String reply, String eventCategory,
                                  boolean stateTagAccepted, boolean replacedByGuard) {
        if (dueWord == null || dueWord.isBlank()) return Decision.KEEP_NO_WORD;
        String r = reply == null ? "" : reply.trim();
        if (r.isEmpty() || r.equalsIgnoreCase("<SKIP>")) return Decision.KEEP_EMPTY;
        if (TriggerWeave.said(r, dueWord)) return Decision.KEEP_HAS_WORD;
        if (eventCategory == null) return Decision.KEEP_CHAT;
        if (stateTagAccepted) return Decision.KEEP_TAG;
        if (replacedByGuard) return Decision.KEEP_GUARD;
        if (!WeaveLines.eligible(eventCategory)) return Decision.KEEP_DENIED;
        return Decision.SWAP;
    }

    /**
     * Second chance when no written line could be swapped in (see {@link TriggerRewrite}): true when the reply
     * is going to be spoken as it is, lacks the due word, and nothing forbids editing it. Chat replies qualify
     * (the edit keeps what she answered); a reply another guard replaced, an empty or {@code <SKIP>} reply, a
     * category on the deny list ({@link WeaveLines#eligible}) and the answer to a drink or food request never do.
     *
     * @param eventCategory the written-line category of an event reaction; null for a reply to a player's line
     * @param careAnswer    the reply answers a drink or food request (code decided it)
     */
    public static boolean rewriteWanted(String dueWord, String reply, String eventCategory,
                                        boolean replacedByGuard, boolean careAnswer) {
        if (dueWord == null || dueWord.isBlank()) return false;
        String r = reply == null ? "" : reply.trim();
        if (r.isEmpty() || r.equalsIgnoreCase("<SKIP>")) return false;
        if (TriggerWeave.said(r, dueWord)) return false;
        if (replacedByGuard || careAnswer) return false;
        return eventCategory == null || WeaveLines.eligible(eventCategory);
    }
}
