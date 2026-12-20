package com.storynook.nanny;

import com.storynook.nanny.NannyData.MoodTier;

/**
 * Whether she gives a laxative when a little held it after she told them to use their diaper (pure
 * Java, no Bukkit, unit tested). It follows a scolding ({@link UseDiaperOrder.Outcome#SCOLD}); the
 * decision is made in code, the model only says the line.
 *
 * <p>Rule: a Warden doses at the first scolding, a Strict or Caring Nanny at the second (a Custom
 * one by her tone, the way {@code NannyData#getCustomTone} is used elsewhere), a Sweet one never.
 * Once the scolding number has been reached, a dose that could not be given then (the gap or the
 * cap) is tried again at the next scolding. Nothing here overrides the laxative rules: the caller
 * passes in why a dose is not possible right now (see {@link LaxWiring#nextDoseBlocker}).
 */
public final class DiaperOrderLaxative {

    private DiaperOrderLaxative() {}

    public enum Decision { DOSE, NO_DOSE }

    /** The decision and, in a few words, why (for the log). */
    public record Verdict(Decision decision, String why) {
        public boolean dose() { return decision == Decision.DOSE; }
    }

    /** The mood that sets her manner: a Custom Nanny by her tone. */
    public static MoodTier tone(MoodTier mood, MoodTier customTone) {
        if (mood == MoodTier.CUSTOM) return customTone == null || customTone == MoodTier.CUSTOM ? MoodTier.CARING : customTone;
        return mood == null ? MoodTier.CARING : mood;
    }

    /** The scolding at which this tone doses, or 0 for never. */
    public static int firstScold(MoodTier tone) {
        switch (tone == null ? MoodTier.CARING : tone) {
            case WARDEN: return 1;
            case STRICT:
            case CARING: return 2;
            default:     return 0;   // SWEET
        }
    }

    /**
     * @param tone          her tone (see {@link #tone})
     * @param scold         the scolding just reached (1, then 2)
     * @param switchOn      Nanny.Behavior.Diaper_Order_Laxative
     * @param capability    NannyPolicy allows FORCE_FEED_LAXATIVE for her
     * @param messingOn     the little has messing on (and the server): otherwise a dose does nothing
     * @param doseBlockedBy why a dose cannot be given right now (the gap since her last dose, her cap), or null
     */
    public static Verdict decide(MoodTier tone, int scold, boolean switchOn, boolean capability, boolean messingOn,
                                 String doseBlockedBy) {
        if (!switchOn) return no("switched off in the config");
        if (!capability) return no("she may not give laxatives");
        int first = firstScold(tone);
        if (first == 0) return no("a Sweet Nanny never does");
        if (scold < first) return no("scolding " + scold + ", she doses from scolding " + first);
        if (!messingOn) return no("messing is off for them");
        if (doseBlockedBy != null) return no("a dose is not possible now: " + doseBlockedBy);
        return new Verdict(Decision.DOSE, "scolding " + scold + ", " + tone);
    }

    private static Verdict no(String why) {
        return new Verdict(Decision.NO_DOSE, why);
    }

    /**
     * The facts for the one line she says when she doses instead of only scolding. {@code mayAdmit} is
     * {@link LaxTalk#mayMention} for her mood: a Strict or Warden Nanny stays coy about what it is.
     */
    public static String facts(UseDiaperOrder.Need need, long minutesAgo, boolean mayAdmit) {
        String ago = minutesAgo <= 0 ? "a short while ago" : minutesAgo == 1 ? "1 minute ago" : minutesAgo + " minutes ago";
        String n = need == UseDiaperOrder.Need.POOP ? "needed to poop" : need == UseDiaperOrder.Need.PEE ? "needed to pee" : "needed the potty";
        return " [Facts: " + ago + " they said they " + n + ", and you told them to use their diaper instead. You checked and they"
                + " held it against your word, so you have just given them something yourself to help them along. It is your doing."
                + (mayAdmit ? " You may say openly that it is a laxative."
                            : " Be coy: do not say what it is or when it works, but never deny it.")
                + " Never blame them for wetting or messing.]";
    }
}
