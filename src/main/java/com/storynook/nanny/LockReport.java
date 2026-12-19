package com.storynook.nanny;

import java.util.ArrayList;
import java.util.List;

/**
 * Which locks are really on a little right now, and what to call each one. Pure (no Bukkit), unit tested.
 *
 * <p>Several different things can stop a little changing out of what a Nanny put on them, and they used to be
 * mixed up in her speech and in what the little was told:
 * <ul>
 *   <li>BINDING: the diaper they wear carries her binding mark (the item itself, see {@link BindingMark});</li>
 *   <li>DIAPER_PUNISHMENT: a diaper punishment is running (stored on the player);</li>
 *   <li>ARMOR_LOCK: the Armor Lock setting of her menu is on for them;</li>
 *   <li>SELF_CHANGE: the timed lock a repeated self change sets.</li>
 * </ul>
 * A remembered "binding leggings" entry alone is not a lock: it counts only while the marked item is worn.
 */
public final class LockReport {

    private LockReport() {}

    public enum Kind { BINDING, DIAPER_PUNISHMENT, ARMOR_LOCK, SELF_CHANGE }

    /** What happens to a remembered binding order that the worn item does not back up. */
    public enum Reconcile {
        /** Nothing ordered, or ordered and worn: nothing to do. */
        CONSISTENT,
        /** Ordered, not worn, she may bind: she puts it back (check-up / her equip path). */
        PUT_BACK,
        /** Ordered, not worn, and she may not (mood changed, feature off): forget the order. */
        DROP_ORDER
    }

    /**
     * The worn item is the truth; the remembered order only says what she wants. A little whose underwear is
     * not shown (no leggings item to carry a mark) cannot be checked, so the order stands as it is.
     */
    public static Reconcile reconcile(boolean ordered, boolean wornMarked, boolean mayBind, boolean underwearVisible) {
        if (!ordered || wornMarked || !underwearVisible) return Reconcile.CONSISTENT;
        return mayBind ? Reconcile.PUT_BACK : Reconcile.DROP_ORDER;
    }

    public record Inputs(String nanny, boolean bindingWorn, boolean diaperPunishment, boolean punishmentEscalated,
                         long punishmentDaysLeft, boolean armorLockFlag, long selfChangeLockMsLeft) {}

    public record Lock(Kind kind, String forNanny, String forLittle) {}

    /** Every lock that is really on, in the order the little is told about them. */
    public static List<Lock> locks(Inputs in) {
        List<Lock> out = new ArrayList<>();
        String who = in.nanny() == null || in.nanny().isBlank() ? "Nanny" : in.nanny();
        if (in.diaperPunishment()) {
            String left = in.punishmentDaysLeft() <= 0 ? "less than a Minecraft day" : in.punishmentDaysLeft() + " Minecraft day(s)";
            out.add(new Lock(Kind.DIAPER_PUNISHMENT,
                    "DIAPER_PUNISHMENT: they are serving a diaper punishment and cannot change themselves; "
                            + (in.punishmentEscalated() ? "it has escalated to cursed pants. " : "they wear the punishment diaper. ")
                            + left + " remain.",
                    "You are serving a diaper punishment from " + who + ", so you cannot change yourself (" + left + " left)."));
        }
        if (in.bindingWorn()) {
            out.add(new Lock(Kind.BINDING,
                    "BINDING_LEGGINGS: the diaper they are wearing carries your binding lock (it is a locked diaper, not pants or "
                            + "leggings on top). They cannot change out of it until you free them.",
                    "The diaper you are wearing is locked by " + who + " (binding lock). You cannot change out of it until "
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
