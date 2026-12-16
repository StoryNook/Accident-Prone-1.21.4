package com.storynook.nanny.mining;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which ores she points out, and understanding a player who says so in chat
 * ("I'm only looking for diamonds", "I'm not after coal"). Pure, no Bukkit, unit tested.
 * The setting is stored as the set of kinds she does NOT point out, so new kinds start switched on.
 */
public final class OrePreference {
    private OrePreference() {}

    /** Every kind she knows, rarest first. The names are also the item shown in her menu. */
    public static final List<String> KINDS = List.of("ANCIENT_DEBRIS", "DIAMOND_ORE", "EMERALD_ORE", "GOLD_ORE",
            "LAPIS_ORE", "REDSTONE_ORE", "IRON_ORE", "NETHER_GOLD_ORE", "COPPER_ORE", "COAL_ORE", "NETHER_QUARTZ_ORE");

    public enum Kind { ONLY, MUTE, ADD, ALL, NONE, LIST }

    public record Request(Kind kind, Set<String> ores) {}

    private static final Pattern ORE_WORD = Pattern.compile(
            "\\b(ancient debris|netherite|debris|diamonds?|emeralds?|nether gold|gold|lapis|redstone|iron|copper|coal|quartz)\\b");
    private static final Pattern LIST = Pattern.compile(
            "\\b(what|which)\\b[^.?!]{0,30}\\b(looking for|calling out|pointing out|watching for|look for|call out|point out)\\b");
    private static final Pattern SAY = Pattern.compile(
            "\\b(calling out|pointing out|call out|point out|telling me about|tell me about|mentioning|mention|showing me|show me"
            + "|looking for|look for|watching for|watch for)\\b");
    private static final Pattern STOP = Pattern.compile("\\b(stop|don'?t|do not|no more|quit|never)\\b");
    private static final Pattern EVERY = Pattern.compile("\\b(everything|every ore|all ores?|all the ores?|all of (it|them)|any ore|anything|ores?)\\b");
    private static final Pattern ONLY = Pattern.compile("\\b(only|just)\\b");
    private static final Pattern MUTE = Pattern.compile(
            "\\b(not after|not looking for|not interested in|not hunting|not mining"
            + "|(don'?t|do not) (want|need|care about|call out|point out|tell me about|mention|show me|bother with|look for)"
            + "|stop (calling out|pointing out|telling me about|mentioning|showing me|looking for)"
            + "|ignore|skip|avoiding|avoid|no more)\\b");
    private static final Pattern ADD = Pattern.compile(
            "\\b(looking for|look for|i'?m after|i am after|call out|point out|tell me about|watch for|i want|i need"
            + "|hunting for|mining for|mention|show me)\\b");
    /** Where a "but not ..." part starts inside an "only ..." sentence. */
    private static final Pattern NEGATION = Pattern.compile("\\b(not|no|without|except)\\b|n't\\b");

    private static Set<String> kindsOf(String word) {
        Set<String> out = new LinkedHashSet<>();
        switch (word) {
            case "ancient debris": case "netherite": case "debris": out.add("ANCIENT_DEBRIS"); break;
            case "diamond": case "diamonds": out.add("DIAMOND_ORE"); break;
            case "emerald": case "emeralds": out.add("EMERALD_ORE"); break;
            case "nether gold": out.add("NETHER_GOLD_ORE"); break;
            case "gold": out.add("GOLD_ORE"); out.add("NETHER_GOLD_ORE"); break;
            case "lapis": out.add("LAPIS_ORE"); break;
            case "redstone": out.add("REDSTONE_ORE"); break;
            case "iron": out.add("IRON_ORE"); break;
            case "copper": out.add("COPPER_ORE"); break;
            case "coal": out.add("COAL_ORE"); break;
            case "quartz": out.add("NETHER_QUARTZ_ORE"); break;
            default: break;
        }
        return out;
    }

    /** What the player asked about the ore call-outs, or null when the message is about something else. */
    public static Request parse(String message) {
        if (message == null || message.isBlank()) return null;
        String m = message.toLowerCase(Locale.ROOT).replace('’', '\'');
        if (LIST.matcher(m).find() && (m.contains("ore") || m.contains("mining") || m.contains("you"))
                && m.contains("ore")) {
            return new Request(Kind.LIST, Set.of());
        }
        Set<String> ores = new LinkedHashSet<>();
        Set<String> afterNot = new LinkedHashSet<>();
        Matcher only = ONLY.matcher(m);
        int onlyAt = only.find() ? only.start() : -1;
        int notAt = -1;
        if (onlyAt >= 0) {
            Matcher neg = NEGATION.matcher(m);
            if (neg.find(onlyAt)) notAt = neg.start();
        }
        Matcher w = ORE_WORD.matcher(m);
        while (w.find()) {
            Set<String> k = kindsOf(w.group(1));
            if (notAt >= 0 && w.start() > notAt) afterNot.addAll(k); else ores.addAll(k);
        }
        if (ores.isEmpty() && afterNot.isEmpty()) {
            if (!SAY.matcher(m).find() || !EVERY.matcher(m).find()) return null;
            if (!m.contains("ore") && !m.contains("everything")) return null;
            return new Request(STOP.matcher(m).find() ? Kind.NONE : Kind.ALL, Set.of());
        }
        if (onlyAt >= 0 && !ores.isEmpty()) return new Request(Kind.ONLY, ores);
        ores.addAll(afterNot);
        if (MUTE.matcher(m).find()) return new Request(Kind.MUTE, ores);
        if (ADD.matcher(m).find()) return new Request(Kind.ADD, ores);
        return null;
    }

    /**
     * Changes the muted set as asked and returns what she says, or null when the request changed
     * nothing and needs no answer (so ordinary chat such as "I need iron" is left to her normal reply).
     */
    public static String apply(Set<String> muted, Request req) {
        if (req == null) return null;
        switch (req.kind()) {
            case LIST:
                return listSentence(muted);
            case ALL:
                muted.clear();
                return "All right, I'll point out every ore I see.";
            case NONE:
                muted.addAll(KINDS);
                return "All right, I won't point out any ore.";
            case ONLY:
                muted.clear();
                for (String k : KINDS) if (!req.ores().contains(k)) muted.add(k);
                return "All right, I'll only point out " + names(req.ores()) + ".";
            case MUTE: {
                muted.addAll(req.ores());
                String s = "All right, I won't point out " + names(req.ores()) + ".";
                return muted.containsAll(KINDS) ? s + " That leaves nothing for me to look for." : s;
            }
            case ADD: {
                boolean changed = muted.removeAll(req.ores());
                return changed ? "All right, I'll point out " + names(req.ores()) + " too." : null;
            }
            default:
                return null;
        }
    }

    public static String listSentence(Set<String> muted) {
        List<String> on = new ArrayList<>();
        for (String k : KINDS) if (!muted.contains(k)) on.add(k);
        if (on.size() == KINDS.size()) return "I'm pointing out every ore I see.";
        if (on.isEmpty()) return "I'm not pointing out any ore right now.";
        return "I'm pointing out " + names(on) + ".";
    }

    /** "diamonds", "gold", "ancient debris"... */
    public static String shortName(String kind) {
        switch (kind) {
            case "DIAMOND_ORE": return "diamonds";
            case "EMERALD_ORE": return "emeralds";
            case "NETHER_QUARTZ_ORE": return "quartz";
            case "ANCIENT_DEBRIS": return "ancient debris";
            default: return kind.toLowerCase(Locale.ROOT).replace("_ore", "").replace('_', ' ');
        }
    }

    /** "diamonds, gold and iron". Nether gold is not named separately when gold is in the list. */
    public static String names(java.util.Collection<String> kinds) {
        List<String> out = new ArrayList<>();
        for (String k : KINDS) {
            if (!kinds.contains(k)) continue;
            if (k.equals("NETHER_GOLD_ORE") && kinds.contains("GOLD_ORE")) continue;
            out.add(shortName(k));
        }
        if (out.isEmpty()) return "nothing";
        if (out.size() == 1) return out.get(0);
        return String.join(", ", out.subList(0, out.size() - 1)) + " and " + out.get(out.size() - 1);
    }
}
