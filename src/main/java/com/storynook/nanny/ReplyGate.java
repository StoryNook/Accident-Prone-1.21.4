package com.storynook.nanny;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Decides in code whether a chat message deserves a Nanny reply, before any AI
 * request is queued. Pure Java (no Bukkit) so every branch is unit-testable.
 *
 * <p>She always answers when spoken to by name. Everything else is chance-based
 * and limited by a per-minute budget and a "busy chat" check.
 */
public final class ReplyGate {

    private ReplyGate() {}

    public enum Reason {
        ADDRESSED, FOLLOW_UP, DIRECT_QUESTION, AMBIENT,
        QUIET_GLOBAL, BUSY_CHAT, OVER_BUDGET, NOT_CHOSEN, SOLO, ROOM
    }

    /** Tunable numbers; loaded from config.yml under Nanny.Chat.Reply_Gate. */
    public static final class Settings {
        public final boolean enabled;
        public final double ambientChance;
        public final double visitorChance;
        public final double globalChance;
        public final int busyMessages;
        public final int busyWindowSeconds;
        public final int followUpSeconds;
        public final int maxRepliesPerMinute;
        /** With only one person (owner or little) near her, everything they say is meant for her: she answers. */
        public final boolean soloReply;

        public Settings(boolean enabled, double ambientChance, double visitorChance,
                        double globalChance, int busyMessages, int busyWindowSeconds,
                        int followUpSeconds, int maxRepliesPerMinute) {
            this(enabled, ambientChance, visitorChance, globalChance, busyMessages, busyWindowSeconds,
                    followUpSeconds, maxRepliesPerMinute, true);
        }

        public Settings(boolean enabled, double ambientChance, double visitorChance,
                        double globalChance, int busyMessages, int busyWindowSeconds,
                        int followUpSeconds, int maxRepliesPerMinute, boolean soloReply) {
            this.soloReply = soloReply;
            this.enabled = enabled;
            this.ambientChance = ambientChance;
            this.visitorChance = visitorChance;
            this.globalChance = globalChance;
            this.busyMessages = busyMessages;
            this.busyWindowSeconds = busyWindowSeconds;
            this.followUpSeconds = followUpSeconds;
            this.maxRepliesPerMinute = maxRepliesPerMinute;
        }

        public static Settings defaults() {
            return new Settings(true, 0.25, 0.10, 0.0, 6, 30, 45, 6);
        }
    }

    /** Everything the gate needs to know about one heard message. */
    public static final class Input {
        public final String message;
        public final String nannyName;
        public final boolean ownerOrLittle;
        public final boolean globalChannel;
        public final int heardInBusyWindow;
        public final long msSinceHerLastReplyToSpeaker;
        public final boolean someoneElseSpokeSince;
        public final int herRepliesInLastMinute;
        public final int herPeopleNearby;
        public final double roll;

        public Input(String message, String nannyName, boolean ownerOrLittle,
                     boolean globalChannel, int heardInBusyWindow,
                     long msSinceHerLastReplyToSpeaker, boolean someoneElseSpokeSince,
                     int herRepliesInLastMinute, int herPeopleNearby, double roll) {
            this.message = message;
            this.nannyName = nannyName;
            this.ownerOrLittle = ownerOrLittle;
            this.globalChannel = globalChannel;
            this.heardInBusyWindow = heardInBusyWindow;
            this.msSinceHerLastReplyToSpeaker = msSinceHerLastReplyToSpeaker;
            this.someoneElseSpokeSince = someoneElseSpokeSince;
            this.herRepliesInLastMinute = herRepliesInLastMinute;
            this.herPeopleNearby = herPeopleNearby;
            this.roll = roll;
        }
    }

    public static final class Decision {
        public final boolean reply;
        public final Reason reason;

        public Decision(boolean reply, Reason reason) {
            this.reply = reply;
            this.reason = reason;
        }
    }

    /** Words that always count as addressing her, anywhere in the message. */
    private static final String[] ALWAYS = {"nanny", "nana"};
    /** Titles that count only as the first or the last word (otherwise "I miss my base" would count). */
    private static final String[] EDGE_TITLES = {"miss", "ma'am", "maam", "mommy", "mummy", "mama", "momma"};

    /** Splits into lower-case word tokens (letters, digits, inner apostrophes). */
    private static List<String> tokens(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        StringBuilder cur = new StringBuilder();
        String lower = text.toLowerCase(Locale.ROOT).replace('’', '\'');
        for (int i = 0; i <= lower.length(); i++) {
            char c = i < lower.length() ? lower.charAt(i) : ' ';
            if (Character.isLetterOrDigit(c) || c == '\'') {
                cur.append(c);
            } else if (cur.length() > 0) {
                String t = cur.toString();
                cur.setLength(0);
                int a = 0, b = t.length();
                while (a < b && t.charAt(a) == '\'') a++;
                while (b > a && t.charAt(b - 1) == '\'') b--;
                t = t.substring(a, b);
                if (t.endsWith("'s") && t.length() > 2) t = t.substring(0, t.length() - 2);
                if (!t.isEmpty()) out.add(t);
            }
        }
        return out;
    }

    /**
     * True when the message contains, as whole words and ignoring case, her name
     * (the full name or its first word) or "nanny" or "nana" anywhere, or one of
     * miss, ma'am, maam, mommy, mummy, mama, momma as the first or last word.
     */
    public static boolean isAddressed(String message, String nannyName) {
        if (message == null || message.isEmpty()) return false;
        List<String> words = tokens(message);
        if (words.isEmpty()) return false;
        for (String w : words) {
            for (String t : ALWAYS) if (w.equals(t)) return true;
        }
        String firstWord = words.get(0);
        String lastWord = words.get(words.size() - 1);
        // "mama mia" is the exclamation, not someone calling for her.
        boolean mamaMia = words.size() > 1 && words.get(1).equals("mia")
                && (firstWord.equals("mama") || firstWord.equals("momma"));
        for (String t : EDGE_TITLES) {
            if ((firstWord.equals(t) && !mamaMia) || lastWord.equals(t)) return true;
        }
        List<String> nameWords = tokens(nannyName);
        if (!nameWords.isEmpty()) {
            // The full name always contains its first word, so the first word is enough.
            String first = nameWords.get(0);
            for (String w : words) if (w.equals(first)) return true;
        }
        return false;
    }

    /**
     * The decision for a line said in her private Nanny chat room. The room is a direct conversation
     * between her and her people, so she answers; only the gate switch and the per-minute budget
     * (which protects against spam and cost) still apply.
     */
    public static Decision decideRoom(Input in, Settings s) {
        if (!s.enabled) return new Decision(true, Reason.AMBIENT);
        if (isAddressed(in.message, in.nannyName)) return new Decision(true, Reason.ADDRESSED);
        if (in.herRepliesInLastMinute >= s.maxRepliesPerMinute) {
            return new Decision(false, Reason.OVER_BUDGET);
        }
        return new Decision(true, Reason.ROOM);
    }

    public static Decision decide(Input in, Settings s) {
        if (!s.enabled) return new Decision(true, Reason.AMBIENT);
        if (isAddressed(in.message, in.nannyName)) return new Decision(true, Reason.ADDRESSED);
        if (in.herRepliesInLastMinute >= s.maxRepliesPerMinute) {
            return new Decision(false, Reason.OVER_BUDGET);
        }
        if (in.msSinceHerLastReplyToSpeaker <= s.followUpSeconds * 1000L
                && !in.someoneElseSpokeSince && !in.globalChannel) {
            return new Decision(true, Reason.FOLLOW_UP);
        }
        if (in.ownerOrLittle && !in.globalChannel
                && in.message != null && in.message.indexOf('?') >= 0
                && in.herPeopleNearby <= 1) {
            return new Decision(true, Reason.DIRECT_QUESTION);
        }
        // Alone with one person: a conversation, so what they say is for her (the per-minute
        // budget above still applies). Visitors and busy rooms keep the chance rules below.
        if (s.soloReply && in.ownerOrLittle && !in.globalChannel && in.herPeopleNearby <= 1) {
            return new Decision(true, Reason.SOLO);
        }
        if (in.globalChannel) {
            return in.roll < s.globalChance
                    ? new Decision(true, Reason.AMBIENT)
                    : new Decision(false, Reason.QUIET_GLOBAL);
        }
        if (in.heardInBusyWindow >= s.busyMessages) {
            return new Decision(false, Reason.BUSY_CHAT);
        }
        double chance = in.ownerOrLittle ? s.ambientChance : s.visitorChance;
        return in.roll < chance
                ? new Decision(true, Reason.AMBIENT)
                : new Decision(false, Reason.NOT_CHOSEN);
    }
}
