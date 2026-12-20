package com.storynook.nanny;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Her memory of telling a little to use their diaper (pure Java, no Bukkit, unit tested). When her
 * answer to a potty request is "use your diaper", she remembers it: which need the little named,
 * the diaper's wetness and fullness right then, and when. A later diaper check she really performs
 * may then find that the little held it instead of obeying, and she scolds that (never the wetting
 * or messing). Memory only; a restart forgets every order.
 *
 * <p>The decision table, in the order {@link #evaluate} applies it:
 * <ol>
 *   <li>Older than the maximum age: cleared (EXPIRED).</li>
 *   <li>No longer in protection, or in another underwear type than at the start: cleared (NO_DIAPER).</li>
 *   <li>Wetness or fullness lower than at the start: someone changed them, cleared (CHANGED).</li>
 *   <li>The matching stat rose above the start (PEE: wetness, POOP: fullness, EITHER: either):
 *       cleared silently (OBEYED).</li>
 *   <li>Not a real look, or the grace period (or the gap after the last scolding) has not run out: it stands.</li>
 *   <li>Obeying was not possible (the matching bladder or bowel level is not above
 *       {@link #CAN_GO_ABOVE}, the level at which /pee and /poop work, or the matching diaper stat is
 *       already at the limit and cannot show a rise): it stands, no blame.</li>
 *   <li>Otherwise: SCOLD. The scold count goes up, the timer restarts with the repeat gap; at the
 *       maximum number of scoldings the order is cleared (SCOLDED_OUT). When she then gives a laxative
 *       ({@link DiaperOrderLaxative}) the order is cleared too (DOSED): she has taken it into her own hands.</li>
 * </ol>
 * Events clear without judging: {@link #clear} (toilet used, a yes or a toilet grant, changed, logout,
 * death, sleep, Nanny gone) and {@link #onAccident}.
 */
public final class UseDiaperOrder {

    /** The need the little named when they asked. */
    public enum Need { PEE, POOP, EITHER }

    /** Why an order ended (for the log). */
    public enum ClearReason {
        OBEYED, CHANGED, NO_DIAPER, GRANTED, TOILET, LEFT, DIED, ASLEEP, NANNY_GONE, EXPIRED, SCOLDED_OUT, SUPERSEDED, DOSED
    }

    public enum Outcome { NO_ORDER, STANDS, CLEARED, SCOLD }

    /** The bladder and bowel levels above which /pee and /poop work (Toilet and CommandHandler use "> 10"). */
    public static final double CAN_GO_ABOVE = 10;
    /** A diaper stat at this value cannot rise any more, so a pee or mess would not show. */
    public static final double LIMIT = 100;

    /** The numbers (config). */
    public record Settings(long graceMs, long repeatMs, int maxScolds, long maxAgeMs, int penalty) {
        public static final Settings DEFAULTS = new Settings(3 * 60_000L, 5 * 60_000L, 2, 15 * 60_000L, -3);
    }

    /** What the little's body and diaper are now. */
    public record Body(double wetness, double fullness, double bladder, double bowels, int underwearType) {}

    /** One order. */
    public record Order(Need need, double baseWet, double baseFull, int baseType, long setAtMs, long judgeAtMs, int scolds) {}

    /** The result of an evaluation. {@code cleared} is true when the order is gone afterwards. */
    public record Result(Outcome outcome, ClearReason reason, Need need, long minutesAgo, int scolds) {
        public boolean cleared() { return outcome == Outcome.CLEARED || (outcome == Outcome.SCOLD && reason == ClearReason.SCOLDED_OUT); }
    }

    public enum Told { SET, WIDENED, KEPT }

    private static final Result NONE = new Result(Outcome.NO_ORDER, null, null, 0, 0);

    private volatile Settings settings;
    private final Map<String, Order> orders = new HashMap<>();

    public UseDiaperOrder(Settings settings) {
        this.settings = settings == null ? Settings.DEFAULTS : settings;
    }

    /** The server's numbers may change with a config reload. */
    public void setSettings(Settings s) {
        if (s != null) settings = s;
    }

    // ---- which need was named ----

    private static final Pattern PEE = Pattern.compile("\\b(pee|peepee|pee-pee|wee|weewee|tinkle|number one|bladder)\\b");
    private static final Pattern POOP = Pattern.compile("\\b(poop|poo|poopy|poops|pooping|number two|bowels?|bm|mess|messy|messing)\\b");

    /** PEE or POOP when only one is named; EITHER for both or for just "potty", "toilet", "go". */
    public static Need needOf(String message) {
        String m = message == null ? "" : message.toLowerCase(Locale.ROOT);
        boolean pee = PEE.matcher(m).find();
        boolean poop = POOP.matcher(m).find();
        if (pee && !poop) return Need.PEE;
        if (poop && !pee) return Need.POOP;
        return Need.EITHER;
    }

    // ---- state ----

    /** The order for this key, or null. */
    public synchronized Order get(String key) {
        return orders.get(key);
    }

    public synchronized int size() { return orders.size(); }

    /**
     * She told the little to use their diaper (USE_DIAPER, or REMIND_DIAPER). With no order standing a new
     * one starts. With one standing the baseline and the time stay; a different need widens it to EITHER.
     * An order that no longer stands (expired, changed, obeyed) is dropped first and a new one starts.
     */
    public synchronized Told told(String key, Need need, Body b, long now) {
        Order cur = orders.get(key);
        if (cur != null && staleReason(cur, b, now) != null) {
            orders.remove(key);
            cur = null;
        }
        Need n = need == null ? Need.EITHER : need;
        if (cur == null) {
            orders.put(key, new Order(n, b.wetness(), b.fullness(), b.underwearType(), now, now + settings.graceMs(), 0));
            return Told.SET;
        }
        if (cur.need() != n && cur.need() != Need.EITHER) {
            orders.put(key, new Order(Need.EITHER, cur.baseWet(), cur.baseFull(), cur.baseType(), cur.setAtMs(), cur.judgeAtMs(), cur.scolds()));
            return Told.WIDENED;
        }
        return Told.KEPT;
    }

    /** Ends an order without judging. Returns true when there was one. */
    public synchronized boolean clear(String key) {
        return orders.remove(key) != null;
    }

    /** Ends every order of this Nanny (she despawned or was deleted). */
    public synchronized void forgetNanny(String nannyId) {
        orders.keySet().removeIf(k -> k.startsWith(nannyId + ":"));
    }

    /** Ends every order of this little, for any Nanny. Returns how many. */
    public synchronized int clearLittle(String littleId) {
        int before = orders.size();
        orders.keySet().removeIf(k -> k.endsWith(":" + littleId));
        return before - orders.size();
    }

    /** The reason the order no longer applies (expired, no diaper, changed, obeyed), or null when it still stands. */
    private ClearReason staleReason(Order o, Body b, long now) {
        if (now - o.setAtMs() >= settings.maxAgeMs()) return ClearReason.EXPIRED;
        if (b.underwearType() < 1 || b.underwearType() != o.baseType()) return ClearReason.NO_DIAPER;
        if (b.wetness() < o.baseWet() || b.fullness() < o.baseFull()) return ClearReason.CHANGED;
        if (obeyed(o, b)) return ClearReason.OBEYED;
        return null;
    }

    private static boolean obeyed(Order o, Body b) {
        boolean wet = b.wetness() > o.baseWet();
        boolean mess = b.fullness() > o.baseFull();
        switch (o.need()) {
            case PEE:  return wet;
            case POOP: return mess;
            default:   return wet || mess;
        }
    }

    /** Whether obeying was possible: the matching level is high enough to go on purpose, and the diaper can still show it. */
    static boolean couldObey(Order o, Body b) {
        boolean pee = b.bladder() > CAN_GO_ABOVE && o.baseWet() < LIMIT;
        boolean poop = b.bowels() > CAN_GO_ABOVE && o.baseFull() < LIMIT;
        switch (o.need()) {
            case PEE:  return pee;
            case POOP: return poop;
            default:   return pee || poop;
        }
    }

    /**
     * The little had an accident (any cause). {@code bladder} says which kind it was. The matching order
     * is obeyed whatever the numbers show; an accident of the other kind leaves a PEE or POOP order standing
     * (unless the numbers show it was obeyed or the order no longer applies).
     */
    public synchronized Result onAccident(String key, boolean bladder, Body b, long now) {
        Order o = orders.get(key);
        if (o == null) return NONE;
        boolean kindMatches = o.need() == Need.EITHER || (bladder ? o.need() == Need.PEE : o.need() == Need.POOP);
        ClearReason why = staleReason(o, b, now);
        if (why == null && kindMatches) why = ClearReason.OBEYED;
        if (why == null) return new Result(Outcome.STANDS, null, o.need(), 0, o.scolds());
        orders.remove(key);
        return new Result(Outcome.CLEARED, why, o.need(), (now - o.setAtMs()) / 60_000L, o.scolds());
    }

    /**
     * Looks at an order. {@code realLook} is true only at a diaper check she really performed (not busy,
     * not carrying, not changing them); only then can the result be SCOLD.
     */
    public synchronized Result evaluate(String key, Body b, boolean realLook, long now) {
        Order o = orders.get(key);
        if (o == null) return NONE;
        ClearReason why = staleReason(o, b, now);
        if (why != null) {
            orders.remove(key);
            return new Result(Outcome.CLEARED, why, o.need(), (now - o.setAtMs()) / 60_000L, o.scolds());
        }
        Result stands = new Result(Outcome.STANDS, null, o.need(), 0, o.scolds());
        if (!realLook || now < o.judgeAtMs()) return stands;
        if (!couldObey(o, b)) return stands;
        int scolds = o.scolds() + 1;
        long minutes = (now - o.setAtMs()) / 60_000L;
        if (scolds >= Math.max(1, settings.maxScolds())) {
            orders.remove(key);
            return new Result(Outcome.SCOLD, ClearReason.SCOLDED_OUT, o.need(), minutes, scolds);
        }
        orders.put(key, new Order(o.need(), o.baseWet(), o.baseFull(), o.baseType(), o.setAtMs(), now + settings.repeatMs(), scolds));
        return new Result(Outcome.SCOLD, null, o.need(), minutes, scolds);
    }

    // ---- words for the model ----

    private static String needWords(Need n) {
        switch (n) {
            case PEE:  return "needed to pee";
            case POOP: return "needed to poop";
            default:   return "needed the potty";
        }
    }

    /** The facts the model gets for the scolding line; code words the decision, the model only says it. */
    public static String facts(Need need, long minutesAgo) {
        String ago = minutesAgo <= 0 ? "a short while ago" : minutesAgo == 1 ? "1 minute ago" : minutesAgo + " minutes ago";
        return " [Facts: " + ago + " they said they " + needWords(need == null ? Need.EITHER : need)
                + ", and you told them to use their diaper instead. You have just checked it: it is no "
                + (need == Need.POOP ? "messier" : need == Need.PEE ? "wetter" : "wetter or messier")
                + ", so they are holding it against your word. Scold them only for not listening to you."
                + " Never blame them for wetting or messing.]";
    }

    /** The phrase for the score reasons when this costs points. */
    public static final String SCORE_REASON = "held it after you told them to use their diaper";
}
