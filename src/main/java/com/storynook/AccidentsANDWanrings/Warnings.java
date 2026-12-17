package com.storynook.AccidentsANDWanrings;

import java.util.concurrent.ThreadLocalRandom;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import com.storynook.Plugin;
import com.storynook.PlaySounds;
import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.PlayerStatsManagement.UpdateStats;

import net.md_5.bungee.api.ChatColor;


public class Warnings {
  private static Plugin plugin;
  
  public Warnings(Plugin plugin) {
      this.plugin = plugin;
  }

  public static int calculateUrgeToGo(PlayerStats stats){
    double bladderUrge = stats.getBladder() + (stats.getBladderIncontinence() * (stats.getBladderIncontinence()-1));
    double bowelUrge = stats.getBowels() + (stats.getBowelIncontinence() * (stats.getBowelIncontinence()-1));
    double urgeToGo = Math.max(bladderUrge, bowelUrge);
    return (int)urgeToGo;
  }
  //Warning system, and accident triggers.
  public static void triggerWarnings(Player player, PlayerStats stats) {
    if (stats != null) {

      int urge = calculateUrgeToGo(stats);
      boolean warning = UpdateStats.playerWarningsMap.getOrDefault(player.getUniqueId(), false);

      double randombladder= Math.random() * 10;
      randombladder += Math.max(0,(stats.getMinFill() - (stats.getBladderIncontinence()) * stats.getBladderIncontinence()));
      double randombowel= Math.random() * 10;
      randombowel += Math.max(0, (stats.getMinFill() - (stats.getBowelIncontinence()) * stats.getBowelIncontinence()));
      boolean triggerBladderWarning = false;
      boolean triggerBowelWarning = false;
      if (!warning) {
        if (randombladder  <= (urge + stats.getUrgeToGo())) {
          triggerBladderWarning = true;
        }
        if (randombowel <= (urge + stats.getUrgeToGo())) {
          triggerBowelWarning = true;
        }
      }
      if (triggerBladderWarning) {
          handleWarning(player, stats, true);
      }
      if (triggerBowelWarning) {
        handleWarning(player, stats, false);
      }
    }
  }
          
  /** Per player and need: when the last plain reminder was shown (full control only). */
  private static final java.util.Map<String, Long> lastReminderMs = new java.util.concurrent.ConcurrentHashMap<>();

  private static void handleWarning(Player player, PlayerStats stats, boolean isBladder) {
    double fullness = isBladder ? stats.getBladder() : stats.getBowels();
    fullness += stats.getUrgeToGo();
    double incontinenceLevel = isBladder ? stats.getBladderIncontinence() : stats.getBowelIncontinence();
    // What the level means is in IncontinenceModel: 1 is full control, 10 is none.
    IncontinenceModel.Tuning tuning = new IncontinenceModel.Tuning(
        plugin.getConfig().getDouble("Incontinence_Model.Lowest_Start", 5.0),
        plugin.getConfig().getDouble("Incontinence_Model.Chance_At_Full", 0.50),
        plugin.getConfig().getDouble("Incontinence_Model.Chance_Max", 0.90),
        plugin.getConfig().getDouble("Incontinence_Model.Silent_Max", 0.35));
    if (Math.random() < IncontinenceModel.accidentChance(incontinenceLevel, fullness, tuning)) {
      boolean silent = Math.random() < IncontinenceModel.silentChance(incontinenceLevel, tuning);
      HandleAccident.handleAccident(isBladder, player, true, silent ? "SILENT" : "Couldn't Hold");
      return;
    }
    IncontinenceModel.Prompt prompt = IncontinenceModel.prompt(incontinenceLevel);
    if (prompt == IncontinenceModel.Prompt.NONE) return;          // no control: no warnings at all
    if (prompt == IncontinenceModel.Prompt.REMINDER) {
      // Full control: a plain reminder now and then, never a "hold it" demand. It still opens the
      // toilet window, like any warning.
      if (fullness < 40) return;
      long nowMs = System.currentTimeMillis();
      String key = player.getUniqueId() + (isBladder ? ":b" : ":m");
      Long last = lastReminderMs.get(key);
      long gap = fullness >= 90 ? 30_000L : fullness >= 70 ? 60_000L : 120_000L;
      if (last != null && nowMs - last < gap) return;
      lastReminderMs.put(key, nowMs);
      if (!isBladder) PlaySounds.playsounds(player,"tummyrumble", 5,1.0,0.2, false);
      player.sendMessage(ChatColor.GOLD + (fullness >= 85
          ? (isBladder ? plugin.getRandomMessage("Desperate_Pee") : plugin.getRandomMessage("Desperate_Poop"))
          : (isBladder ? plugin.getRandomMessage("Need_To_Pee") : plugin.getRandomMessage("Need_To_Poop"))));
      stampWarning(player, isBladder);
      return;
    }
    if ((fullness/10) >= ((Math.random() * 8) + 1)) {
      if (!isBladder) {
        PlaySounds.playsounds(player,"tummyrumble", 5,1.0,0.2, false);
      }
      if(stats.getUrgeToGo() > 5 && stats.getUrgeToGo() < 7){
        if (!rollWarningProbability(incontinenceLevel)) return;
        player.sendMessage(ChatColor.GOLD + (isBladder ? plugin.getRandomMessage("Desperate_Pee") : plugin.getRandomMessage("Desperate_Poop")));
        player.sendMessage(ChatColor.GOLD + "Hold sneak to hold it in! You only have 5 seconds!");
        stampWarning(player, isBladder);
        UpdateStats.playerWarningsMap.put(player.getUniqueId(), true);
        UpdateStats.playerWarningsType.put(player.getUniqueId(), isBladder);
      }else if(stats.getUrgeToGo() > 7){
        double genericIncon = Math.max(stats.getBladderIncontinence(), stats.getBowelIncontinence());
        if (!rollWarningProbability(genericIncon)) return;
        player.sendMessage(plugin.getRandomMessage("Genaric_Desperate"));
        // Both stats are critical here -- stamp both so neither is locked out by the shared path.
        plugin.stampBladderWarning(player.getUniqueId());
        plugin.stampBowelWarning(player.getUniqueId());
        UpdateStats.playerWarningsMap.put(player.getUniqueId(), true);
        UpdateStats.playerWarningsType.put(player.getUniqueId(), isBladder);
      }else{
        if (!rollWarningProbability(incontinenceLevel)) return;
        player.sendMessage(ChatColor.GOLD + (isBladder ? plugin.getRandomMessage("Need_To_Pee") : plugin.getRandomMessage("Need_To_Poop")));
        player.sendMessage(ChatColor.GOLD + "Hold sneak to hold it in! You only have 5 seconds!");
        stampWarning(player, isBladder);
        UpdateStats.playerWarningsMap.put(player.getUniqueId(), true);
        UpdateStats.playerWarningsType.put(player.getUniqueId(), isBladder);
      }
    }
  }

  // Probability that a warning is actually delivered, scaled linearly with incontinence.
  // At incon 1 -> Probability_Max (default 1.0); at incon 10 -> Probability_Min (default 0.001).
  // Highly incontinent players don't get reliable warnings -- the toilet system compensates
  // via the proactive override (see Toilet.canRelieveOnToilet).
  private static boolean rollWarningProbability(double incon) {
    double pMax = ((Number) plugin.getGlobalConfig().getOrDefault("Warnings_Probability_Max", 1.0)).doubleValue();
    double pMin = ((Number) plugin.getGlobalConfig().getOrDefault("Warnings_Probability_Min", 0.001)).doubleValue();
    double clampedIncon = Math.max(1.0, Math.min(10.0, incon));
    double p = pMax - (clampedIncon - 1.0) / 9.0 * (pMax - pMin);
    return ThreadLocalRandom.current().nextDouble() < p;
  }

  private static void stampWarning(Player player, boolean isBladder) {
    if (isBladder) plugin.stampBladderWarning(player.getUniqueId());
    else plugin.stampBowelWarning(player.getUniqueId());
  }

  public static void sneakCheck(Player player, PlayerStats stats, double need, double incontinenceLevel, boolean isBladder) {
    double randomChance = (Math.random() * 10) + 1;
    boolean sneakFails = randomChance <= incontinenceLevel;
    int secondsleft = UpdateStats.playerSecondsLeftMap.get(player.getUniqueId());
    
    if ((!player.isSneaking() || sneakFails) && (isBladder ? stats.getBladder() > 10 : stats.getBowels() > 10) && secondsleft > 3) { 
      if (sneakFails && player.isSneaking()) {
        // player.sendMessage(ChatColor.RED + "Your body has betrayed you. You couldn't hold it.");
        HandleAccident.handleAccident(isBladder, player, true, "Body_Betrayed");
      }
      else {HandleAccident.handleAccident(isBladder, player, true, "Normal");}
      UpdateStats.playerSecondsLeftMap.put(player.getUniqueId(), 0);
      UpdateStats.playerWarningsMap.put(player.getUniqueId(), false);
      UpdateStats.playerWarningsType.remove(player.getUniqueId());
    } else {
      if((isBladder ? stats.getBladder() > 10 : stats.getBowels() > 10) && player.isSneaking() && secondsleft <= 3){
        stats.increaseUrgeToGo(1);
        player.sendMessage(ChatColor.GREEN + "Good job! You held it in.");
        UpdateStats.playerSecondsLeftMap.put(player.getUniqueId(), 0);
        UpdateStats.playerWarningsMap.put(player.getUniqueId(), false);
        UpdateStats.playerWarningsType.remove(player.getUniqueId());
      }
    }
  }
}
