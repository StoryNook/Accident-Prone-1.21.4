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

    /** What she gives: a laxative, or a diuretic when the need they named was to pee. */
    public enum Dose { LAXATIVE, DIURETIC }

    /** PEE gets a diuretic; POOP, EITHER and anything unknown get the laxative, as before. */
    public static Dose doseFor(UseDiaperOrder.Need need) {
        return need == UseDiaperOrder.Need.PEE ? Dose.DIURETIC : Dose.LAXATIVE;
    }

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
     * @param capability    NannyPolicy allows FORCE_FEED_LAXATIVE (FORCE_FEED_DIURETIC for a diuretic) for her
     * @param messingOn     the dose can work: for a laxative the little has messing on (and the server); for a diuretic it is switched on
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

    /** The most doses one Warden gives at once, then Strict, then the rest (Custom by its tone). */
    public static final int DEFAULT_BURST_CEILING = 3;

    /** How many doses this tone may give in one go at most (before the config ceiling and the cap): Warden 3, Strict 2, others 1. */
    public static int burstMax(MoodTier tone) {
        switch (tone == null ? MoodTier.CARING : tone) {
            case WARDEN: return 3;
            case STRICT: return 2;
            default:     return 1;
        }
    }

    /** "Extra naughty": the behaviour band is Severe or worse. */
    public static boolean extraNaughty(DisciplineDispatcher.Band band) {
        return band == DisciplineDispatcher.Band.SEVERE || band == DisciplineDispatcher.Band.FLOOR;
    }

    /**
     * "Trapped": the little cannot get to a toilet because of her. Her Locking Pants are on, or one of her holds runs:
     * a crib nap, a trap hold, a high chair seat or the leash (the names the discipline code uses for what runs now).
     */
    public static boolean trapped(boolean lockingPantsOn, java.util.Collection<String> running) {
        if (lockingPantsOn) return true;
        if (running == null) return false;
        for (String a : running) {
            if ("CRIB_NAP".equals(a) || "TRAP_USE".equals(a) || "HIGHCHAIR".equals(a) || "LEASH_WARD".equals(a)
                    || "LOCKING_PANTS".equals(a)) return true;
        }
        return false;
    }

    /** How many doses she gives for a held order, and whether the minimum gap between her doses is waived for them. */
    public record Burst(int doses, boolean gapWaived) {}

    /**
     * The burst: only for a held "use your diaper" order (the caller is on that path) and only when she is extra
     * naughty (Severe or worse) AND the little is trapped. Then the gap is waived and she may give up to
     * {@link #burstMax} doses (at most {@code ceiling}, 1 = off), limited to the whole doses that fit under her cap.
     * Otherwise it is one dose with the gap rule unchanged. {@code doses} 0 means no dose fits.
     *
     * @param durationUnits the effect time already stacked (units)
     * @param herCapUnits   her own cap (never above the overall cap), units
     * @param doseUnits     what one dose adds, units
     */
    public static Burst burst(MoodTier tone, int ceiling, boolean extraNaughty, boolean trapped,
                              int durationUnits, int herCapUnits, int doseUnits) {
        if (!extraNaughty || !trapped) return new Burst(1, false);
        int max = Math.min(burstMax(tone), Math.max(1, ceiling));
        if (max <= 1) return new Burst(1, false);
        int fit = doseUnits <= 0 ? 0 : com.storynook.PlayerStatsManagement.LaxMath.headroom(durationUnits, herCapUnits) / doseUnits;
        return new Burst(Math.min(max, fit), true);
    }

    private static Verdict no(String why) {
        return new Verdict(Decision.NO_DOSE, why);
    }

    /**
     * The facts for the one line she says when she doses instead of only scolding. {@code mayAdmit} is
     * {@link LaxTalk#mayMention} for her mood: a Strict or Warden Nanny stays coy about what it is.
     */
    public static String facts(UseDiaperOrder.Need need, long minutesAgo, boolean mayAdmit) {
        return facts(need, minutesAgo, mayAdmit, 1);
    }

    /** As above; with more than one dose she says so, a coy mood only as "more than one" (never the substance's name). */
    public static String facts(UseDiaperOrder.Need need, long minutesAgo, boolean mayAdmit, int doses) {
        String more = doses <= 1 ? ""
                : mayAdmit ? " You gave them " + doses + " doses, one after the other."
                           : " You gave them more than one helping, plenty.";
        return facts1(need, minutesAgo, mayAdmit) + more;
    }

    private static String facts1(UseDiaperOrder.Need need, long minutesAgo, boolean mayAdmit) {
        String ago = minutesAgo <= 0 ? "a short while ago" : minutesAgo == 1 ? "1 minute ago" : minutesAgo + " minutes ago";
        String n = need == UseDiaperOrder.Need.POOP ? "needed to poop" : need == UseDiaperOrder.Need.PEE ? "needed to pee" : "needed the potty";
        return " [Facts: " + ago + " they said they " + n + ", and you told them to use their diaper instead. You checked and they"
                + " held it against your word, so you have just given them something yourself to help them along. It is your doing."
                + (mayAdmit ? (need == UseDiaperOrder.Need.PEE ? " You may say openly that it is a diuretic, which makes them need to pee sooner."
                                                               : " You may say openly that it is a laxative.")
                            : " Be coy: do not say what it is or when it works, but never deny it.")
                + " Never blame them for wetting or messing.]";
    }
}
