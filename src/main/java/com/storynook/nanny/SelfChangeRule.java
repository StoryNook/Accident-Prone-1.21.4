package com.storynook.nanny;

import com.storynook.nanny.NannyData.MoodTier;

/**
 * The rule "only Nanny decides what you wear": a little who swaps the protection she chose for
 * something LESS protective (or takes it off) has broken it. Pure decisions, no Bukkit, unit tested.
 *
 * <p>Types are the plugin's own numbers: 0 underwear, 1 pull-up, 2 diaper, 3 thick diaper. A higher
 * number protects more. {@link #NONE} means no Nanny has put the little in anything yet, and
 * {@link #REMOVED} is what a take-off reports as the new type.
 */
public final class SelfChangeRule {

    private SelfChangeRule() {}

    /** Id of the rule in nanny_rules.yml (score and wording come from there). */
    public static final String RULE_ID = "nanny_changes";
    /** Signal name written to the behaviour scoreboard. */
    public static final String SIGNAL = "changed_self_to_less";
    public static final int NONE = -1;
    public static final int REMOVED = -1;
    /** She wants the little put back for this long after a violation (milliseconds). */
    public static final long RESTORE_WINDOW_MS = 10L * 60_000L;

    /** Put-back priority: above equip (65), below every real need; Strict and Warden insist (above requested care, 95). */
    public static final int PUT_BACK_PRIORITY = 72;
    public static final int PUT_BACK_PRIORITY_STRICT = 96;

    public static int putBackPriority(MoodTier tier) {
        return tier == MoodTier.STRICT || tier == MoodTier.WARDEN ? PUT_BACK_PRIORITY_STRICT : PUT_BACK_PRIORITY;
    }

    /** True while {@code last} (a time of an earlier event, null if none) is within {@code windowMs} of {@code now}. */
    public static boolean within(Long last, long now, long windowMs) {
        return last != null && now - last < windowMs;
    }

    /**
     * Repeated defiance: a violation that comes within the escalation window of the previous one
     * (any violation, however soon) makes Strict and Warden lock the protection she puts on.
     */
    public static boolean escalates(Long lastViolation, long now, long windowMs, MoodTier tier) {
        return (tier == MoodTier.STRICT || tier == MoodTier.WARDEN) && within(lastViolation, now, windowMs);
    }

    /** The type she conjures from her provided supplies when putting back: what she chose, else a plain diaper (2). */
    public static int providedType(int wanted) {
        return wanted >= 1 && wanted <= 3 ? wanted : 2;
    }

    /** A self change is refused while the protection is locked (by her lock or the escalation) and no yes is on the ledger. */
    public static boolean lockBlocksSelfChange(boolean locked, boolean permitted) {
        return locked && !permitted;
    }

    /** Why she cannot put the little back right now, or null when she can. Stable text (logged once per change). */
    public static String putBackBlocker(boolean waitingOnHyperMess, boolean outOfDiapers, boolean canProvide) {
        if (waitingOnHyperMess) return "she is waiting on a hyper mess first";
        if (outOfDiapers && !canProvide) return "she is out of clean diapers and has no provided supplies";
        return null;
    }

    /** True when the new type protects less than what she put the little in. */
    public static boolean lessProtective(int putIn, int newType) {
        return putIn > NONE && newType < putIn;
    }

    /**
     * Does this rule matter to a Nanny of this mood right now? Strict and Warden always; Caring
     * (and Custom, which follows Caring) only while the little is in trouble; Sweet never.
     */
    public static boolean mattersFor(MoodTier tier, boolean inTrouble) {
        if (tier == null) return inTrouble;
        switch (tier) {
            case STRICT:
            case WARDEN:
                return true;
            case SWEET:
                return false;
            default:
                return inTrouble;
        }
    }

    /** In trouble: a diaper punishment is active, or the score is at or below the discipline "warn" threshold. */
    public static boolean inTrouble(boolean diaperPunishmentActive, int behaviourScore, int warnThreshold) {
        return diaperPunishmentActive || behaviourScore <= warnThreshold;
    }

    /**
     * The whole decision.
     *
     * @param putIn           what she last put the little in ({@link #NONE} if never)
     * @param newType         what the little changed to ({@link #REMOVED} for a take-off)
     * @param permitted       a CHANGE_SELF yes is on the ledger
     * @param underwearEarned the little has earned plain underwear (UnderwearPolicy), so underwear is fine
     */
    public static boolean isViolation(int putIn, int newType, MoodTier tier, boolean inTrouble,
                                      boolean permitted, boolean underwearEarned) {
        if (!lessProtective(putIn, newType)) return false;
        if (permitted) return false;
        if (underwearEarned && newType == 0) return false;
        return mattersFor(tier, inTrouble);
    }
}
