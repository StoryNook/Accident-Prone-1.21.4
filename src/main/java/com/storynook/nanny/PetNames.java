package com.storynook.nanny;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.regex.Pattern;

/**
 * Per-player "pet names" — the words the Nanny is allowed to call a little
 * ("boy", "girl", "pup", "kitten", "fox", ...).
 *
 * <p>Pure logic, no Bukkit imports: the strings end up inside an AI system
 * prompt, so {@link #parse} strips everything that is not a plain word
 * character before anything is stored or sent to the model.
 */
public final class PetNames {

    /** Most names one player may keep. */
    public static final int MAX_NAMES = 5;
    /** Longest a single name may be. */
    public static final int MAX_LENGTH = 20;

    /** Anything that is not a letter, digit, space, apostrophe or hyphen. */
    private static final Pattern DISALLOWED = Pattern.compile("[^\\p{L}\\p{N} '\\-]");
    private static final Pattern SPACE_RUN = Pattern.compile(" +");

    private PetNames() {
    }

    /**
     * Cleans a raw comma-separated list of names into at most {@link #MAX_NAMES}
     * distinct, prompt-safe names. Null or blank input gives an empty list.
     */
    public static List<String> parse(String raw) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        for (String part : raw.split(",")) {
            String cleaned = DISALLOWED.matcher(part).replaceAll("");
            cleaned = SPACE_RUN.matcher(cleaned).replaceAll(" ");
            cleaned = cleaned.trim();
            if (cleaned.length() > MAX_LENGTH) {
                cleaned = cleaned.substring(0, MAX_LENGTH).trim();
            }
            if (cleaned.isEmpty()) continue;
            boolean dupe = false;
            for (String existing : out) {
                if (existing.equalsIgnoreCase(cleaned)) {
                    dupe = true;
                    break;
                }
            }
            if (dupe) continue;
            out.add(cleaned);
            if (out.size() >= MAX_NAMES) break;
        }
        return out;
    }

    /** The stored form: names joined with ", ". */
    public static String store(List<String> names) {
        if (names == null || names.isEmpty()) return "";
        return String.join(", ", names);
    }

    /** A random name from the list, or {@code fallback} when there is none. */
    public static String pick(List<String> names, Random random, String fallback) {
        if (names == null || names.isEmpty()) return fallback;
        if (random == null) return names.get(0);
        return names.get(random.nextInt(names.size()));
    }

    /**
     * The sentence added to the AI system prompt telling the model which pet
     * names to use, or that it must not guess "boy"/"girl" at all.
     */
    public static String promptLine(List<String> names) {
        if (names == null || names.isEmpty()) {
            return "You do not know whether they are a boy or a girl. Never call them \"boy\" "
                    + "or \"girl\" (no \"good boy\", \"good girl\"); use their name or neutral "
                    + "words such as \"little one\".";
        }
        StringBuilder quoted = new StringBuilder();
        for (int i = 0; i < names.size(); i++) {
            if (i > 0) quoted.append(", ");
            quoted.append('"').append(names.get(i)).append('"');
        }
        String first = root(names.get(0));
        // Only forms of the words they chose are offered. (An example with someone else's pet name here
        // was copied by the model: a player who never chose "fox" was called "little kit".)
        StringBuilder close = new StringBuilder();
        for (String form : forms(names)) {
            boolean chosen = false;
            for (String n : names) if (root(n).equalsIgnoreCase(form)) chosen = true;
            if (chosen) continue;
            if (close.length() > 0) close.append(", ");
            close.append('"').append(form).append('"');
        }
        return "They have chosen what they like to be called: " + quoted
                + ". Use these words, varied the way a fond carer would with close forms of the same words"
                + (close.length() > 0 ? " (such as " + close + ")" : "")
                + ", on their own or in praise (for example \"good " + first
                + "\"). Never call them a pet name or an animal name they did not choose. Do not put "
                + "one in every message, and do not repeat the same form each time. Do not use "
                + "\"boy\" or \"girl\" unless it is one of these words.";
    }

    /** A stored name without a leading "good ", so "good boy" and "boy" mean the same word. */
    public static String root(String name) {
        if (name == null) return "";
        String n = name.trim();
        if (n.length() > 5 && n.regionMatches(true, 0, "good ", 0, 5)) n = n.substring(5).trim();
        return n;
    }

    /** Fond forms of common pet names. Never adds "boy" or "girl" to a name that lacks it. */
    private static final java.util.Map<String, List<String>> FORMS = java.util.Map.ofEntries(
            java.util.Map.entry("hun", List.of("hun", "hunny", "honey")),
            java.util.Map.entry("hunny", List.of("hunny", "hun", "honey")),
            java.util.Map.entry("honey", List.of("honey", "hun", "hunny")),
            java.util.Map.entry("baby", List.of("baby", "babe", "sweet baby")),
            java.util.Map.entry("boy", List.of("boy", "sweet boy", "my boy")),
            java.util.Map.entry("girl", List.of("girl", "sweet girl", "my girl")),
            java.util.Map.entry("fox", List.of("fox", "foxy", "little kit", "little fox")),
            java.util.Map.entry("pup", List.of("pup", "puppy", "pupper")),
            java.util.Map.entry("puppy", List.of("puppy", "pup", "pupper")),
            java.util.Map.entry("kitten", List.of("kitten", "kitty", "little kitten")),
            java.util.Map.entry("kitty", List.of("kitty", "kitten")),
            java.util.Map.entry("cat", List.of("kitty", "kitten")),
            java.util.Map.entry("bun", List.of("bun", "bunny", "little bun")),
            java.util.Map.entry("bunny", List.of("bunny", "bun")),
            java.util.Map.entry("bear", List.of("bear", "little bear", "cub")),
            java.util.Map.entry("cub", List.of("cub", "little cub")),
            java.util.Map.entry("wolf", List.of("wolf", "little wolf", "pup")),
            java.util.Map.entry("dragon", List.of("dragon", "little dragon", "hatchling")),
            java.util.Map.entry("deer", List.of("deer", "little fawn", "fawn")),
            java.util.Map.entry("sweetie", List.of("sweetie", "sweetheart", "sweet pea")),
            java.util.Map.entry("princess", List.of("princess", "little princess")),
            java.util.Map.entry("prince", List.of("prince", "little prince")));

    /** Every form she may use for these names: each name's root plus its fond forms. */
    public static List<String> forms(List<String> names) {
        List<String> out = new ArrayList<>();
        if (names == null) return out;
        for (String name : names) {
            String r = root(name);
            if (r.isEmpty()) continue;
            List<String> known = FORMS.get(r.toLowerCase(java.util.Locale.ROOT));
            if (known == null) known = List.of(r);
            for (String f : known) if (!out.contains(f)) out.add(f);
        }
        return out;
    }

    /** Like {@link #pick}, but from all the fond forms of the names, so her lines vary. */
    public static String pickVaried(List<String> names, Random random, String fallback) {
        return pick(forms(names), random, fallback);
    }
}