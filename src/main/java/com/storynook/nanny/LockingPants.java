package com.storynook.nanny;

/**
 * The decisions about the Nanny's locking pants (the second lock): pure (no Bukkit), unit tested.
 * The pants go over a locked diaper: the little can neither change nor use a toilet, and the diaper
 * under them is left exactly as it is. The game side is {@link LockWiring}.
 */
public final class LockingPants {

    private LockingPants() {}

    /** The capability / saved-order name, the same in her persistent punishments list. */
    public static final String ACTION = "LOCKING_PANTS";
    /** The diaper lock's saved-order name (kept from before, saved Nannies already have it). */
    public static final String BINDING = "BINDING_LEGGINGS";
    /** Score at which she may lock the pants on (binding is -65). Config: Nanny.Behavior.Score_Threshold_Locking_Pants. */
    public static final int DEFAULT_SCORE = -80;
    public static final String DISPLAY_NAME = "Locking Pants";

    /**
     * Why she cannot put the locking pants on now, or null when she can. Reasons are stable text (logged once per change).
     *
     * @param score          the little's behaviour score
     * @param threshold      the score at or below which she may use them
     * @param ordered        the pants are already ordered (saved)
     * @param cursedPants    the diaper punishment's escalated cursed pants are on
     * @param diaperPunishment a diaper punishment is running
     */
    public static String blockedWhy(int score, int threshold, boolean ordered, boolean cursedPants, boolean diaperPunishment) {
        if (cursedPants) return "already in cursed pants";
        if (diaperPunishment) return "already serving a diaper punishment";
        if (ordered) return "already in locking pants";
        if (score > threshold) return "too mild a score for locking pants";
        return null;
    }

    /** Score at which she lets them out of the pants again (the pants only; the diaper lock has its own release). */
    public static final int DEFAULT_RELEASE_SCORE = -60;
    /** The least she keeps them in the pants after she saw them on (minutes), so they are never in and out at once. */
    public static final int DEFAULT_MIN_MINUTES = 10;

    /** The pants come off when the behaviour has recovered to the release score and they were worn for the minimum. */
    public static boolean releaseDue(int score, int releaseScore, long wornMs, long minMs) {
        return score >= releaseScore && wornMs >= minMs;
    }

    /**
     * Pants worn that no saved order stands behind (the order was forgotten, a reload lost it, her mood changed): the little
     * would be stuck in them for ever, so the check-up takes them off.
     */
    public static boolean strayPants(boolean wearing, boolean orderStands) {
        return wearing && !orderStands;
    }

    /** The diaper punishment cannot start on a little in locking pants (it would drop them on the floor). */
    public static String punishmentBlockedWhy(boolean lockingPantsOrdered) {
        return lockingPantsOrdered ? "already in locking pants" : null;
    }

    /** What happens to whatever was in the leggings slot when the pants go on. */
    public enum PriorSlot {
        /** Nothing worn: nothing to hand back. */
        NOTHING,
        /** Their diaper item: it is not an item to keep (the diaper stays in their stats and shows again later). */
        DIAPER_ITEM,
        /** Their own pants, leggings or armour: handed back to the little, never destroyed. */
        HAND_BACK,
        /** The locking pants themselves are already on: replace in place, nothing to hand back. */
        LOCKING_PANTS
    }

    public static PriorSlot priorSlot(boolean empty, boolean diaperItem, boolean lockingPants) {
        if (empty) return PriorSlot.NOTHING;
        if (lockingPants) return PriorSlot.LOCKING_PANTS;
        return diaperItem ? PriorSlot.DIAPER_ITEM : PriorSlot.HAND_BACK;
    }

    /**
     * May the little take the item in the leggings slot off or swap it (inventory click, drop, a creative
     * edit, a dispenser, a caregiver's equip command)? Never while the locking pants are on.
     */
    public static boolean slotIsFrozen(boolean wearingLockingPants) {
        return wearingLockingPants;
    }

    /** True when the Nanny's change must take the pants off and put them back (her own change under pants). */
    public static boolean changeSwapsPants(boolean wearingLockingPants) {
        return wearingLockingPants;
    }

    /** The line the little is told where the toilet refuses them. */
    public static String toiletRefusal(String nanny) {
        String who = nanny == null || nanny.isBlank() ? "your Nanny" : nanny;
        return "Your Locking Pants, locked on by " + who + ", keep you from using the toilet. Use your diaper.";
    }

    /** The line when the little tries to take the pants off. */
    public static String removeRefusal(String nanny) {
        String who = nanny == null || nanny.isBlank() ? "your Nanny" : nanny;
        return "Your Locking Pants are locked on by " + who + ". You cannot take them off until " + who + " frees you.";
    }

    /** The model number of the pants for a wet and messy state (626015 clean, 626016 wet, 626017 messy, 626018 both). */
    public static int modelFor(double wetness, double fullness) {
        boolean wet = wetness >= 100, mess = fullness >= 100;
        if (wet && mess) return 626018;
        if (wet) return 626016;
        if (mess) return 626017;
        return 626015;
    }
}
