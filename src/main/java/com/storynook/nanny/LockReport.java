package com.storynook.nanny;

import java.util.ArrayList;
import java.util.List;

/**
 * Which locks are really on a little right now, and what to call each one. Pure (no Bukkit), unit tested.
 *
 * <p>Several different things can stop a little changing out of what a Nanny put on them, and they used to be
 * mixed up in her speech and in what the little was told:
 * <ul>
 *   <li>LOCKING_PANTS: pants the Nanny locked on over the diaper. The little can neither change nor use a toilet;</li>
 *   <li>BINDING: the locked diaper. It lives in her saved data (the "BINDING_LEGGINGS" order), not on the item: the
 *       little cannot change out of it but can still use a toilet. It stays on when the pants come off;</li>
 *   <li>DIAPER_PUNISHMENT: a diaper punishment is running (stored on the player);</li>
 *   <li>ARMOR_LOCK: the Armor Lock setting of her menu is on for them;</li>
 *   <li>SELF_CHANGE: the timed lock a repeated self change sets.</li>
 * </ul>
 * The mark on the worn diaper item ({@link BindingMark}) is only for show; it never decides anything.
 */
public final class LockReport {

    private LockReport() {}

    public enum Kind { LOCKING_PANTS, BINDING, DIAPER_PUNISHMENT, ARMOR_LOCK, SELF_CHANGE }

    /**
     * A lock of hers (diaper lock or locking pants) is on exactly when she has the order saved and she is still
     * allowed to use it (her mood or the global switch may have changed since).
     */
    public static boolean orderStands(boolean ordered, boolean mayUse) {
        return ordered && mayUse;
    }

    /** A saved order she may no longer carry out is forgotten (the order is the only thing that says "locked"). */
    public static boolean forgetOrder(boolean ordered, boolean mayUse) {
        return ordered && !mayUse;
    }

    /**
     * The check-up's silent re-mark of the worn diaper item: the lock stands, a diaper item is shown (not pants,
     * not bare) and it lost its display mark (a rebuild, a plugin reload). Never speaks.
     */
    public static boolean remarkNeeded(boolean locked, boolean diaperItemWorn, boolean marked) {
        return locked && diaperItemWorn && !marked;
    }

    public record Inputs(String nanny, boolean bindingLocked, boolean lockingPants, boolean diaperPunishment,
                         boolean punishmentEscalated, long punishmentDaysLeft, boolean armorLockFlag,
                         long selfChangeLockMsLeft) {
        /** Without locking pants. */
        public Inputs(String nanny, boolean bindingLocked, boolean diaperPunishment, boolean punishmentEscalated,
                      long punishmentDaysLeft, boolean armorLockFlag, long selfChangeLockMsLeft) {
            this(nanny, bindingLocked, false, diaperPunishment, punishmentEscalated, punishmentDaysLeft, armorLockFlag,
                    selfChangeLockMsLeft);
        }
    }

    public record Lock(Kind kind, String forNanny, String forLittle) {}

    /** Every lock that is really on, in the order the little is told about them. */
    public static List<Lock> locks(Inputs in) {
        List<Lock> out = new ArrayList<>();
        String who = in.nanny() == null || in.nanny().isBlank() ? "Nanny" : in.nanny();
        if (in.lockingPants()) {
            out.add(new Lock(Kind.LOCKING_PANTS,
                    "LOCKING_PANTS: they wear Locking Pants you locked on over their diaper. They can neither change themselves "
                            + "nor use a toilet until you free them. Their diaper stays on under the pants: tell them to use it. "
                            + (in.bindingLocked() ? "The diaper lock is on as well, so even without the pants they could not change out of it."
                                    : "They are not held in a place and may walk around freely."),
                    "You are wearing Locking Pants locked on by " + who + ". You cannot change yourself or use the toilet "
                            + "until " + who + " frees you. Use your diaper."));
        }
        if (in.diaperPunishment()) {
            String left = in.punishmentDaysLeft() <= 0 ? "less than a Minecraft day" : in.punishmentDaysLeft() + " Minecraft day(s)";
            out.add(new Lock(Kind.DIAPER_PUNISHMENT,
                    "DIAPER_PUNISHMENT: they are serving a diaper punishment and cannot change themselves; "
                            + (in.punishmentEscalated() ? "it has escalated to cursed pants. " : "they wear the punishment diaper. ")
                            + left + " remain.",
                    "You are serving a diaper punishment from " + who + ", so you cannot change yourself (" + left + " left)."));
        }
        if (in.bindingLocked()) {
            out.add(new Lock(Kind.BINDING,
                    "BINDING_LEGGINGS: you locked their diaper (a locked diaper, not pants or leggings on top). They cannot change out "
                            + "of it until you free them, even with pants on over it or no diaper showing, but they may still use a "
                            + "toilet unless they wear your locking pants.",
                    "Your diaper is locked by " + who + " (binding lock). You cannot change out of it until "
                            + who + " frees you."));
        }
        if (in.selfChangeLockMsLeft() > 0) {
            long min = minutesCeil(in.selfChangeLockMsLeft());
            out.add(new Lock(Kind.SELF_CHANGE,
                    "SELF_CHANGE_LOCK: they changed themselves out of what you put on them, so for " + min
                            + " more minute(s) they are locked in what you chose and cannot change themselves. "
                            + "This is a timed lock, not locking pants.",
                    who + " locked what she put on you because you changed yourself. You cannot change yourself for about "
                            + min + " more minute(s). Ask " + who + " to change you."));
        }
        if (in.armorLockFlag()) {
            out.add(new Lock(Kind.ARMOR_LOCK,
                    "ARMOR_LOCK: your Armor Lock setting is on for them, so they cannot change or take off their own protection "
                            + "unless you say yes. There is no extra item for it.",
                    "Your protection is locked by " + who + " (Armor Lock setting). You cannot change yourself unless "
                            + who + " allows it."));
        }
        return out;
    }

    /** What the little is told when they try to change themselves, or null when nothing locks them. */
    public static String refusal(Inputs in) {
        List<Lock> l = locks(in);
        return l.isEmpty() ? null : l.get(0).forLittle();
    }

    static long minutesCeil(long ms) {
        return Math.max(1L, (ms + 59_999L) / 60_000L);
    }
}
