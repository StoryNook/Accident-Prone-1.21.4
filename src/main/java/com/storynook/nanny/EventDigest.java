package com.storynook.nanny;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Turns the last entries of her event log into a few short, plain lines ("changed them 40 minutes ago")
 * for the rare prompt section about what she did recently (pure code, no Bukkit, unit tested).
 * Log entries look like "[2026-12-18 22:59:42] CHANGED_WARD | little:UUID | details".
 */
public final class EventDigest {
    private EventDigest() {}

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** Log types that say something about care or discipline; chatter and score changes are left out. */
    private static final Set<String> WORDS = Set.of(
            "CHANGED_WARD", "FED_WARD", "EQUIPPED_WARD", "WARD_HAD_ACCIDENT", "PLACED_IN_CRIB", "FORCE_FED", "FORCE_FED_DIURETIC", "LEASHED_WARD",
            "HYPNOTIZED_WARD", "DIAPER_PUNISHMENT_STARTED", "DIAPER_PUNISHMENT_VIOLATED", "DIAPER_PUNISHMENT_ESCALATED",
            "DIAPER_PUNISHMENT_EXPIRED", "DIAPER_PUNISHMENT_FORGIVEN", "WARD_USED_TOILET", "WARD_TOILET_BLOCKED",
            "LOCKING_PANTS_ON", "LOCKING_PANTS_OFF");

    static String phrase(String type) {
        switch (type) {
            case "CHANGED_WARD": return "changed them";
            case "FED_WARD": return "fed them or gave them a drink";
            case "EQUIPPED_WARD": return "put a diaper on them";
            case "WARD_HAD_ACCIDENT": return "they had an accident";
            case "PLACED_IN_CRIB": return "put them in the crib";
            case "FORCE_FED": return "gave them a laxative";
            case "FORCE_FED_DIURETIC": return "gave them a diuretic";
            case "LEASHED_WARD": return "leashed them";
            case "HYPNOTIZED_WARD": return "used their hypnosis trigger";
            case "DIAPER_PUNISHMENT_STARTED": return "started a diaper punishment";
            case "DIAPER_PUNISHMENT_VIOLATED": return "they broke their diaper punishment";
            case "DIAPER_PUNISHMENT_ESCALATED": return "escalated their diaper punishment";
            case "DIAPER_PUNISHMENT_EXPIRED": return "their diaper punishment ended";
            case "DIAPER_PUNISHMENT_FORGIVEN": return "forgave their diaper punishment";
            case "LOCKING_PANTS_ON": return "locked locking pants on them over their diaper";
            case "LOCKING_PANTS_OFF": return "took the locking pants off (the diaper lock stays)";
            case "WARD_USED_TOILET": return "they used the toilet";
            case "WARD_TOILET_BLOCKED": return "stopped them using the toilet";
            default: return null;
        }
    }

    static String ago(Duration d) {
        long mins = Math.max(0, d.toMinutes());
        if (mins < 1) return "just now";
        if (mins < 60) return mins + (mins == 1 ? " minute ago" : " minutes ago");
        long hours = mins / 60;
        if (hours < 48) return hours + (hours == 1 ? " hour ago" : " hours ago");
        return (hours / 24) + " days ago";
    }

    /**
     * The newest {@code max} useful events about {@code littleId} (null = any), oldest first.
     *
     * @param entries the log, oldest first
     */
    public static List<String> recent(List<String> entries, String littleId, int max, LocalDateTime now) {
        List<String> out = new ArrayList<>();
        if (entries == null || max <= 0) return out;
        for (int i = entries.size() - 1; i >= 0 && out.size() < max; i--) {
            String e = entries.get(i);
            if (e == null || e.length() < 22 || e.charAt(0) != '[') continue;
            int close = e.indexOf(']');
            if (close < 0) continue;
            String[] parts = e.substring(close + 1).split("\\|");
            if (parts.length < 2) continue;
            String type = parts[0].trim().toUpperCase(Locale.ROOT);
            String p = phrase(type);
            if (p == null || !WORDS.contains(type)) continue;
            String who = parts[1].trim();
            if (littleId != null && !who.equals("little:" + littleId)) continue;
            String when = "some time ago";
            try {
                when = ago(Duration.between(LocalDateTime.parse(e.substring(1, close), FMT), now));
            } catch (RuntimeException ex) {
                // keep the vague time
            }
            out.add(0, p + ", " + when);
        }
        return out;
    }
}
