package com.storynook.nanny;

import java.util.Map;

import com.storynook.nanny.DisciplineDispatcher.Band;

/**
 * Her answer when a little asks for the potty, decided in code for every chat tier (pure, no
 * Bukkit, unit tested). The model and the written lines only SAY the decision.
 *
 * <ul>
 *   <li>YES: as always.</li>
 *   <li>HOLD_IT: a temporary no. Asking again during the wait gets {@code REMIND_HOLD} (no new roll);
 *       after the wait the next ask is rolled again with a better chance of yes.</li>
 *   <li>USE_DIAPER: a no that stays until the little has an accident (any cause), then clears. Only
 *       offered while the little really wears protection (type 1 to 3), never in plain underwear.</li>
 * </ul>
 *
 * <p>Chances (all tunable, see {@link Settings}): Sweet always yes. Caring yes, except in the two
 * worst bands (SEVERE and FLOOR), where {@code caringHoldPercent} of the time she says hold it.
 * Strict and Warden: a yes chance that falls in even steps from the good-standing value (NONE) to
 * the worst-band value (SEVERE and FLOOR); the rest is split between hold it and use your diaper
 * ({@code diaperSharePercent}, more with accident encouragement). Warden during a diaper punishment
 * or locked protection always says use your diaper. A laxative she gave also pushes towards the
 * diaper. Potty encouragement adds {@code pottyEncouragementBonus} to the yes chance; a request
 * right after a hold-it wait ended adds {@code afterHoldBonus}.
 */
public final class PottyAnswer {

    private PottyAnswer() {}

    public enum Answer {
        YES("potty_answer_yes"),
        HOLD_IT("potty_answer_hold"),
        USE_DIAPER("potty_answer_diaper"),
        REMIND_HOLD("potty_remind_hold"),
        REMIND_DIAPER("potty_remind_diaper");

        /** The nanny_messages.yml category with her line for this answer, per mood. */
        public final String category;
        Answer(String category) { this.category = category; }

        public boolean isDenial() { return this != YES; }
    }

    /** What a denial already in force on the little is, read from the ledger. */
    public enum Denial { NONE, HOLD, DIAPER }

    /** The ledger's setBy marks for her two kinds of no. */
    public static final String SET_BY_HOLD = "nanny_hold";
    public static final String SET_BY_DIAPER = "nanny_diaper";

    /** Signal written when the little uses the toilet against a no of hers. */
    public static final String SIGNAL_DISOBEYED = "potty_disobeyed";

    public record Settings(int strictYesGood, int strictYesWorst, int wardenYesGood, int wardenYesWorst,
                           int caringHoldPercent, int diaperSharePercent, int diaperShareAccidentPercent,
                           int pottyEncouragementBonus, int afterHoldBonus, int holdSeconds, int disobeyScore) {
        public static final Settings DEFAULTS = new Settings(70, 30, 50, 10, 30, 50, 75, 20, 25, 120, -8);

        /** Reads the Nanny_Permissions_* keys of the plugin's global config; missing ones keep their defaults. */
        public static Settings fromConfig(Map<String, Object> cfg) {
            Settings d = DEFAULTS;
            if (cfg == null) return d;
            return new Settings(
                    pct(cfg, "Strict_Yes_Percent_Good", d.strictYesGood), pct(cfg, "Strict_Yes_Percent_Worst", d.strictYesWorst),
                    pct(cfg, "Warden_Yes_Percent_Good", d.wardenYesGood), pct(cfg, "Warden_Yes_Percent_Worst", d.wardenYesWorst),
                    pct(cfg, "Caring_Hold_Percent_Worst", d.caringHoldPercent), pct(cfg, "Diaper_Share_Percent", d.diaperSharePercent),
                    pct(cfg, "Diaper_Share_Percent_Accident_Encouragement", d.diaperShareAccidentPercent),
                    pct(cfg, "Potty_Encouragement_Yes_Bonus", d.pottyEncouragementBonus), pct(cfg, "After_Hold_Yes_Bonus", d.afterHoldBonus),
                    Math.max(0, num(cfg, "Hold_It_Seconds", d.holdSeconds)), num(cfg, "Disobey_Score", d.disobeyScore));
        }

        private static int pct(Map<String, Object> cfg, String key, int def) {
            return Math.max(0, Math.min(100, num(cfg, key, def)));
        }

        private static int num(Map<String, Object> cfg, String key, int def) {
            Object v = cfg.get("Nanny_Permissions_" + key);
            return v instanceof Number ? ((Number) v).intValue() : def;
        }
    }

    /**
     * @param tier             her mood (null and CUSTOM count as CARING)
     * @param band             the little's behaviour band
     * @param denial           a no of hers already in force
     * @param alreadyAllowed   a yes (hers or the owner's) is already on the ledger
     * @param wearsProtection  the little wears a pull-up or diaper (type 1 to 3)
     * @param diaperPunishment a diaper punishment is running
     * @param lockedProtection her lock on their protection is on
     * @param laxativePunishment a laxative she gave is still working
     * @param accidentEncouragement / pottyEncouragement her own settings
     * @param afterHold        a hold-it wait has just ended (this ask earns the better chance)
     * @param roll             a random number in [0, 1)
     * @param lockingPants     the little wears her Locking Pants: never a yes, whatever the mood, whatever was said before
     */
    public record Inputs(NannyData.MoodTier tier, Band band, Denial denial, boolean alreadyAllowed,
                         boolean wearsProtection, boolean diaperPunishment, boolean lockedProtection,
                         boolean laxativePunishment, boolean accidentEncouragement, boolean pottyEncouragement,
                         boolean afterHold, double roll, boolean lockingPants) {
        /** Without locking pants. */
        public Inputs(NannyData.MoodTier tier, Band band, Denial denial, boolean alreadyAllowed,
                      boolean wearsProtection, boolean diaperPunishment, boolean lockedProtection,
                      boolean laxativePunishment, boolean accidentEncouragement, boolean pottyEncouragement,
                      boolean afterHold, double roll) {
            this(tier, band, denial, alreadyAllowed, wearsProtection, diaperPunishment, lockedProtection,
                    laxativePunishment, accidentEncouragement, pottyEncouragement, afterHold, roll, false);
        }
    }

    /** The yes chance in percent, before the bonuses. Sweet 100; Caring 100 (the hold chance is separate). */
    static int yesPercent(NannyData.MoodTier tier, Band band, Settings s) {
        int idx = band == null ? 0 : Math.min(4, Math.max(0, band.ordinal() - 0));   // NONE 0 .. SEVERE 4, FLOOR 4
        if (tier == NannyData.MoodTier.STRICT) return lerp(s.strictYesGood, s.strictYesWorst, idx);
        if (tier == NannyData.MoodTier.WARDEN) return lerp(s.wardenYesGood, s.wardenYesWorst, idx);
        return 100;
    }

    private static int lerp(int good, int worst, int idx) {
        return Math.round(good + (worst - good) * (idx / 4f));
    }

    public static boolean worstBands(Band band) {
        return band == Band.SEVERE || band == Band.FLOOR;
    }

    public static Answer decide(Inputs in, Settings s) {
        // Locking pants keep them off every toilet: she never promises or grants it, the answer is the diaper.
        if (in.lockingPants()) return in.wearsProtection() ? Answer.USE_DIAPER : Answer.HOLD_IT;
        if (in.denial() == Denial.HOLD) return Answer.REMIND_HOLD;
        if (in.denial() == Denial.DIAPER) return in.wearsProtection() ? Answer.REMIND_DIAPER : Answer.YES;
        if (in.alreadyAllowed()) return Answer.YES;
        NannyData.MoodTier tier = in.tier() == null || in.tier() == NannyData.MoodTier.CUSTOM
                ? NannyData.MoodTier.CARING : in.tier();
        if (tier == NannyData.MoodTier.SWEET) return Answer.YES;

        boolean diaperOk = in.wearsProtection();
        if (tier == NannyData.MoodTier.WARDEN && (in.diaperPunishment() || in.lockedProtection())) {
            return diaperOk ? Answer.USE_DIAPER : Answer.HOLD_IT;
        }
        int diaperShare = in.accidentEncouragement() ? s.diaperShareAccidentPercent() : s.diaperSharePercent();
        if (in.laxativePunishment() && tier != NannyData.MoodTier.CARING) diaperShare = Math.max(diaperShare, 75);

        double r = Math.max(0.0, Math.min(0.999999, in.roll())) * 100.0;
        if (tier == NannyData.MoodTier.CARING) {
            if (!worstBands(in.band())) return Answer.YES;
            int hold = in.afterHold() ? Math.max(0, s.caringHoldPercent() - s.afterHoldBonus()) : s.caringHoldPercent();
            if (in.pottyEncouragement()) hold = Math.max(0, hold - s.pottyEncouragementBonus());
            if (r >= hold) return Answer.YES;
            return in.accidentEncouragement() && diaperOk ? Answer.USE_DIAPER : Answer.HOLD_IT;
        }
        int yes = yesPercent(tier, in.band(), s);
        if (in.pottyEncouragement()) yes += s.pottyEncouragementBonus();
        if (in.afterHold()) yes += s.afterHoldBonus();
        yes = Math.min(100, yes);
        if (r < yes) return Answer.YES;
        // The rest is split between hold it and use your diaper (the diaper only when they wear one).
        double rest = (r - yes) / Math.max(1.0, 100.0 - yes) * 100.0;
        return diaperOk && rest < diaperShare ? Answer.USE_DIAPER : Answer.HOLD_IT;
    }

    /**
     * Whether she wants and expects the little to use the diaper right now. This is the one rule that
     * every text about diaper use follows (her accident reaction, the stance in the prompt, the hints
     * about clean and dry diapers); it uses the same three inputs as {@link #decide}: her accident
     * encouragement setting, the little's behaviour band (the punishment points) and her mood.
     * <ul>
     *   <li>A standing "use your diaper" order, locking pants, a diaper punishment or locked protection: always.</li>
     *   <li>Sweet: never (she always lets them use the potty).</li>
     *   <li>Caring (and Custom, which counts as Caring here as in {@link #decide}): the setting is on and the
     *       little is in one of the two worst bands.</li>
     *   <li>Strict: one of the two worst bands, or the setting is on and the band is not NONE.</li>
     *   <li>Warden: the setting is on, or the band is not NONE.</li>
     * </ul>
     */
    public static boolean expectsDiaperUse(NannyData.MoodTier tier, Band band, boolean accidentEncouragement,
                                           boolean orderStands, boolean diaperPunishment,
                                           boolean lockedProtection, boolean lockingPants) {
        if (orderStands || lockingPants || diaperPunishment || lockedProtection) return true;
        NannyData.MoodTier t = tier == null || tier == NannyData.MoodTier.CUSTOM ? NannyData.MoodTier.CARING : tier;
        Band b = band == null ? Band.NONE : band;
        switch (t) {
            case SWEET:  return false;
            case STRICT: return worstBands(b) || (accidentEncouragement && b != Band.NONE);
            case WARDEN: return accidentEncouragement || b != Band.NONE;
            default:     return accidentEncouragement && worstBands(b);
        }
    }

    /** True when using the toilet now is disobeying a no of hers. */
    public static boolean isDisobedience(Denial denial) {
        return denial == Denial.HOLD || denial == Denial.DIAPER;
    }

    /** True when an accident (wetting or messing, any cause) ends this denial. Only "use your diaper" does. */
    public static boolean accidentClears(Denial denial) {
        return denial == Denial.DIAPER;
    }

    /** The denial a ledger entry's setBy mark stands for (NONE for an owner's, a rule's or an ordinary one). */
    public static Denial denialOf(String setBy) {
        if (SET_BY_HOLD.equals(setBy)) return Denial.HOLD;
        if (SET_BY_DIAPER.equals(setBy)) return Denial.DIAPER;
        return Denial.NONE;
    }

    /** The sentence given to the model for this turn: it only says the decision in its own words. */
    public static String promptLine(Answer a) {
        switch (a) {
            case YES:           return "You have decided: YES, they may use the potty now. Say so in your own words.";
            case HOLD_IT:       return "You have decided: NO, hold it for now; they may ask again in a little while. Say so in your own words.";
            case USE_DIAPER:    return "You have decided: NO, they are to just use their diaper, and that stays until they have an accident. Say so in your own words.";
            case REMIND_HOLD:   return "You have already told them to hold it and not to ask again yet. Remind them shortly, in your own words.";
            case REMIND_DIAPER: return "You have already told them to just use their diaper until they have an accident. Remind them shortly, in your own words.";
            default:            return "";
        }
    }
}
