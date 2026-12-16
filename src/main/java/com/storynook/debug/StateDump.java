package com.storynook.debug;

import java.util.ArrayList;
import java.util.List;

import com.storynook.PlayerStatsManagement.PlayerStats;

/**
 * Testing aid: renders the full plugin state of a {@link PlayerStats} as
 * plain-text {@code key=value} lines, one per public no-argument getter.
 * No Bukkit classes and no colour codes are used here so the output can be
 * read from the console or a script.
 */
public final class StateDump {

    private StateDump() {}

    /**
     * Returns one {@code key=value} line per public no-argument getter of
     * {@link PlayerStats} (methods named {@code getX()} or {@code isX()}),
     * with the key being the getter name without the {@code get}/{@code is}
     * prefix and the first letter lower-cased. Lines are sorted
     * alphabetically by key. Null values print as {@code key=null}.
     */
    public static List<String> lines(PlayerStats stats) {
        List<String> lines = new ArrayList<>();

        // --- boolean getters (isX) ---
        lines.add("diaperPunishment=" + stats.isDiaperPunishment());
        lines.add("diaperPunishmentEscalated=" + stats.isDiaperPunishmentEscalated());

        // --- getters named getX() returning booleans ---
        lines.add("allCaregiver=" + stats.getAllCaregiver());
        lines.add("bedwetting=" + stats.getBedwetting());
        lines.add("bladder=" + stats.getBladder());
        lines.add("bladderFillRate=" + stats.getBladderFillRate());
        lines.add("bladderIncontinence=" + stats.getBladderIncontinence());
        lines.add("bladderLockIncon=" + stats.getBladderLockIncon());
        lines.add("bowelFillRate=" + stats.getBowelFillRate());
        lines.add("bowelIncontinence=" + stats.getBowelIncontinence());
        lines.add("bowelLockIncon=" + stats.getBowelLockIncon());
        lines.add("bowels=" + stats.getBowels());
        lines.add("canhear=" + stats.getcanhear());
        lines.add("caregivers=" + stats.getCaregivers());
        lines.add("containedInCribId=" + stats.getContainedInCribId());
        lines.add("dDurEffectDelay=" + stats.getLDurEffectDelay());
        lines.add("diaperBondedTo=" + stats.getDiaperBondedTo());
        lines.add("diaperFullness=" + stats.getDiaperFullness());
        lines.add("diaperPunishmentExpiresAtTick=" + stats.getDiaperPunishmentExpiresAtTick());
        lines.add("diaperPunishmentNannyUUID=" + stats.getDiaperPunishmentNannyUUID());
        lines.add("diaperPunishmentRemainingViolations=" + stats.getDiaperPunishmentRemainingViolations());
        lines.add("diaperPunishmentScoreAtStart=" + stats.getDiaperPunishmentScoreAtStart());
        lines.add("diaperWetness=" + stats.getDiaperWetness());
        lines.add("durEffectDuration=" + stats.getDurEffectDuration());
        lines.add("fillbar=" + stats.getfillbar());
        lines.add("hardcore=" + stats.getHardcore());
        lines.add("hardcoreEnabledTime=" + stats.getHardcoreEnabledTime());
        lines.add("hydration=" + stats.getHydration());
        lines.add("hyperMessEnabled=" + stats.getHyperMessEnabled());
        lines.add("hyperWetEnabled=" + stats.getHyperWetEnabled());
        lines.add("hypermessStuck=" + stats.getHypermessStuck());
        lines.add("saggingDiaper=" + stats.getSaggingDiaper());
        lines.add("seeSagging=" + stats.getSeeSagging());
        lines.add("hypnoPermission=" + stats.getHypnoPermission());
        lines.add("hypnoTriggers=" + stats.getHypnoTriggers());
        lines.add("laxEffectDelay=" + stats.getLaxEffectDelay());
        lines.add("laxEffectDuration=" + stats.getLaxEffectDuration());
        lines.add("laxEffectIntensity=" + stats.getLaxEffectIntensity());
        lines.add("laxativeIntenseEnabled=" + stats.getLaxativeIntenseEnabled());
        lines.add("layers=" + stats.getLayers());
        lines.add("lethear=" + stats.getlethear());
        lines.add("maxHypnoExpiry=" + stats.getMaxHypnoExpiry());
        lines.add("messing=" + stats.getMessing());
        lines.add("minFill=" + stats.getMinFill());
        lines.add("myDiaperBindees=" + stats.getMyDiaperBindees());
        lines.add("nannyMembershipEmail=" + stats.getNannyMembershipEmail());
        lines.add("nannyMembershipLastCheck=" + stats.getNannyMembershipLastCheck());
        lines.add("nannyMembershipProvider=" + stats.getNannyMembershipProvider());
        lines.add("nannyMembershipRefreshToken=" + stats.getNannyMembershipRefreshToken());
        lines.add("nannyMembershipStatus=" + stats.getNannyMembershipStatus());
        lines.add("nannyMembershipTier=" + stats.getNannyMembershipTier());
        lines.add("optin=" + stats.getOptin());
        lines.add("particleEffects=" + stats.getParticleEffects());
        lines.add("playerUUID=" + stats.getPlayerUUID());
        lines.add("pottyHelp=" + stats.getPottyHelp());
        lines.add("rashPoints=" + stats.getRashPoints());
        lines.add("showfill=" + stats.getshowfill());
        lines.add("showunderwear=" + stats.getshowunderwear());
        lines.add("specialCG=" + stats.getspecialCG());
        lines.add("storedSounds=" + stats.getStoredSounds());
        lines.add("ui=" + stats.getUI());
        lines.add("underwearDesign=" + stats.getUnderwearDesign());
        lines.add("underwearType=" + stats.getUnderwearType());
        lines.add("urgeToGo=" + stats.getUrgeToGo());
        lines.add("visableUnderwear=" + stats.getvisableUnderwear());

        lines.sort(String::compareTo);
        return lines;
    }
}