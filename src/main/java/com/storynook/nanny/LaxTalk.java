package com.storynook.nanny;

import java.util.Locale;
import java.util.regex.Pattern;

import com.storynook.nanny.NannyData.MoodTier;

/**
 * When and whether she talks about a laxative she gave (pure Java, unit tested). The decision is
 * made here, in code, for every chat tier: the AI tier gets a short prompt section only when this
 * says so, the written tier says a line of its own.
 *
 * <p>A secret dose before it works: a Sweet or Caring Nanny tells the little; a Strict or Warden
 * Nanny keeps quiet until they ask or until it works.
 */
public final class LaxTalk {

    private LaxTalk() {}

    public enum State {
        /** No dose of hers is known. */
        NONE,
        /** Given, not working yet (the delay has not run out). */
        PENDING,
        /** Working now. */
        WORKING,
        /** Just ended. */
        ENDED
    }

    private static final Pattern ASKS = Pattern.compile(
            "\\b(tummy|tummies|belly|stomach|cramps?|cramping|poop\\w*|poo|laxatives?|what did you (give|put|feed)|"
          + "what was (that|in)|did you (give|put)|something in (my|the) (food|drink|water)|gurgl\\w*|rumbl\\w*)\\b");

    private static final String[] EVENTS = {"accident_reaction", "keyword_messy", "changed_", "toilet_", "potty_"};

    /** Her state from what she recorded and what the player's stats really show. */
    public static State stateOf(LaxRecord rec, long now, int delayUnits, int durationUnits) {
        if (rec == null) return State.NONE;
        boolean running = delayUnits > 0 || durationUnits > 0;
        if (rec.active()) {
            if (running) return delayUnits > 0 ? State.PENDING : State.WORKING;
            return State.ENDED;   // she believes it runs, but it is gone
        }
        return rec.justEnded(now) ? State.ENDED : State.NONE;
    }

    /** The little's own words about their tummy, the laxative or what they were given. */
    public static boolean asks(String message) {
        return message != null && ASKS.matcher(message.toLowerCase(Locale.ROOT).replace('’', '\'')).find();
    }

    /** An event of hers that makes it natural to bring the laxative up: an accident, a change, a toilet or potty moment. */
    public static boolean eventCue(String category) {
        return PromptPlan.startsWithAny(category, EVENTS);
    }

    /** Whether her mood lets her say anything about it now. */
    public static boolean mayMention(MoodTier tier, State state, boolean asked) {
        if (state == null || state == State.NONE) return false;
        if (state != State.PENDING) return true;
        boolean harsh = tier == MoodTier.STRICT || tier == MoodTier.WARDEN;
        return !harsh || asked;
    }

    /** True when she should talk about it in this reply (a cue, and her mood allows it). */
    public static boolean speak(MoodTier tier, State state, boolean asked, String eventCategory, boolean pottyRequest) {
        if (!asked && !eventCue(eventCategory) && !pottyRequest) return false;
        return mayMention(tier, state, asked);
    }

    /** The written-line category for a state. */
    public static String category(State state) {
        switch (state) {
            case PENDING: return "lax_pending";
            case WORKING: return "lax_working";
            case ENDED:   return "lax_ended";
            default:      return null;
        }
    }
}
