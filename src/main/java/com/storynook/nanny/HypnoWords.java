package com.storynook.nanny;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import com.storynook.PlayerStatsManagement.HypnoTrigger;

/**
 * Which hypnosis trigger words of a little belong to one Nanny and how many she may keep active
 * (pure Java, unit tested). A trigger records who cast it ({@link HypnoTrigger#getCasterUUID}).
 * Hers are the ones she cast, plus older ones with no caster recorded (usable, not counted).
 */
public final class HypnoWords {

    private HypnoWords() {}

    /** Secret_Menu.Hypno_Nanny_Max_Active: how many words one Nanny may have active on one little. */
    public static final int DEFAULT_MAX_ACTIVE = 2;

    private static boolean noCaster(String caster) {
        return caster == null || caster.isEmpty() || "null".equals(caster);
    }

    private static boolean live(HypnoTrigger t, LocalDateTime now) {
        return t != null && t.getWord() != null && !t.getWord().isEmpty() && t.getExpiry() != null && !t.getExpiry().isBefore(now);
    }

    /** How many unexpired words this Nanny cast herself. */
    public static int castBy(List<HypnoTrigger> triggers, String nanny, LocalDateTime now) {
        int n = 0;
        if (triggers != null && nanny != null) {
            for (HypnoTrigger t : triggers) if (live(t, now) && nanny.equals(t.getCasterUUID())) n++;
        }
        return n;
    }

    /** She may not cast another word: she already has this many active (0 or less: no limit of her own). */
    public static boolean atCap(List<HypnoTrigger> triggers, String nanny, LocalDateTime now, int cap) {
        return cap > 0 && castBy(triggers, nanny, now) >= cap;
    }

    /** How many unexpired words the little has, from anyone. */
    public static int activeCount(List<HypnoTrigger> triggers, LocalDateTime now) {
        int n = 0;
        if (triggers != null) for (HypnoTrigger t : triggers) if (live(t, now)) n++;
        return n;
    }

    /** The same word (ignoring case) is already active on the little, from anyone. */
    public static boolean hasWord(List<HypnoTrigger> triggers, String word, LocalDateTime now) {
        if (triggers == null || word == null) return false;
        for (HypnoTrigger t : triggers) if (live(t, now) && word.equalsIgnoreCase(t.getWord())) return true;
        return false;
    }

    /**
     * The words she may work into what she says: hers, newest first, at most {@code cap} of them
     * (cap 0 or less: all). The most recent ones win, so an old third word is never used.
     */
    public static List<String> herWords(List<HypnoTrigger> triggers, String nanny, LocalDateTime now, int cap) {
        List<HypnoTrigger> mine = new ArrayList<>();
        if (triggers != null) {
            for (HypnoTrigger t : triggers) {
                if (!live(t, now)) continue;
                String c = t.getCasterUUID();
                if (noCaster(c) || (nanny != null && nanny.equals(c))) mine.add(t);
            }
        }
        mine.sort((a, b) -> b.getExpiry().compareTo(a.getExpiry()));
        List<String> out = new ArrayList<>();
        for (HypnoTrigger t : mine) {
            if (cap > 0 && out.size() >= cap) break;
            if (!out.contains(t.getWord())) out.add(t.getWord());
        }
        return out;
    }
}
