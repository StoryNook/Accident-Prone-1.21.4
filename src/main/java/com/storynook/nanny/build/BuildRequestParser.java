package com.storynook.nanny.build;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Pure knowledge: recognises a chat message that asks the Nanny to build a farm
 * from a plan ("Nana, build a sugar cane farm here", "stop building", "what
 * farms can you build?", "what do you still need for the farm?"). No Bukkit
 * imports so it is unit-testable directly.
 */
public final class BuildRequestParser {

    private BuildRequestParser() {}

    /** What the message is asking for. */
    public enum Kind { BUILD, STOP, LIST, NEEDS }

    /**
     * A parsed request. {@code blueprintId} is the plan to build, or null when
     * none was named (she will ask which one).
     */
    public record Request(Kind kind, String blueprintId) {}

    /** "what farms can you build?", "which farms could you make?" */
    private static final Pattern LIST = Pattern.compile(
            "\\b(what|which)\\b[^.?!]{0,30}\\b(can you|could you|do you know how to)"
            + "\\s+(build|make)\\b");

    /** "stop building", "cancel the build", "forget the build". */
    private static final Pattern STOP = Pattern.compile(
            "\\b(stop|cancel|forget|leave)\\b[^.?!]{0,20}\\b(building|build|the build)\\b");

    /** "what do you still need for the farm?" */
    private static final Pattern NEEDS = Pattern.compile(
            "\\bwhat\\b[^.?!]{0,25}\\b(need|missing|short of)\\b");

    /** The verbs that say she should build something. */
    private static final Pattern BUILD_VERB = Pattern.compile(
            "\\b(build|make|construct|set up)\\b");

    /** The word that says a farm is being talked about. */
    private static final Pattern FARM_WORD = Pattern.compile("\\bfarm\\b");

    /** The words that say the question is about a build. */
    private static final Pattern BUILD_TOPIC = Pattern.compile(
            "\\b(build|building|farm)\\b");

    /**
     * Parses a chat message into a request, or null when it is not about a
     * build (also for a null/blank message). {@code phrases} maps a lower-case
     * everyday phrase ("sugar cane", "cane", "bamboo") to a plan id.
     */
    public static Request parse(String message, Map<String, String> phrases) {
        if (message == null || message.isBlank()) return null;
        String msg = message.toLowerCase(Locale.ROOT).replace('\u2019', '\'');

        if (LIST.matcher(msg).find()) return new Request(Kind.LIST, null);
        if (STOP.matcher(msg).find()) return new Request(Kind.STOP, null);
        if (NEEDS.matcher(msg).find() && BUILD_TOPIC.matcher(msg).find()) {
            return new Request(Kind.NEEDS, null);
        }
        if (BUILD_VERB.matcher(msg).find() && FARM_WORD.matcher(msg).find()) {
            return new Request(Kind.BUILD, findBlueprint(msg, phrases));
        }
        return null;
    }

    /**
     * The plan whose phrase the message contains as whole words, the longest
     * phrase winning; null when no plan is named.
     */
    private static String findBlueprint(String msg, Map<String, String> phrases) {
        if (phrases == null) return null;
        String best = null;
        int bestLen = -1;
        for (Map.Entry<String, String> e : phrases.entrySet()) {
            String phrase = e.getKey();
            if (phrase == null || e.getValue() == null) continue;
            String p = phrase.toLowerCase(Locale.ROOT).trim();
            if (p.isEmpty()) continue;
            if (p.length() <= bestLen) continue;
            Pattern word = Pattern.compile("\\b" + Pattern.quote(p) + "\\b");
            if (word.matcher(msg).find()) {
                bestLen = p.length();
                best = e.getValue();
            }
        }
        return best;
    }
}