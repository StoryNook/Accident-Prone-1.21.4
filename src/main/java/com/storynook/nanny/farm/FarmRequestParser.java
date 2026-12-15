package com.storynook.nanny.farm;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Pure knowledge: recognises a chat message that asks the Nanny about the auto
 * farms in her home ("run the wheat farm", "keep the pumpkin farm going",
 * "stop running the wheat farm", "what farms do you know?"). No Bukkit imports
 * so it is unit-testable directly.
 */
public final class FarmRequestParser {

    private FarmRequestParser() {}

    /** What the message is asking for. */
    public enum Kind { RUN, KEEP, STOP, LIST }

    /**
     * A parsed request. {@code produce} is the upper-case item name the farm is
     * for, or null for "the farm" / any farm.
     */
    public record Request(Kind kind, String produce) {}

    /** The word that says a farm is being talked about. */
    private static final Pattern FARM_WORD = Pattern.compile("\\bfarms?\\b");

    /** "harvest" on its own is enough to know a farm is meant. */
    private static final Pattern HARVEST = Pattern.compile("\\bharvest\\b");

    /** "what farms do you know?", "which farm is that?" */
    private static final Pattern LIST = Pattern.compile(
            "\\b(what|which)\\b[^.?!]{0,20}\\bfarms?\\b");

    /** "what farms do you know?" said the other way round. */
    private static final Pattern LIST_KNOW = Pattern.compile(
            "\\bfarms?\\b[^.?!]{0,20}\\b(do you know|you know)\\b");

    /** "stop running the wheat farm", "forget the farms". */
    private static final Pattern STOP = Pattern.compile(
            "\\b(stop|leave|forget|don't run|do not run)\\b[^.?!]{0,30}\\bfarms?\\b");

    /** "keep the pumpkin farm going", "look after the farms". */
    private static final Pattern KEEP = Pattern.compile(
            "\\b(keep|look after|tend|mind|take care of)\\b[^.?!]{0,30}\\bfarms?\\b");

    /** "the farms going" said with "keep" somewhere in the message. */
    private static final Pattern KEEP_GOING = Pattern.compile(
            "\\bfarms?\\b[^.?!]{0,20}\\b(going|running)\\b");

    /** The word that says she should keep looking after them. */
    private static final Pattern KEEP_WORD = Pattern.compile("\\bkeep\\b");

    /** The verbs that say she should run one now. */
    private static final Pattern RUN = Pattern.compile(
            "\\b(run|use|start|work|do|harvest)\\b");

    /**
     * Everyday words for a farm's produce, mapped to the item they mean; only
     * used when that item is one she knows about.
     */
    private static final Map<String, String> ALIASES = new LinkedHashMap<>();

    static {
        ALIASES.put("cane", "SUGAR_CANE");
        ALIASES.put("sugarcane", "SUGAR_CANE");
        ALIASES.put("melon", "MELON_SLICE");
        ALIASES.put("wart", "NETHER_WART");
        ALIASES.put("potatoes", "POTATO");
        ALIASES.put("carrots", "CARROT");
        ALIASES.put("berries", "SWEET_BERRIES");
        ALIASES.put("seeds", "WHEAT_SEEDS");
    }

    /**
     * Parses a chat message into a request, or null when it is not about the
     * farms (also for a null/blank message).
     */
    public static Request parse(String message, Collection<String> knownProduce) {
        if (message == null || message.isBlank()) return null;
        String msg = message.toLowerCase(Locale.ROOT).replace('\u2019', '\'');

        boolean farmWord = FARM_WORD.matcher(msg).find();
        boolean harvest = HARVEST.matcher(msg).find();
        if (!farmWord && !harvest) return null;

        if (LIST.matcher(msg).find() || LIST_KNOW.matcher(msg).find()) {
            return new Request(Kind.LIST, findProduce(msg, knownProduce));
        }
        if (STOP.matcher(msg).find()) {
            return new Request(Kind.STOP, findProduce(msg, knownProduce));
        }
        if (KEEP.matcher(msg).find()
                || (KEEP_GOING.matcher(msg).find() && KEEP_WORD.matcher(msg).find())) {
            return new Request(Kind.KEEP, findProduce(msg, knownProduce));
        }
        if (RUN.matcher(msg).find()) {
            return new Request(Kind.RUN, findProduce(msg, knownProduce));
        }
        return null;
    }

    /**
     * The known item with the longest matching phrase in the message, or null
     * when no farm produce is named.
     */
    private static String findProduce(String msg, Collection<String> knownProduce) {
        if (knownProduce == null) return null;
        String best = null;
        int bestLen = -1;
        for (String name : knownProduce) {
            if (name == null) continue;
            int len = phraseLength(name.toLowerCase(Locale.ROOT).replace('_', ' '), msg);
            if (len > bestLen) {
                bestLen = len;
                best = name.toUpperCase(Locale.ROOT);
            }
        }
        for (Map.Entry<String, String> alias : ALIASES.entrySet()) {
            if (!contains(knownProduce, alias.getValue())) continue;
            int len = phraseLength(alias.getKey(), msg);
            if (len > bestLen) {
                bestLen = len;
                best = alias.getValue();
            }
        }
        return best;
    }

    /** True when the collection holds the item, ignoring case. */
    private static boolean contains(Collection<String> names, String item) {
        for (String name : names) {
            if (name != null && name.equalsIgnoreCase(item)) return true;
        }
        return false;
    }

    /**
     * The length of the phrase when the message contains it as whole words
     * (optionally plural with s/es), or -1 when it does not.
     */
    private static int phraseLength(String phrase, String msg) {
        Pattern p = Pattern.compile("\\b" + Pattern.quote(phrase) + "(s|es)?\\b");
        return p.matcher(msg).find() ? phrase.length() : -1;
    }
}