package com.storynook.nanny;

import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How a Nanny speaks of herself. Her written lines say "Nanny" ("Tell Nanny what's wrong"); about
 * half the time that becomes her own name ("Tell Waterford what's wrong"), so she feels like this
 * little's own carer and not any Nanny. Pure Java, no Bukkit.
 */
public final class SelfName {

    private SelfName() {}

    /** How often a line that says "Nanny" uses her name instead. */
    public static final double NAME_CHANCE = 0.5;

    /** "Nanny" as a name for herself, not "your Nanny" or "a Nanny". */
    private static final Pattern SELF = Pattern.compile(
            "(?<!\\b(?i:your|my|the|a|this|that|every|any|no|new|good|another) )\\bNanny\\b");

    private static final Pattern NAME_OK = Pattern.compile("[\\p{L}][\\p{L}\\p{N} '_-]{0,31}");

    /** A Minecraft player name, the only thing a skin can be copied from. */
    private static final Pattern PLAYER_NAME = Pattern.compile("[A-Za-z0-9_]{3,16}");

    /** The line with "Nanny" turned into her own name, about half the time; otherwise unchanged. */
    public static String vary(String line, String name, Random random) {
        if (line == null || name == null || random == null) return line;
        String n = name.trim();
        if (n.isEmpty() || n.equalsIgnoreCase("Nanny") || !NAME_OK.matcher(n).matches()) return line;
        if (line.indexOf("Nanny") < 0 || line.contains("{nanny}")) return line;
        if (random.nextDouble() >= NAME_CHANCE) return line;
        return SELF.matcher(line).replaceAll(Matcher.quoteReplacement(n));
    }

    /** True for text that can be a player name to copy a skin from. */
    public static boolean isPlayerName(String text) {
        return text != null && PLAYER_NAME.matcher(text).matches();
    }
}
