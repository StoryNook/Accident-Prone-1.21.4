package com.storynook.nanny;

import java.util.List;

import com.storynook.nanny.NannyData.MoodTier;

/**
 * The facts a punishment line is built on (pure Java, unit tested): what she is doing, the real
 * recent reasons the score fell, and the one fixed rule that wetting or messing is never the reason.
 * Code writes these, so the small model has nothing to invent.
 */
public final class PunishmentFacts {

    private PunishmentFacts() {}

    /** Used when no recent reason is known. */
    static final String NO_REASON = "Their behaviour has been poor for a while. Name no specific deed.";

    private static final String[] EVENTS = {"force_fed_lax", "force_fed_diuretic", "crib_nap_punishment", "bound_in_diaper", "locking_pants_on", "leashed_ward",
            "hypnotized_ward", "change_delay_started", "toilet_blocked_punishment", "punishment_gloat", "punishment_sympathy", "discipline"};

    /** True for the events of her own punishments. */
    public static boolean isPunishmentEvent(String category) {
        if (category == null) return false;
        for (String e : EVENTS) if (category.equals(e)) return true;
        return false;
    }

    /** Stance 1, she wants and expects diaper use ({@link PottyAnswer#expectsDiaperUse}). */
    public static final String STANCE_EXPECTS = "A wet or messy diaper is what you want and expect: never speak of it as something to prevent, avoid, hurry before, or keep from getting worse.";
    /** Stance 2, she does not expect it. */
    public static final String STANCE_NOT = "You do not expect or want them to wet or mess: never say you want them to. Using the potty and staying dry are fine to encourage. Never scold an accident.";

    /** The stance sentence for the prompt. */
    public static String stance(boolean expectsDiaperUse) {
        return expectsDiaperUse ? STANCE_EXPECTS : STANCE_NOT;
    }

    /** The reasons and the fixed rule, for the punishment section of the prompt. */
    public static String reasonsAndRule(List<String> reasons, boolean approvesDiaper) {
        StringBuilder sb = new StringBuilder();
        if (reasons == null || reasons.isEmpty()) {
            sb.append(NO_REASON);
        } else {
            sb.append("Why their score fell lately (the only reasons you may give): ").append(String.join("; ", reasons)).append(".");
        }
        sb.append(" Wetting or messing their diaper is never the reason and never something to scold.");
        if (approvesDiaper) sb.append(" You want them to use their diaper.");
        return sb.toString();
    }

    /**
     * What she says an event is about: her own deed, then the reasons and the rule. Empty for an event
     * that is no punishment of hers.
     *
     * @param mayAdmitLax whether her mood lets her say so openly (see {@link LaxTalk#mayMention}); false makes her coy
     */
    public static String forEvent(String category, List<String> reasons, boolean approvesDiaper, boolean mayAdmitLax) {
        if (!isPunishmentEvent(category)) return "";
        String deed = deed(category, mayAdmitLax);
        return " [Facts: " + deed + (deed.isEmpty() ? "" : " ") + reasonsAndRule(reasons, approvesDiaper) + "]";
    }

    /** What she just did, as her own deliberate act. */
    static String deed(String category, boolean mayAdmitLax) {
        switch (category) {
            case "force_fed_lax":
                return "You gave them a laxative yourself, on purpose, as a punishment, so that they mess their diaper. It is your doing, never a consequence of being messy."
                     + (mayAdmitLax ? " You may say openly that you gave it."
                                    : " Be coy: do not say what it is or when it works, but never deny it and never blame them for the mess.");
            case "force_fed_diuretic":
                return "You gave them something yourself, on purpose, as a punishment, so that they need to pee sooner and more. It is your doing, never a consequence of wetting."
                     + (mayAdmitLax ? " You may say openly that you gave it."
                                    : " Be coy: do not say what it is or when it works, but never deny it and never blame them for the wetting.");
            case "crib_nap_punishment":
                return "You are sending them to the crib for a nap as a punishment. They have not disobeyed a crib order.";
            case "bound_in_diaper":
                return "You locked their diaper on yourself, as a punishment.";
            case "locking_pants_on":
                return "You locked pants over their diaper yourself, as a punishment.";
            case "leashed_ward":
                return "You put them on your leash yourself, as a punishment.";
            case "hypnotized_ward":
                return "You are hypnotizing them yourself, as a punishment.";
            case "change_delay_started":
                return "You decided they wait longer for diaper changes, as a punishment.";
            case "toilet_blocked_punishment":
                return "You are keeping them from the toilet, as a punishment.";
            default:
                return "";
        }
    }

    /** Short extra for a diaper check while a laxative she gave is working (she expected the result). */
    public static String laxCheckAngle(boolean soiled) {
        return soiled ? " The laxative you gave them is working, so you expected this: do not sound surprised, do not say \"again\", and never blame them."
                      : "";
    }
}
