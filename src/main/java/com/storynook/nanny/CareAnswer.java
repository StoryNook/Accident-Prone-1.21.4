package com.storynook.nanny;

import java.util.Locale;

import com.storynook.nanny.CareRequest.Kind;

/**
 * Her answer when a little asks for a drink or for food, decided in code (pure, no Bukkit, unit tested), the
 * way {@link PottyAnswer} decides the potty. The model only says the decision; the task is started by code,
 * a {@code <CARE:..>} tag that agrees is harmless and one that contradicts the decision is ignored.
 * A change is NOT decided here (it has its own rules, e.g. {@link ChangeDelay}).
 *
 * <ul>
 *   <li>She has none to give: REFUSE (OUT_OF_SUPPLIES), said honestly.</li>
 *   <li>An openly rude request: Strict and Warden REFUSE (ASK_PROPERLY); Sweet and Caring GIVE with a gentle reminder.</li>
 *   <li>Otherwise the written tiers' rule ({@link CareRequest#grantsWithoutAi}): Strict refuses below -10, Warden below 0
 *       (REFUSE, RECORD) unless the little really needs it (thirsty or hungry), which is always given.</li>
 *   <li>Everything else GIVE; GIVE_LATER when she is busy with something urgent (the task still starts and runs when she is free).</li>
 * </ul>
 */
public final class CareAnswer {
    private CareAnswer() {}

    public enum Decision { GIVE, GIVE_LATER, REFUSE }

    public enum Reason { OK, ASK_PROPERLY, RECORD, BUSY, OUT_OF_SUPPLIES }

    public record Answer(Decision decision, Reason reason, boolean reminder) {
        /** The task is started by code (now or when she is free). */
        public boolean startsTask() { return decision != Decision.REFUSE; }
    }

    /**
     * @param kind      DRINK or FOOD (a CHANGE gets no answer here)
     * @param tier      her mood (null and CUSTOM count as CARING)
     * @param score     the little's behaviour score
     * @param rude      the request was openly rude by the code-side check
     * @param canGive   she has it or can make it
     * @param busy      she is busy with something more urgent right now
     * @param needy     the little really is thirsty (drink) or hungry (food)
     */
    public record Inputs(Kind kind, NannyData.MoodTier tier, int score, boolean rude,
                         boolean canGive, boolean busy, boolean needy) {}

    /** The decision; null for anything but a drink or food. */
    public static Answer decide(Inputs in) {
        if (in == null || (in.kind() != Kind.DRINK && in.kind() != Kind.FOOD)) return null;
        NannyData.MoodTier tier = in.tier() == null || in.tier() == NannyData.MoodTier.CUSTOM
                ? NannyData.MoodTier.CARING : in.tier();
        if (!in.canGive()) return new Answer(Decision.REFUSE, Reason.OUT_OF_SUPPLIES, false);
        boolean strict = tier == NannyData.MoodTier.STRICT || tier == NannyData.MoodTier.WARDEN;
        boolean reminder = false;
        if (in.rude()) {
            if (strict) return new Answer(Decision.REFUSE, Reason.ASK_PROPERLY, false);
            reminder = true;
        } else if (!in.needy() && !CareRequest.grantsWithoutAi(tier.name(), in.score())) {
            return new Answer(Decision.REFUSE, Reason.RECORD, false);
        }
        if (in.busy()) return new Answer(Decision.GIVE_LATER, Reason.BUSY, reminder);
        return new Answer(Decision.GIVE, Reason.OK, reminder);
    }

    /** The sentence given to the model for this turn: it only says the decision in its own words. */
    public static String promptLine(Kind kind, Answer a) {
        if (a == null || kind == null) return "";
        String what = kind == Kind.DRINK ? "a drink" : "something to eat";
        String say = " Say so in your own words.";
        switch (a.decision()) {
            case GIVE:
                return a.reminder()
                        ? "You have decided: yes, you are giving them " + what + " now, with a gentle reminder to ask nicely next time." + say
                        : "You have decided: yes, you are giving them " + what + " now." + say;
            case GIVE_LATER:
                return "You have decided: yes, they get " + what + " in a moment, you are busy for a second"
                        + (a.reminder() ? ", with a gentle reminder to ask nicely next time." : ".") + say;
            case REFUSE:
                if (a.reason() == Reason.OUT_OF_SUPPLIES) {
                    return "You have decided: you have nothing to give them right now. Say so honestly; do not promise it.";
                }
                if (a.reason() == Reason.ASK_PROPERLY) {
                    return "You have decided: no, not until they ask properly and politely." + say;
                }
                return "You have decided: no, not right now; they must behave better first." + say;
            default:
                return "";
        }
    }

    /** The log word for a decision, e.g. "GIVE" or "REFUSE(ASK_PROPERLY)". */
    public static String label(Answer a) {
        return a == null ? "none" : a.decision().name() + (a.decision() == Decision.GIVE && a.reason() == Reason.OK ? "" : "(" + a.reason().name().toLowerCase(Locale.ROOT) + ")");
    }
}
