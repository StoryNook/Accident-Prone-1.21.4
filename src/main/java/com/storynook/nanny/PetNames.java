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
        return "They have chosen what they like to be called: " + quoted
                + ". Use these as your pet names for them and in praise (for example \"good "
                + names.get(0) + "\"). Do not use \"boy\" or \"girl\" unless it is one of these words.";
    }
}