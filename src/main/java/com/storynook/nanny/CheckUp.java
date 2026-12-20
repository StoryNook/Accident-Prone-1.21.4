package com.storynook.nanny;

import com.storynook.nanny.NannyData.MoodTier;

/**
 * The "double check" (pure, no Bukkit, unit tested): every now and then a Nanny checks that what she
 * set up still holds. Each standing order she has is read from memory (no world scans) and compared
 * with what the little really wears or where they really are. At most ONE finding is acted on per
 * check-up, in a fixed order of importance. The remedy always reuses something the plugin already
 * does (a put-back, re-equipping, carrying back to the crib).
 *
 * <p>Blame is explicit. A score or signal is only given where the little did it: never when the
 * state was cleared by a server restart (they just logged in), by their death, or by her own action
 * (a change or a carry in progress), and never for something somebody else did (an owner or
 * caregiver changing them).
 */
public final class CheckUp {

    private CheckUp() {}

    /** What was found, in the order they are checked (the first one that holds is acted on). */
    public enum Finding {
        /** A diaper punishment is running but the little is not in the punishment gear. */
        PUNISHMENT_GEAR_MISSING,
        /** The diaper lock is ordered (saved) and the worn diaper item lost its display mark. Only the mark is missing; the lock never was. */
        BINDING_GONE,
        /** Locking pants are ordered (saved) and the little does not wear them. */
        LOCKING_PANTS_GONE,
        /** She ordered the little into the crib (bed, nap, punishment nap) and they are out of it. */
        CRIB_ESCAPED,
        /** Her lock on their protection is on but they wear none. */
        LOCK_WITHOUT_PROTECTION,
        /** She recorded a laxative as working until a time that has not come, and the real effect is gone. */
        LAXATIVE_GONE,
        /** The protection type is not what she put them in. */
        PROTECTION_MISMATCH
    }

    public enum Remedy {
        NONE,
        /** Judge it exactly like a caught self-change (SelfChangeWiring: score once, line, put back). */
        JUDGE_AS_SELF_CHANGE,
        /** Ask for the put-back of what she chose, no score. */
        ASK_PUT_BACK,
        /** Somebody else changed them: that is the new standing order. */
        ACCEPT_NEW_TYPE,
        REEQUIP_PUNISHMENT_GEAR,
        /** Put the display mark back on the worn diaper item. Silent: she does not speak and nothing is logged to the little. */
        REMARK_BINDING,
        /** Put the locking pants back on over the diaper. Silent too. */
        REEQUIP_LOCKING_PANTS,
        RETURN_TO_CRIB,
        /** The laxative went early by the little's doing and she may give another (mood, gap, cap). */
        REDOSE_LAXATIVE,
        /** Forget the dose record (nothing more to do). */
        DROP_RECORD
    }

    /** Why a state is gone. Only LITTLE earns a signal. */
    public enum Cause { LITTLE, JUST_LOGGED_IN, DIED, HER_OWN_ACTION, SOMEBODY_ELSE }

    /** Grace after a login (a server restart clears much) and after a death. */
    public static final long LOGIN_GRACE_MS = 120_000L;
    public static final long DEATH_GRACE_MS = 300_000L;

    /** Whose doing a vanished state is, from what the plugin knows. */
    public static Cause causeOf(long sinceLoginMs, long sinceDeathMs, boolean herActionNow, boolean somebodyElseDidIt) {
        if (herActionNow) return Cause.HER_OWN_ACTION;
        if (somebodyElseDidIt) return Cause.SOMEBODY_ELSE;
        if (sinceLoginMs < LOGIN_GRACE_MS) return Cause.JUST_LOGGED_IN;
        if (sinceDeathMs < DEATH_GRACE_MS) return Cause.DIED;
        return Cause.LITTLE;
    }

    /**
     * Her laxative against the real effect.
     *
     * @param expected  her record says it works until a time that has not come yet
     * @param running   the real effect (the player's stats) is still there
     * @param early     it is gone before the expected end (with a little slack)
     * @param mayRedose a re-dose is possible now: it was a punishment, her mood allows it, the gap has passed, the cap leaves room
     */
    public record Lax(boolean expected, boolean running, boolean early, boolean mayRedose) {
        public static final Lax NONE = new Lax(false, false, false, false);
    }

    /** Everything the check-up needs, read from memory by the wiring. */
    public record Inputs(
            MoodTier tier,
            Cause generalCause,
            // protection
            int putIn, int typeNow, boolean restorePending, boolean permitted, boolean underwearEarned,
            boolean inTrouble, boolean someoneElseChangedIt, boolean alreadyScoredThisMismatch,
            // locks
            boolean lockOn, boolean visibleUnderwear, boolean wearsProtectionItem,
            // punishments
            boolean diaperPunishment, boolean wearsPunishmentGear,
            boolean bindingOrdered, boolean wearsBinding,
            // placement
            boolean cribOrdered, boolean inCrib, boolean escapedByTeleport, boolean mayPlaceInCrib,
            // laxative
            Lax lax,
            // locking pants (the second lock)
            boolean lockingPantsOrdered, boolean wearsLockingPants) {
        /**
         * Without locking pants. {@code wearsBinding} here means "no diaper item is missing its display mark": true
         * unless a diaper item is shown without it (the lock itself is the saved order, not the item).
         */
        public Inputs(MoodTier tier, Cause generalCause, int putIn, int typeNow, boolean restorePending, boolean permitted,
                      boolean underwearEarned, boolean inTrouble, boolean someoneElseChangedIt, boolean alreadyScoredThisMismatch,
                      boolean lockOn, boolean visibleUnderwear, boolean wearsProtectionItem,
                      boolean diaperPunishment, boolean wearsPunishmentGear, boolean bindingOrdered, boolean wearsBinding,
                      boolean cribOrdered, boolean inCrib, boolean escapedByTeleport, boolean mayPlaceInCrib, Lax lax) {
            this(tier, generalCause, putIn, typeNow, restorePending, permitted, underwearEarned, inTrouble, someoneElseChangedIt,
                    alreadyScoredThisMismatch, lockOn, visibleUnderwear, wearsProtectionItem, diaperPunishment, wearsPunishmentGear,
                    bindingOrdered, wearsBinding, cribOrdered, inCrib, escapedByTeleport, mayPlaceInCrib, lax, false, true);
        }

        /** Without a laxative to audit. */
        public Inputs(MoodTier tier, Cause generalCause, int putIn, int typeNow, boolean restorePending, boolean permitted,
                      boolean underwearEarned, boolean inTrouble, boolean someoneElseChangedIt, boolean alreadyScoredThisMismatch,
                      boolean lockOn, boolean visibleUnderwear, boolean wearsProtectionItem,
                      boolean diaperPunishment, boolean wearsPunishmentGear, boolean bindingOrdered, boolean wearsBinding,
                      boolean cribOrdered, boolean inCrib, boolean escapedByTeleport, boolean mayPlaceInCrib) {
            this(tier, generalCause, putIn, typeNow, restorePending, permitted, underwearEarned, inTrouble, someoneElseChangedIt,
                    alreadyScoredThisMismatch, lockOn, visibleUnderwear, wearsProtectionItem, diaperPunishment, wearsPunishmentGear,
                    bindingOrdered, wearsBinding, cribOrdered, inCrib, escapedByTeleport, mayPlaceInCrib, Lax.NONE);
        }
    }

    /**
     * @param scored  the little's doing and a signal is due (the wiring applies it)
     * @param speak   she says a written line (the self-change path says its own, so it is false there)
     */
    public record Decision(Finding finding, Remedy remedy, boolean scored, boolean speak, String text) {
        public static final Decision ALL_WELL = new Decision(null, Remedy.NONE, false, false, null);
        public boolean found() { return finding != null; }
    }

    private static Decision d(Finding f, Remedy r, boolean scored, boolean speak, String text) {
        return new Decision(f, r, scored, speak, text);
    }

    /** A Sweet Nanny does not punish: she still fixes things gently, with no signal. */
    public static boolean mayScore(MoodTier tier) {
        return tier != MoodTier.SWEET;
    }

    public static Decision decide(Inputs in) {
        boolean stateless = in.generalCause() == Cause.HER_OWN_ACTION;   // a change or a carry is under way: look again later
        if (stateless) return Decision.ALL_WELL;
        boolean blame = in.generalCause() == Cause.LITTLE;

        if (in.diaperPunishment() && !in.wearsPunishmentGear()) {
            return d(Finding.PUNISHMENT_GEAR_MISSING, Remedy.REEQUIP_PUNISHMENT_GEAR, false, true,
                    "diaper punishment gear is not on");
        }
        if (in.bindingOrdered() && !in.wearsBinding()) {
            // Only the display mark on the shown diaper is missing; the lock is the saved order. Silent.
            return d(Finding.BINDING_GONE, Remedy.REMARK_BINDING, false, false, "diaper lock mark missing on the worn diaper");
        }
        if (in.lockingPantsOrdered() && !in.wearsLockingPants()) {
            return d(Finding.LOCKING_PANTS_GONE, Remedy.REEQUIP_LOCKING_PANTS, false, false, "locking pants are gone");
        }
        if (in.cribOrdered() && !in.inCrib() && in.mayPlaceInCrib()) {
            // Leaving by teleport (a command, a pearl, a portal) is the little's doing; a restart, a
            // death or a knock out of the crib is not.
            boolean theirs = in.escapedByTeleport() && blame && mayScore(in.tier());
            return d(Finding.CRIB_ESCAPED, Remedy.RETURN_TO_CRIB, theirs, true, "out of the crib she ordered");
        }
        if (in.lockOn() && in.visibleUnderwear() && !in.wearsProtectionItem() && in.putIn() >= 0 && !in.restorePending()) {
            return d(Finding.LOCK_WITHOUT_PROTECTION, Remedy.ASK_PUT_BACK, false, true,
                    "locked protection but nothing worn");
        }
        Lax lax = in.lax() == null ? Lax.NONE : in.lax();
        if (lax.expected() && !lax.running() && lax.early()) {
            // Gone before its time. Only the little's own doing is scored (a restart, a death or a caregiver is not);
            // she doses again only then, and only if mood, gap and cap allow; otherwise the record is just dropped.
            boolean theirs = blame && mayScore(in.tier());
            Remedy r = blame && lax.mayRedose() ? Remedy.REDOSE_LAXATIVE : Remedy.DROP_RECORD;
            return d(Finding.LAXATIVE_GONE, r, theirs, false, "laxative gone before the expected end (" + in.generalCause() + ")");
        }
        if (in.putIn() >= 0 && in.typeNow() != in.putIn() && !in.restorePending()
                && SelfChangeRule.lessProtective(in.putIn(), in.typeNow())) {
            if (in.someoneElseChangedIt()) {
                return d(Finding.PROTECTION_MISMATCH, Remedy.ACCEPT_NEW_TYPE, false, false,
                        "changed by somebody else, now type " + in.typeNow());
            }
            boolean violation = SelfChangeRule.isViolation(in.putIn(), in.typeNow(), in.tier(), in.inTrouble(),
                    in.permitted(), in.underwearEarned());
            if (!violation) return Decision.ALL_WELL;   // allowed (a yes, earned underwear, or this mood does not mind)
            if (blame && !in.alreadyScoredThisMismatch()) {
                // Exactly a caught self-change: one score, one line, a put-back. Nothing is counted
                // twice with SelfChangeGuard, which would have set restorePending when it caught it.
                return d(Finding.PROTECTION_MISMATCH, Remedy.JUDGE_AS_SELF_CHANGE, true, false,
                        "type " + in.typeNow() + " instead of " + in.putIn());
            }
            return d(Finding.PROTECTION_MISMATCH, Remedy.ASK_PUT_BACK, false, true,
                    "type " + in.typeNow() + " instead of " + in.putIn() + " (" + in.generalCause() + ")");
        }
        return Decision.ALL_WELL;
    }

    /** The next check-up in this many milliseconds: the base plus up to half again; 0 seconds = never. */
    public static long nextDelayMs(int baseSeconds, double roll) {
        if (baseSeconds <= 0) return Long.MAX_VALUE;
        double r = Math.max(0.0, Math.min(1.0, roll));
        return Math.round(baseSeconds * 1000.0 * (1.0 + 0.5 * r));
    }

    /** The "[CheckUp]" log line, or null when all is well. */
    public static String logLine(String nanny, Decision d) {
        if (d == null || !d.found()) return null;
        return "[CheckUp] " + nanny + ": " + d.finding() + " (" + d.text() + ") -> " + d.remedy();
    }
}
