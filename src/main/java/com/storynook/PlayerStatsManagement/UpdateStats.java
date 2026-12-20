package com.storynook.PlayerStatsManagement;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Levelled;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import com.storynook.CommandHandler;
import com.storynook.PlaySounds;
import com.storynook.Plugin;
import com.storynook.AccidentsANDWanrings.Warnings;

public class UpdateStats {
    private final CommandHandler commandHandler;

    public static Map<UUID, Integer> playerCyclesMap = new HashMap<>();
    public static Map<UUID, Integer> playerSecondsLeftMap = new HashMap<>();
    public static Map<UUID, Boolean> playerWarningsMap = new HashMap<>();
    public static Map<UUID, Boolean> playerWarningsType = new HashMap<>();
    public static Map<UUID, Integer> Startingdelay = new HashMap<>();
    // public static Map<UUID, Boolean> HitZero = new HashMap<>();

    public static HashMap<UUID, Double> bladderfill = new HashMap<>();
    public static HashMap<UUID, Double> bowelfill = new HashMap<>();
    public static HashMap<UUID, Double> activityMultiplier = new HashMap<>();
    public static HashMap<UUID, Integer> HydrationSpike = new HashMap<>();
    static HashMap<UUID, Boolean> Growled = new HashMap<>();
    static HashMap<UUID, Boolean> Dehydrated = new HashMap<>();

    private final Plugin plugin;
        public UpdateStats(Plugin plugin, CommandHandler commandHandler) {
            this.plugin = plugin;
            this.commandHandler = commandHandler;
        } 
        private double cfgDouble(String key, double def) {
            Object v = plugin.getGlobalConfig().get(key);
            return v instanceof Number ? ((Number) v).doubleValue() : def;
        }

        // Near Running Water
        public static boolean isNearRunningWater(Player player) {
            Location playerLocation = player.getLocation();
            World world = player.getWorld();
    
            // Define the search radius around the player
            int radius = 5;
    
            for (int x = -radius; x <= radius; x++) {
                for (int y = -1; y <= 1; y++) { // Check one block above and below the player
                    for (int z = -radius; z <= radius; z++) {
                        // Get the block at the current offset
                        Block block = world.getBlockAt(playerLocation.clone().add(x, y, z));
    
                        // Check if the block is water and is flowing
                        if (block.getType() == Material.WATER) {
                            BlockData data = block.getBlockData();
                            if (data instanceof Levelled) {
                                Levelled water = (Levelled) data;
    
                                // Flowing water has a level > 0
                                if (water.getLevel() > 0) {
                                    return true; // Found flowing water nearby
                                }
                            }
                        }
                    }
                }
            }
    
            return false; // No running water found nearby
        }
    
        public static boolean isOutsideInRain(Player player) {
            World world = player.getWorld();
    
            // Check if it is raining in the world
            if (!world.hasStorm()) {
                return false; // No rain, player cannot be in the rain
            }
    
            Location playerLocation = player.getLocation();
            int playerX = playerLocation.getBlockX();
            int playerY = playerLocation.getBlockY();
            int playerZ = playerLocation.getBlockZ();
    
            // Check for blocks directly above the player
            for (int y = playerY + 1; y <= world.getMaxHeight(); y++) {
                Block block = world.getBlockAt(playerX, y, playerZ);
    
                if (!block.isPassable()) { // A non-passable block is blocking the rain
                    return false; // Player is sheltered from the rain
                }
            }
    
            return true; // No blocks above, and it's raining
        }
    
        public void Update(){
            for (Player player : Bukkit.getOnlinePlayers()) {
                PlayerStats stats = plugin.getPlayerStats(player.getUniqueId());
            if (commandHandler.NightVisionToggle.getOrDefault(player.getUniqueId(), false))
            {
              player.removePotionEffect(PotionEffectType.NIGHT_VISION);
              player.addPotionEffect(new PotionEffect(PotionEffectType.NIGHT_VISION, 15 * 20, 1), true);
            }

            if (stats != null && stats.getOptin() 
            && !(player.getVehicle() instanceof ArmorStand 
                && "ToiletArmor".equals(((ArmorStand) player.getVehicle()).getCustomName()))) { 
              
              //Set the bladder and bowel rate to the config file
              double configBladderRate = plugin.getConfig().getDouble("Bladder_Fill_Rate", 0.2);
              double configBowelRate = plugin.getConfig().getDouble("Bowel_Fill_Rate", 0.14);

              double hydrationDecreaseRate = (0.1 * activityMultiplier.getOrDefault(player.getUniqueId(), 1.0));
              //Nether Dehydration multiplier
              if (player.getLocation().getWorld().getEnvironment() == World.Environment.NETHER) {hydrationDecreaseRate = hydrationDecreaseRate * 2;}
              //Lax wore off reset
              if (stats.getLaxEffectDuration() == 0) {
                 stats.setBowelFillRate(configBowelRate);
                 stats.setLaxEffectIntensity(0);
              }
              //Duiretic wore off reset
              if (stats.getDurEffectDuration() == 0) {
                 stats.setBladderFillRate(configBladderRate);
              }

              double BladderAdjustedRate = 0;
              if (stats.getHydration() > 100) {
                BladderAdjustedRate = ((stats.getHydration()-100)/100);
                hydrationDecreaseRate += ((stats.getHydration()-100)/100);
              }
              //Decrease Hydration after Hydration check, and activitity multiplier
              // A working diuretic makes the thirst bar fall faster (Diuretic.Thirst_Drain_Multiplier), a working laxative the food bar (below).
              boolean durWorking = DiureticMath.working(stats.getDurEffectDelay(), stats.getDurEffectDuration());
              stats.decreaseHydration(DrainMath.thirst(hydrationDecreaseRate, durWorking, cfgDouble("Diuretic_Thirst_Drain_Multiplier", DrainMath.DEFAULT_THIRST_MULTIPLIER)));
              boolean isUnderwaterBreathing = player.getEyeLocation().getBlock().getType() == Material.WATER
                && (player.hasPotionEffect(PotionEffectType.WATER_BREATHING)
                    || player.hasPotionEffect(PotionEffectType.CONDUIT_POWER));
              if (isUnderwaterBreathing) {
                stats.increaseHydration(0.3);
                BladderAdjustedRate += (stats.getBladderFillRate() * 3) * activityMultiplier.getOrDefault(player.getUniqueId(), 1.0);
                if(HydrationSpike.getOrDefault(player.getUniqueId(), 0) > 0){HydrationSpike.put(player.getUniqueId(), (HydrationSpike.get(player.getUniqueId()) - 1));}
              } else if (HydrationSpike.getOrDefault(player.getUniqueId(), 0) > 0 || isNearRunningWater(player) || isOutsideInRain(player)) {
                BladderAdjustedRate += (stats.getBladderFillRate() * 2) * activityMultiplier.getOrDefault(player.getUniqueId(), 1.0);
                if(HydrationSpike.getOrDefault(player.getUniqueId(), 0) > 0){HydrationSpike.put(player.getUniqueId(), (HydrationSpike.get(player.getUniqueId()) - 1));}
              } else {BladderAdjustedRate += stats.getBladderFillRate() * activityMultiplier.getOrDefault(player.getUniqueId(), 1.0);}
              if (stats.getHydration() < 30) {
                BladderAdjustedRate = 0.1 * activityMultiplier.getOrDefault(player.getUniqueId(), 1.0);
              } else {
                // A working diuretic fills the bladder faster (not when dehydrated: that protection stays).
                BladderAdjustedRate *= DiureticMath.bladderMultiplier(durWorking,
                    cfgDouble("Diuretic_Bladder_Fill_Multiplier", DiureticMath.DEFAULT_BLADDER_MULTIPLIER));
              }
              if (stats.getHyperWetEnabled() && player.hasPermission("accidentprone.perk.hyperwet")) {
                double mult = (Double) plugin.getGlobalConfig().getOrDefault("HyperWet_Multiplier", 3.0);
                BladderAdjustedRate *= mult;
              }
              stats.increaseBladder(BladderAdjustedRate);
              bladderfill.put(player.getUniqueId(), Math.round((BladderAdjustedRate * 100)) / 100.0);
              //If the Bowel fillrate is higher than the base, reduce lax effect
              if (stats.getBowelFillRate() > configBowelRate) {
                stats.decreaseLaxEffectDuration(1);
              }
              if (stats.getLaxEffectDelay() > 0) {
                stats.setLaxEffectDelay(stats.getLaxEffectDelay() - 1);
              }
              // Diuretic: the wait counts down, then the time it works (the onset gets one low-key line).
              if (durWorking) {
                stats.decreaseDurEffectDuration(1);
              } else if (stats.getDurEffectDelay() > 0) {
                stats.setDurEffectDelay(stats.getDurEffectDelay() - 1);
                if (stats.getDurEffectDelay() == 0 && stats.getDurEffectDuration() > 0 && !stats.getHardcore()) {
                  String durMsg = plugin.getRandomMessage("Diuretic");
                  if (durMsg != null) player.sendMessage(durMsg);
                }
              }
              if (stats.getDurEffectDuration() == 0) stats.setDurEffectDelay(0);
              // Laxative working: the food bar falls faster (Laxative.Hunger_Drain_Multiplier), as extra vanilla exhaustion.
              if (DrainMath.working(stats.getLaxEffectDelay(), stats.getLaxEffectDuration())) {
                org.bukkit.GameMode gm = player.getGameMode();
                boolean hungerApplies = (gm == org.bukkit.GameMode.SURVIVAL || gm == org.bukkit.GameMode.ADVENTURE)
                    && player.getWorld().getDifficulty() != org.bukkit.Difficulty.PEACEFUL && !player.isDead();
                double extra = DrainMath.extraExhaustion(true,
                    cfgDouble("Laxative_Hunger_Drain_Multiplier", DrainMath.DEFAULT_HUNGER_MULTIPLIER),
                    activityMultiplier.getOrDefault(player.getUniqueId(), 1.0), player.getFoodLevel(), hungerApplies);
                if (extra > 0) player.setExhaustion((float) (player.getExhaustion() + extra));
              }
              if (stats.getLaxEffectDelay() == 0 && stats.getLaxEffectDuration() > 0) {
                Growled.remove(player.getUniqueId());
                Startingdelay.remove(player.getUniqueId());
                if (stats.getBowelFillRate() ==  configBowelRate) {
                  int intensity = Math.max(1, stats.getLaxEffectIntensity());
                  double base = (Math.random() * 8) + 5;
                  double severity = base * (1 + (intensity - 1) * 0.4);
                  stats.setBowelFillRate(stats.getBowelFillRate() * severity);
                }
              }
              if (stats.getLaxEffectDelay() > 0 && !Growled.getOrDefault(player.getUniqueId(), false)) {
                int startingDelay = Startingdelay.getOrDefault(player.getUniqueId(), 0);
                  // Calculate a randomized threshold between 0 and half of the starting delay
                  double randomThreshold = (startingDelay / 2.0) * (1 - Math.random() * 0.5);
                  if (stats.getLaxEffectDelay() < randomThreshold) {
                      Growled.put(player.getUniqueId(), true);
                      PlaySounds.playsounds(player, "tummyrumble", 5, 1.0, 0.2, false);
                      if(!stats.getHardcore()){player.sendMessage(plugin.getRandomMessage("Laxative"));}
                  }
              }

              if (stats.getMessing()) {
                double saturation = player.getSaturation();
                int hunger = player.getFoodLevel();

                double adjustedRate;

                if (saturation > 0) {
                    // While saturation > 0, base fill rate on saturation depletion
                    double saturationImpact = Math.min(saturation / 20.0, 1.0); // Scales from 0 to 1
                    adjustedRate = stats.getBowelFillRate() * activityMultiplier.getOrDefault(player.getUniqueId(), 1.0) * (1 + saturationImpact);
                } else {
                    double hungerImpact = Math.min(2.0, Math.max(1.0, 1.5 - (hunger / 40.0)));
                    adjustedRate  = stats.getBowelFillRate() * activityMultiplier.getOrDefault(player.getUniqueId(), 1.0) * hungerImpact;
                }

                if (stats.getHyperMessEnabled() && player.hasPermission("accidentprone.perk.hypermess")) {
                  double mult = (Double) plugin.getGlobalConfig().getOrDefault("HyperMess_Multiplier", 3.0);
                  adjustedRate *= mult;
                }
                stats.increaseBowels(adjustedRate);
                bowelfill.put(player.getUniqueId(), Math.round((adjustedRate * 100)) / 100.0);
              }
              
              // Rash meter (0-300%): builds only while the diaper looks used, recovers otherwise.
              RashModel.Settings rashSettings = plugin.getRashSettings();
              double rashBefore = stats.getRashPoints();
              RashModel.Stage rashOld = RashModel.stageFor(rashBefore, rashSettings);
              double rashAfter = RashModel.advance(rashBefore, stats.getUnderwearType(),
                  stats.getDiaperWetness(), stats.getDiaperFullness(), 2.0, rashSettings);
              // A player who chose the sagging diaper stays in it on purpose: slowness, never the health effect.
              boolean sagOn = com.storynook.hypermess.SagDriver.on(plugin, stats);
              if (sagOn) rashAfter = Math.min(rashAfter, rashSettings.badAt - 0.01);
              stats.setRashPoints((float) rashAfter);
              RashModel.Stage rashNow = RashModel.stageFor(rashAfter, rashSettings);
              int diaperSlow = -1;   // Slowness amplifier wanted by the diaper, -1 for none
              if (stats.getDiaperFullness() > 0) {
                
                int underweartype = stats.getUnderwearType();
                int diaperFullness = (int) stats.getDiaperFullness();
                
                // Define thresholds for each underwear type
                int[][] fullnessThresholds = {
                    {100},                     // Level 0: 1 threshold at 100%
                    {50, 100},                 // Level 1: thresholds at 50% and 100%
                    {33, 66, 100},             // Level 2: thresholds at ~33%, ~66%, and 100%
                    {25, 50, 75, 100}          // Level 3: thresholds at 25%, 50%, 75%, and 100%
                };
                
                int slownessLevel = 0;
                int[] thresholdsForType = sagOn ? new int[0] : fullnessThresholds[underweartype];
                // With the sagging diaper on, slowness follows the sag and builds towards being stuck.
                if (sagOn) {
                    slownessLevel = com.storynook.hypermess.BulgeMath.sagSlowness(
                            stats.getDiaperFullness(), com.storynook.hypermess.SagDriver.threshold(plugin));
                }
                
                // Iterate from highest to lowest threshold
                for (int i = thresholdsForType.length - 1; i >= 0; i--) {
                    if (diaperFullness >= thresholdsForType[i]) {
                        slownessLevel = i + 1;
                        break;
                    }
                }
                
                diaperSlow = slownessLevel - 1;   // -1 = none
              }
              else if(stats.getDiaperFullness() > 0 && stats.getUnderwearType() < 1){
                diaperSlow = 1;
              }
              {
                Map<String, Object> gc = plugin.getGlobalConfig();
                String rashMode = (String) gc.getOrDefault("Rash_Mode", "poison");
                double rashAmount = ((Number) gc.getOrDefault("Rash_Amount", 1.0)).doubleValue();
                boolean rashSlowness = (Boolean) gc.getOrDefault("Rash_Slowness", Boolean.TRUE);
                boolean rashBad = rashNow == RashModel.Stage.BAD;

                if (rashNow != rashOld) {
                  String rashKey = null;
                  if (rashNow.ordinal() > rashOld.ordinal()) {
                    if (rashNow == RashModel.Stage.IRRITATED) {
                      rashKey = "Rash_Irritated";
                    } else if (rashNow == RashModel.Stage.RASH) {
                      rashKey = "Rash";
                    } else {
                      switch (rashMode) {
                        case "damage":           rashKey = "Rash_Damage"; break;
                        case "poison":           rashKey = "Rash_Poison"; break;
                        case "health_reduction": rashKey = "Rash_Health_Reduction"; break;
                        case "none":             rashKey = "Rash_None"; break;
                        default:                 rashKey = "Rash"; break;
                      }
                    }
                  } else if (rashNow == RashModel.Stage.NONE) {
                    rashKey = "Rash_Clear";
                  }
                  if (rashKey != null) {
                    String rashMsg = plugin.getRandomMessage(rashKey);
                    if (rashMsg == null && rashNow != RashModel.Stage.NONE) rashMsg = plugin.getRandomMessage("Rash");
                    if (rashMsg != null) player.sendMessage(rashMsg);
                  }
                  if (com.storynook.debug.TestEvents.isEnabled()) {
                    com.storynook.debug.TestEvents.event("rash_stage", player.getName(),
                        "stage", rashNow.name(), "meter", String.valueOf((int) rashAfter));
                  }
                }

                // Irritated: warning only. Rash: slowness. Bad: the configured health effect too.
                if (rashBad) {
                  switch (rashMode) {
                    case "poison":
                      player.removePotionEffect(PotionEffectType.POISON);
                      player.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 50, 0), true);
                      break;
                    case "damage":
                      if (player.getHealth() > 1) {
                        double dmg = Math.min(rashAmount, player.getHealth() - 0.5);
                        if (dmg > 0) player.damage(dmg);
                      }
                      break;
                    default:
                      break;
                  }
                } else if (rashOld == RashModel.Stage.BAD) {
                  // only clear poison we applied ourselves, on the way down
                  player.removePotionEffect(PotionEffectType.POISON);
                }
                // One owner for the effect: diaper and rash are reasons, the highest level wins (see PlayerSlow).
                int rashSlow = (rashSlowness && rashNow.ordinal() >= RashModel.Stage.RASH.ordinal()) ? 0 : -1;
                com.storynook.effects.PlayerSlow.set(player, "diaper", diaperSlow);
                com.storynook.effects.PlayerSlow.set(player, "rash", rashSlow);

                // health_reduction: reconcile max-health attribute modifier each tick
                if ("health_reduction".equals(rashMode)) {
                  org.bukkit.attribute.AttributeInstance attr = player.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
                  if (attr != null) {
                    java.util.UUID rashModifierId = java.util.UUID.fromString("b3c4d5e6-f7a8-9b0c-1d2e-3f4a5b6c7d8e");
                    org.bukkit.attribute.AttributeModifier toRemove = null;
                    for (org.bukkit.attribute.AttributeModifier m : attr.getModifiers()) {
                      if (rashModifierId.equals(m.getUniqueId())) { toRemove = m; break; }
                    }
                    if (toRemove != null) attr.removeModifier(toRemove);
                    if (rashBad) {
                      attr.addModifier(new org.bukkit.attribute.AttributeModifier(
                        rashModifierId,
                        "rash_max_health", -(rashAmount * 2.0),
                        org.bukkit.attribute.AttributeModifier.Operation.ADD_NUMBER));
                      double newMax = attr.getValue();
                      if (player.getHealth() > newMax) player.setHealth(newMax);
                    }
                  }
                }
              }
              if (stats.getHydration() < 10) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, 50, 2), true);
                Dehydrated.put(player.getUniqueId(), true);
              }
              else if (stats.getHydration() >= 10 && Dehydrated.getOrDefault(player.getUniqueId(), false)) {
                player.removePotionEffect(PotionEffectType.MINING_FATIGUE);
                Dehydrated.put(player.getUniqueId(), false);
              }
              int cycles = playerCyclesMap.getOrDefault(player.getUniqueId(), 0);
              int secondsLeft = playerSecondsLeftMap.getOrDefault(player.getUniqueId(), 0);
              boolean warning = playerWarningsMap.getOrDefault(player.getUniqueId(), false);
              if (!warning && cycles > 6) {
                secondsLeft = 0;
                Warnings.triggerWarnings(player, stats);
              }
              else {
                if (cycles > 7 && warning) {
                  cycles = 0;
                }
                if (warning) {
                  secondsLeft++;
                  // boolean isBladder = (stats.getBladder() * stats.getBladderIncontinence()) > (stats.getBowels() * stats.getBowelIncontinence()) ? true : false;
                  double fullness = Boolean.TRUE.equals(playerWarningsType.getOrDefault(player.getUniqueId(), null)) ? stats.getBladder() : stats.getBowels();
                  double incontinenceLevel = Boolean.TRUE.equals(playerWarningsType.getOrDefault(player.getUniqueId(), null)) ? stats.getBladderIncontinence() : stats.getBowelIncontinence();
                  Warnings.sneakCheck(player, stats, fullness, incontinenceLevel, Boolean.TRUE.equals(playerWarningsType.getOrDefault(player.getUniqueId(), null)));
                }
              }
              cycles++;
              playerCyclesMap.put(player.getUniqueId(), cycles);
              playerSecondsLeftMap.put(player.getUniqueId(), secondsLeft);
          }
        }
    }
}
