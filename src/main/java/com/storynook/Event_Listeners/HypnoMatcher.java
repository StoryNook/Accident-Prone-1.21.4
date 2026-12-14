package com.storynook.Event_Listeners;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Decides whether a chat message contains a hypnosis trigger.
 *
 * <ul>
 *   <li>A trigger may list alternatives with {@code /}: {@code owo/uwu/:3} fires on any one.</li>
 *   <li>Whole-word matching: {@code pee} does not fire inside {@code speed}. Multi-word
 *       triggers must appear as consecutive words.</li>
 *   <li>Cute spellings: a trigger also fires on stretched letters ({@code pleeease}),
 *       stutters ({@code p-please}) and r/l written as w ({@code pwease}). The r/l to w
 *       swap only goes from trigger to message, so {@code wet} never fires on {@code let}.</li>
 * </ul>
 * Pure Java so it can be unit tested without a server.
 */
public final class HypnoMatcher {

    private HypnoMatcher() {}

    public static boolean matches(String message, String trigger, boolean wholeWords, boolean cuteSpellings) {
        if (message == null || trigger == null) return false;
        String msg = message.toLowerCase(Locale.ROOT).trim();
        if (msg.isEmpty()) return false;
        List<String> msgTokens = null;
        for (String raw : trigger.toLowerCase(Locale.ROOT).split("/")) {
            String alt = raw.trim();
            if (alt.isEmpty()) continue;
            if (!hasLetterOrDigit(alt)) {
                // Emoticons such as ":3" have no word to tokenise: plain substring.
                if (msg.contains(alt)) return true;
                continue;
            }
            if (!wholeWords) {
                if (msg.contains(alt)) return true;
                if (!cuteSpellings) continue;
            }
            List<String> trigTokens = tokens(alt);
            if (trigTokens.isEmpty()) continue;
            if (msgTokens == null) msgTokens = tokens(msg);
            if (containsSequence(msgTokens, trigTokens, cuteSpellings)) return true;
        }
        return false;
    }

    /** True when a message word is the trigger word, or a cute spelling of it. */
    static boolean cuteEquals(String messageToken, String triggerToken) {
        if (messageToken == null || triggerToken == null) return false;
        String m = collapseRuns(clean(stripStutter(messageToken.toLowerCase(Locale.ROOT))));
        String t = collapseRuns(clean(triggerToken.toLowerCase(Locale.ROOT)));
        if (m.isEmpty() || m.length() != t.length()) return false;
        for (int i = 0; i < t.length(); i++) {
            char mc = m.charAt(i);
            char tc = t.charAt(i);
            if (mc == tc) continue;
            if (mc == 'w' && (tc == 'r' || tc == 'l')) continue;
            return false;
        }
        return true;
    }

    private static boolean containsSequence(List<String> msg, List<String> trig, boolean cute) {
        for (int start = 0; start + trig.size() <= msg.size(); start++) {
            boolean all = true;
            for (int i = 0; i < trig.size() && all; i++) {
                all = tokenEquals(msg.get(start + i), trig.get(i), cute);
            }
            if (all) return true;
        }
        return false;
    }

    private static boolean tokenEquals(String messageToken, String triggerToken, boolean cute) {
        if (clean(messageToken).equals(clean(triggerToken))) return true;
        return cute && cuteEquals(messageToken, triggerToken);
    }

    /** Words: runs of letters, digits, apostrophes and hyphens; everything else separates. */
    private static List<String> tokens(String text) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i <= text.length(); i++) {
            char c = i < text.length() ? text.charAt(i) : ' ';
            if (Character.isLetterOrDigit(c) || c == '\'' || c == '-') {
                cur.append(c);
            } else if (cur.length() > 0) {
                String token = trimJoiners(cur.toString());
                if (!token.isEmpty()) out.add(token);
                cur.setLength(0);
            }
        }
        return out;
    }

    private static String trimJoiners(String s) {
        int a = 0;
        int b = s.length();
        while (a < b && (s.charAt(a) == '-' || s.charAt(a) == '\'')) a++;
        while (b > a && (s.charAt(b - 1) == '-' || s.charAt(b - 1) == '\'')) b--;
        return s.substring(a, b);
    }

    /** "p-please" and "p-p-please" become "please". */
    private static String stripStutter(String s) {
        while (s.length() >= 3 && s.charAt(1) == '-' && s.charAt(0) == s.charAt(2)) {
            s = s.substring(2);
        }
        return s;
    }

    private static String clean(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\'' && c != '-') b.append(c);
        }
        return b.toString();
    }

    private static String collapseRuns(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (b.length() == 0 || b.charAt(b.length() - 1) != c) b.append(c);
        }
        return b.toString();
    }

    private static boolean hasLetterOrDigit(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isLetterOrDigit(s.charAt(i))) return true;
        }
        return false;
    }
}
