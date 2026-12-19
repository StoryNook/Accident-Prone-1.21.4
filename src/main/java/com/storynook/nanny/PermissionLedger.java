package com.storynook.nanny;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * What one Nanny has allowed or forbidden each of her littles, kept in code.
 *
 * <p>The AI model can only PROPOSE a change ({@link #proposeFromModel}); the rules
 * here decide whether it takes effect:
 * <ul>
 *   <li>Going to DENIED is always accepted, from anyone.</li>
 *   <li>The model may only go to ALLOWED when the little actually asked, the
 *       current state is not a locked denial, and {@link #getDenyLockSeconds()}
 *       have passed since the last denial.</li>
 *   <li>Every grant expires ({@link #getGrantSeconds()}); an expired grant reads as UNSET.</li>
 *   <li>A locked denial (owner command, rule or punishment) is lifted only by
 *       the owner or by its own expiry.</li>
 * </ul>
 *
 * <p>No Bukkit imports: unit tested directly. Methods are synchronized so a
 * stray async caller cannot corrupt the maps.
 */
public final class PermissionLedger {

    public enum Subject {
        POTTY, LEAVE_HOME, CHANGE_SELF, REMOVE_CLOTHING;

        /** "potty" / "leave_home" (any case) to a Subject, or null. */
        public static Subject fromWord(String word) {
            if (word == null) return null;
            try {
                return Subject.valueOf(word.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }

        String label() {
            switch (this) {
                case POTTY: return "Potty";
                case LEAVE_HOME: return "Leaving home";
                case CHANGE_SELF: return "Changing themselves";
                case REMOVE_CLOTHING: return "Taking off clothing";
                default: return name();
            }
        }
    }

    public enum State { UNSET, ALLOWED, DENIED }

    public enum Result { ACCEPTED, LOCKED, NOT_ASKED, TOO_SOON_AFTER_DENIAL }

    public static final String BY_NANNY = "nanny";
    public static final String BY_OWNER = "owner";
    public static final String BY_RULE = "rule";

    /** One remembered decision. Immutable. */
    public static final class Entry {
        public final State state;
        public final long setAtMs;
        public final long expiresAtMs; // 0 = never
        public final boolean locked;
        public final String setBy;

        public Entry(State state, long setAtMs, long expiresAtMs, boolean locked, String setBy) {
            this.state = state;
            this.setAtMs = setAtMs;
            this.expiresAtMs = expiresAtMs;
            this.locked = locked;
            this.setBy = setBy == null ? BY_NANNY : setBy;
        }

        boolean expired(long nowMs) {
            return expiresAtMs > 0 && nowMs >= expiresAtMs;
        }
    }

    private final Map<UUID, EnumMap<Subject, Entry>> entries = new HashMap<>();
    private long denyLockSeconds = 120;
    private long grantSeconds = 300;

    public synchronized long getDenyLockSeconds() { return denyLockSeconds; }
    public synchronized void setDenyLockSeconds(long s) { denyLockSeconds = Math.max(0, s); }
    public synchronized long getGrantSeconds() { return grantSeconds; }
    public synchronized void setGrantSeconds(long s) { grantSeconds = Math.max(1, s); }

    // ------------------------------------------------------------------
    // Reading
    // ------------------------------------------------------------------

    /** The live entry after expiry, or null when UNSET. Expired entries are dropped. */
    public synchronized Entry entry(UUID little, Subject s, long nowMs) {
        if (little == null || s == null) return null;
        EnumMap<Subject, Entry> m = entries.get(little);
        if (m == null) return null;
        Entry e = m.get(s);
        if (e == null) return null;
        if (e.expired(nowMs)) {
            m.remove(s);
            if (m.isEmpty()) entries.remove(little);
            return null;
        }
        return e;
    }

    public synchronized State check(UUID little, Subject s, long nowMs) {
        Entry e = entry(little, s, nowMs);
        return e == null ? State.UNSET : e.state;
    }

    // ------------------------------------------------------------------
    // Writing
    // ------------------------------------------------------------------

    /**
     * The model proposes a change. A denial is always accepted; a grant only
     * when the little asked, nothing is locked and the wait after a denial has passed.
     * A rejected proposal changes nothing.
     */
    public synchronized Result proposeFromModel(UUID little, Subject s, boolean allow,
                                                boolean littleAsked, long nowMs) {
        if (!allow) {
            deny(little, s, BY_NANNY, false, 0, nowMs);
            return Result.ACCEPTED;
        }
        Entry cur = entry(little, s, nowMs);
        if (cur != null && cur.state == State.DENIED) {
            if (cur.locked) return Result.LOCKED;
            if (nowMs - cur.setAtMs < denyLockSeconds * 1000L) return Result.TOO_SOON_AFTER_DENIAL;
        }
        if (!littleAsked) return Result.NOT_ASKED;
        put(little, s, new Entry(State.ALLOWED, nowMs, nowMs + grantSeconds * 1000L, false, BY_NANNY));
        return Result.ACCEPTED;
    }

    /**
     * Sets a denial. Always accepted. An existing locked denial is never
     * weakened by an unlocked one (it is kept as it is).
     *
     * @param expiresAtMs 0 = no expiry
     */
    public synchronized void deny(UUID little, Subject s, String setBy, boolean locked,
                                  long expiresAtMs, long nowMs) {
        if (little == null || s == null) return;
        Entry cur = entry(little, s, nowMs);
        if (cur != null && cur.state == State.DENIED && cur.locked && !locked) return;
        put(little, s, new Entry(State.DENIED, nowMs, expiresAtMs, locked, setBy));
    }

    /**
     * The owner allows something. Overrides any denial, locked or not.
     *
     * @param seconds how long the grant holds; 0 or less = the default grant time
     */
    public synchronized void allowByOwner(UUID little, Subject s, long seconds, long nowMs) {
        if (little == null || s == null) return;
        long secs = seconds > 0 ? seconds : grantSeconds;
        put(little, s, new Entry(State.ALLOWED, nowMs, nowMs + secs * 1000L, false, BY_OWNER));
    }

    /**
     * Drops her own denials of this subject that carry one of these marks (for one little, or for
     * all when null). Returns how many went.
     */
    public synchronized int clearDenials(UUID littleOrNull, Subject s, String... marks) {
        int n = 0;
        for (java.util.Iterator<Map.Entry<UUID, EnumMap<Subject, Entry>>> it = entries.entrySet().iterator(); it.hasNext();) {
            Map.Entry<UUID, EnumMap<Subject, Entry>> le = it.next();
            if (littleOrNull != null && !littleOrNull.equals(le.getKey())) continue;
            Entry e = le.getValue().get(s);
            if (e == null || e.state != State.DENIED) continue;
            for (String m : marks) {
                if (m.equals(e.setBy)) { le.getValue().remove(s); n++; break; }
            }
            if (le.getValue().isEmpty()) it.remove();
        }
        return n;
    }

    /** Back to UNSET (e.g. a grant that has been used up). */
    public synchronized void clear(UUID little, Subject s) {
        EnumMap<Subject, Entry> m = entries.get(little);
        if (m == null) return;
        m.remove(s);
        if (m.isEmpty()) entries.remove(little);
    }

    private void put(UUID little, Subject s, Entry e) {
        entries.computeIfAbsent(little, k -> new EnumMap<>(Subject.class)).put(s, e);
    }

    // ------------------------------------------------------------------
    // Prompt text
    // ------------------------------------------------------------------

    /** Plain sentences for the AI prompt, one per non-UNSET entry, in Subject order. */
    public synchronized List<String> describeFor(UUID little, long nowMs) {
        List<String> out = new ArrayList<>();
        if (little == null) return out;
        for (Subject s : Subject.values()) {
            Entry e = entry(little, s, nowMs);
            if (e == null) continue;
            String who = BY_OWNER.equals(e.setBy) ? "your owner" : BY_RULE.equals(e.setBy) ? "a rule" : null;
            if (e.state == State.ALLOWED) {
                String holds = "it holds for another " + span(e.expiresAtMs - nowMs, true) + ".";
                out.add(s.label() + ": " + (who == null ? "you said yes; " : "allowed by " + who + "; ") + holds);
            } else if (e.state == State.DENIED) {
                String ago = span(nowMs - e.setAtMs, false) + " ago";
                if (e.locked) {
                    String until = e.expiresAtMs > 0 ? " until " + span(e.expiresAtMs - nowMs, true) + " from now" : "";
                    out.add(s.label() + ": NO, set by " + (who == null ? "you" : who) + " " + ago
                            + ". It is locked" + until + "; you cannot change this to yes.");
                } else if (nowMs - e.setAtMs < denyLockSeconds * 1000L) {
                    out.add(s.label() + ": you said NO " + ago + ". You cannot change this to yes yet.");
                } else {
                    out.add(s.label() + ": you said NO " + ago + ". If they ask again nicely, you may change your mind.");
                }
            }
        }
        return out;
    }

    /** "40 seconds" / "1 minute" / "3 minutes". Remaining time rounds up, elapsed time rounds down. */
    static String span(long ms, boolean roundUp) {
        if (ms < 0) ms = 0;
        long secs = roundUp ? (ms + 999) / 1000 : ms / 1000;
        if (secs < 60) return secs + (secs == 1 ? " second" : " seconds");
        long mins = roundUp ? (secs + 59) / 60 : secs / 60;
        return mins + (mins == 1 ? " minute" : " minutes");
    }

    // ------------------------------------------------------------------
    // Persistence: flat map of plain strings
    // ------------------------------------------------------------------

    /** Key "uuid:SUBJECT", value "STATE,setAtMs,expiresAtMs,locked,setBy". */
    public synchronized Map<String, String> toMap() {
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<UUID, EnumMap<Subject, Entry>> le : entries.entrySet()) {
            for (Map.Entry<Subject, Entry> se : le.getValue().entrySet()) {
                Entry e = se.getValue();
                out.put(le.getKey() + ":" + se.getKey().name(),
                        e.state.name() + "," + e.setAtMs + "," + e.expiresAtMs + "," + e.locked + "," + e.setBy);
            }
        }
        return out;
    }

    /** Replaces the contents from {@link #toMap()} output. Malformed rows are skipped. */
    public synchronized void fromMap(Map<String, ?> map) {
        entries.clear();
        if (map == null) return;
        for (Map.Entry<String, ?> row : map.entrySet()) {
            try {
                String key = row.getKey();
                int colon = key.lastIndexOf(':');
                if (colon < 0 || row.getValue() == null) continue;
                UUID little = UUID.fromString(key.substring(0, colon));
                Subject s = Subject.valueOf(key.substring(colon + 1));
                String[] p = row.getValue().toString().split(",", 5);
                if (p.length < 5) continue;
                State st = State.valueOf(p[0]);
                if (st == State.UNSET) continue;
                put(little, s, new Entry(st, Long.parseLong(p[1]), Long.parseLong(p[2]),
                        Boolean.parseBoolean(p[3]), p[4]));
            } catch (RuntimeException ignored) {
                // skip a bad row, keep the rest
            }
        }
    }

    // ------------------------------------------------------------------
    // Asking detection (code, not AI)
    // ------------------------------------------------------------------

    private static final Pattern POTTY_WORD = Pattern.compile(
            "\\b(potty|toilet|bathroom|restroom|washroom|loo|pee|poop|poo|wee|tinkle)\\b");
    private static final Pattern GO_WORD = Pattern.compile("\\b(go|use it)\\b");
    /** The place or the act of going there, as opposed to the bodily need ("pee", "poop"). */
    private static final Pattern PLACE_WORD = Pattern.compile(
            "\\b(potty|toilet|bathroom|restroom|washroom|loo)\\b");
    /** A real request: a question, a please, or "let me go/use". */
    private static final Pattern QUESTION_FORM = Pattern.compile(
            "\\b(can|may|could|might) (i|we)\\b|\\blet me (go|use)\\b|\\bplease\\b");
    /** "I need ...": a request only when it names the potty itself, not just the need. */
    private static final Pattern NEED_FORM = Pattern.compile(
            "\\bi (really )?(need|have to|gotta|got to|wanna|want|must)\\b");
    /** Changing themselves: "change myself", "put on a pull-up", "wear underwear", "take off my diaper". */
    private static final Pattern CHANGE_SELF_WORD = Pattern.compile(
            "\\bchange (myself|my (diaper|diapers|underwear|undies|pull ?-?ups?|pullups?|pants))\\b"
            + "|\\b(put on|wear|put) (a |my |the |some )?(pull ?-?ups?|pullups?|underwear|undies|big kid pants)\\b"
            + "|\\btake (off|out) my (diaper|diapers|underwear|undies|pull ?-?ups?|pullups?|pants)\\b"
            + "|\\b(have|get|use) (a |my |some )?(pull ?-?ups?|pullups?|underwear|undies)\\b");
    private static final Pattern PAST_OR_STATEMENT = Pattern.compile(
            "\\bi (just |already )?(used|went|peed|pooped|did(?! (really )?(need|have|want)\\b))\\b");

    /**
     * The subject the little is asking permission for, or null.
     * POTTY when one sentence asks ("can I", "may I", "please", "let me go") and names the
     * toilet or peeing, or says "I need/want" together with the potty itself ("I need the
     * potty"). Only stating the need ("I need to pee") is not asking, and neither is a
     * past-tense report ("I used the potty") or a plain statement ("the potty is over there").
     * Each sentence is judged on its own, so a report in one sentence does not cancel a
     * request in the next ("I did need to pee. Can I use the toilet?" is a request).
     */
    public static Subject askedAbout(String message) {
        if (message == null) return null;
        boolean pottyNamed = false, askedToGo = false;
        // A comma also ends a clause here: "I need to go ptty, may I?" asks in its second half.
        for (String sentence : message.toLowerCase(Locale.ROOT).split("[.!?\\n]+")) {
            String s = sentence.replaceAll("[^a-z' ]", " ").replaceAll("\\s+", " ").trim();
            if (s.isEmpty() || PAST_OR_STATEMENT.matcher(s).find()) continue;
            if (QUESTION_FORM.matcher(s).find() && CHANGE_SELF_WORD.matcher(s).find()) return Subject.CHANGE_SELF;
            boolean place = PLACE_WORD.matcher(s).find() || hasMistypedPottyWord(s);
            boolean anyPotty = place || POTTY_WORD.matcher(s).find();
            boolean question = QUESTION_FORM.matcher(s).find();
            if (question && anyPotty) return Subject.POTTY;
            if (place && NEED_FORM.matcher(s).find()) return Subject.POTTY;
            pottyNamed |= anyPotty;
            askedToGo |= question && GO_WORD.matcher(s).find();
        }
        // "I need to pee. Can I go?": the question does not name it, the sentence before does.
        return pottyNamed && askedToGo ? Subject.POTTY : null;
    }

    /** Long potty words a hurried little is likely to mistype ("ptty", "toliet", "bathrom"). */
    private static final String[] TYPO_WORDS = {"potty", "toilet", "bathroom", "restroom", "washroom"};

    /**
     * True when a word is one of {@link #TYPO_WORDS} with one letter missing, one letter
     * doubled, or two neighbouring letters swapped. A swapped-in different letter is not
     * accepted, so "patty", "putty" and "petty" are not the potty.
     */
    static boolean hasMistypedPottyWord(String cleaned) {
        for (String word : cleaned.split(" ")) {
            if (word.length() < 4) continue;
            for (String target : TYPO_WORDS) if (isSmallTypoOf(word, target)) return true;
        }
        return false;
    }

    private static boolean isSmallTypoOf(String word, String target) {
        int d = word.length() - target.length();
        if (d == -1 || d == 1) {
            // one letter missing (d == -1) or one extra: the extra must repeat its neighbour
            String shorter = d < 0 ? word : target, longer = d < 0 ? target : word;
            for (int i = 0; i < longer.length(); i++) {
                if (!(longer.substring(0, i) + longer.substring(i + 1)).equals(shorter)) continue;
                if (d < 0) return true;
                boolean doubled = (i > 0 && longer.charAt(i) == longer.charAt(i - 1))
                        || (i + 1 < longer.length() && longer.charAt(i) == longer.charAt(i + 1));
                if (doubled) return true;
            }
            return false;
        }
        if (d != 0 || word.equals(target)) return false;
        for (int i = 0; i + 1 < word.length(); i++) {
            if (word.charAt(i) == target.charAt(i)) continue;
            return word.charAt(i) == target.charAt(i + 1) && word.charAt(i + 1) == target.charAt(i)
                    && word.substring(i + 2).equals(target.substring(i + 2));
        }
        return false;
    }

    private static final Pattern REPLY_REFUSES = Pattern.compile(
            "\\b(no|not|cannot|can't|cant|won't|wont|don't|dont|wait|later|hold it|diaper|diapers|pull up|pullup"
            + "|ask|first|until|must|stay)\\b");
    private static final Pattern REPLY_ALLOWS = Pattern.compile(
            "\\b(you may|you can|go ahead|go on|of course|yes|sure|certainly|alright|all right|okay|ok|off you go|permission granted)\\b");

    /**
     * True when the Nanny's spoken reply plainly allows what was asked ("Of course. You may
     * use the potty.") and holds no word of refusal. Used when the model said yes in words
     * but left out its PERMIT tag, so that what she said and what the ledger holds agree.
     * Anything unclear is not a yes.
     */
    public static boolean replyPlainlyAllows(String reply) {
        if (reply == null) return false;
        String m = reply.toLowerCase(Locale.ROOT).replaceAll("\u00a7.", " ")
                .replaceAll("[^a-z' ]", " ").replaceAll("\\s+", " ").trim();
        if (m.isEmpty() || REPLY_REFUSES.matcher(m).find()) return false;
        return REPLY_ALLOWS.matcher(m).find();
    }

    // ------------------------------------------------------------------
    // Player text: tag stripping
    // ------------------------------------------------------------------

    private static final Pattern ANGLE_TAG = Pattern.compile("<[^<>]{0,80}>");
    private static final Pattern BRACKET_TAG = Pattern.compile(
            "(?i)\\[\\s*(permit|score|punish|reward|skip)\\b[^\\[\\]]{0,80}\\]");

    /**
     * Removes anything shaped like a model tag ({@code <PERMIT:potty:yes>},
     * {@code <SCORE:+8>}, {@code [PERMIT potty yes]}, {@code <SKIP>}) from a
     * player's message before it goes into the AI prompt or history, so a player
     * cannot plant a tag for the model to copy.
     */
    public static String stripTagsFromPlayerText(String text) {
        if (text == null) return null;
        String out = text;
        // Repeat so nested tricks like "<<SCORE:+8>SCORE:+8>" cannot reassemble a tag.
        for (int i = 0; i < 5; i++) {
            String next = BRACKET_TAG.matcher(ANGLE_TAG.matcher(out).replaceAll(" ")).replaceAll(" ");
            if (next.equals(out)) break;
            out = next;
        }
        return out.replaceAll("\\s+", " ").trim();
    }
}
