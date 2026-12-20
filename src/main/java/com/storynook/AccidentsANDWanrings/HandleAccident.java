package com.storynook.AccidentsANDWanrings;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.components.EquippableComponent;

import com.storynook.PlaySounds;
import com.storynook.Plugin;
import com.storynook.Event_Listeners.PantsCrafting;
import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEventLog;
import com.storynook.nanny.NannyManager;

import java.util.List;
import java.util.ArrayList;
import java.util.UUID;
import java.util.Random;

public class HandleAccident {
    private static Plugin plugin;
        public HandleAccident(Plugin plugin) {
            this.plugin = plugin;
        }
        public static void handleAccident(boolean isBladder, Player player, Boolean PlaySound, String MessageType) {
            handleAccident(isBladder, player, PlaySound, MessageType, false);
        }
        public static void handleAccident(boolean isBladder, Player player, Boolean PlaySound, String MessageType, boolean isVoluntary) {
        // Being carried by a Nanny (to the toilet, the table or a crib): the little holds it, without
        // being told, so the trip is not wasted. Nothing is reset, so it comes once they are set down.
        if (!isVoluntary && com.storynook.nanny.tasks.CarryTask.holding(player)) return;

        com.storynook.debug.TestEvents.event("accident", player == null ? null : player.getName(), "kind", isBladder ? "bladder" : "bowel");
        PlayerStats triggerStats = plugin.getPlayerStats(player.getUniqueId());
        triggerStats.setUrgeToGo(0);
        // Potty-help: an involuntary accident is a "failed to make it" event;
        // bump the little's streak so the Nanny eventually starts escorting them.
        // Voluntary messing (/pee or /poop into pants) is NOT a failure.
        if (!isVoluntary) {
            plugin.incrementPottyAccidentStreak(player.getUniqueId());
        }
        // C2: deterministic +1 toward the mercy threshold on involuntary
        // accident during punishment. The AI's <SCORE> tag (C1 in the prompt)
        // adds 0..+2 on top — net 1..3 per accident. Spec:
        // docs/superpowers/specs/2026-05-19-nanny-pants-management-design.md
        if (!isVoluntary && triggerStats.isDiaperPunishment()) {
            com.storynook.nanny.NannyManager mgr = plugin.getNannyManager();
            com.storynook.nanny.BehaviorScoreboard sb = (mgr == null) ? null
                    : mgr.getBehaviorScoreboard();
            if (mgr != null && sb != null) {
                java.util.List<java.util.UUID> nannyIds =
                        mgr.getLittleToNannies().get(player.getUniqueId());
                if (nannyIds != null) {
                    for (java.util.UUID nannyId : nannyIds) {
                        com.storynook.nanny.NannyData nd = mgr.getAllNannies().get(nannyId);
                        if (nd != null) {
                            sb.recordRaw(nd, player.getUniqueId(),
                                    "accident_during_punishment", +1);
                        }
                    }
                }
            }
        }
        PlayerStats stats = null;
        Player targetPlayer = null;
        
        // Read the Binding_Diapers configuration value
        boolean bindingDiapers = false;
        if (plugin.getGlobalConfig() != null) {
            Object bindingValue = plugin.getGlobalConfig().get("Binding_Diapers");
            if (bindingValue instanceof Boolean) {
                bindingDiapers = (Boolean) bindingValue;
            }
        }
        if(bindingDiapers){
            List<UUID> boundTo = triggerStats.getMyDiaperBindees();
            if (boundTo != null && !boundTo.isEmpty()) {
                List<Player> onlinePlayers = new ArrayList<>();

                for (UUID boundUUID : boundTo) {
                    Player boundPlayer = plugin.getServer().getPlayer(boundUUID);
                    if (boundPlayer != null && boundPlayer.isOnline()) {
                        onlinePlayers.add(boundPlayer);
                    }
                }
                // If there are online players, randomly select one
                if (!onlinePlayers.isEmpty()) {
                    Random random = new Random();
                    targetPlayer = onlinePlayers.get(random.nextInt(onlinePlayers.size()));
                    stats = plugin.getPlayerStats(targetPlayer.getUniqueId());
                } else {
                    // If no online players, use the triggerStats player
                    stats = triggerStats;
                    targetPlayer = player;
                }
            }
            else {
                // Not bound to anyone
                stats = triggerStats;
                targetPlayer = player;
            }
        }
        else{stats = triggerStats; targetPlayer = player;}
        
        // Puddle rule: a wetting that happens while the diaper is already full, that pushes it past
        // 100, or that happens with no protection at all (plain underwear, no layers).
        double wetnessBefore = stats.getDiaperWetness();
        boolean unprotected = stats.getUnderwearType() == 0 && stats.getLayers() == 0;
        if (isBladder) {
            double wetbyamount;
            switch (stats.getLayers()) {
                case 0: wetbyamount = triggerStats.getBladder(); break;
                case 1: wetbyamount = triggerStats.getBladder()/1.5; break;
                case 2: wetbyamount = triggerStats.getBladder()/2; break;
                case 3: wetbyamount = triggerStats.getBladder()/3; break;
                case 4: wetbyamount = triggerStats.getBladder()/4; break;
                default: wetbyamount = triggerStats.getBladder(); break;
            }

            switch (stats.getUnderwearType()) {
                case 0:
                    if (stats.getLayers() > 0) {if(stats.getDiaperWetness() >= 100) {stats.increaseDiaperWetness(100);} else {stats.increaseDiaperWetness(50);}}
                    else {stats.increaseDiaperWetness(100);}
                    break;
                case 1: stats.increaseDiaperWetness(wetbyamount); break;
                case 2: stats.increaseDiaperWetness(wetbyamount/2); break;
                case 3: stats.increaseDiaperWetness(wetbyamount/4); break;
                default: break;
            }
            triggerStats.setBladder(0);
            if (!triggerStats.getBladderLockIncon()) {
                triggerStats.increaseBladderIncontinence(accidentInconDelta(triggerStats.getUnderwearType()));
            }
        } else {
            if (stats.getUnderwearType() == 0) {stats.increaseDiaperFullness(100);}
            else if (stats.getUnderwearType() == 1) {stats.increaseDiaperFullness(triggerStats.getBowels());}
            else {
                // A diaper takes half of a mess and a thick one a quarter; with the sagging diaper on, more.
                boolean sagging = com.storynook.hypermess.SagDriver.on(plugin, stats);
                stats.increaseDiaperFullness(triggerStats.getBowels()
                        * com.storynook.hypermess.BulgeMath.messShare(stats.getUnderwearType(), sagging));
            }
            triggerStats.setBowels(0);
            // Messes in quick succession while a laxative works count more (x2, then x3), then the usual clamp to 10.
            // (The toilet is a different path, Toilet.relieveOnToilet, and lowers the incontinence.)
            com.storynook.PlayerStatsManagement.LaxInconBoost.Step lax = com.storynook.PlayerStatsManagement.LaxInconBoost.step(
                    com.storynook.PlayerStatsManagement.LaxInconBoost.working(triggerStats.getLaxEffectDelay(), triggerStats.getLaxEffectDuration()),
                    triggerStats.getLaxMessCount(), triggerStats.getLaxMessLastAt(), System.currentTimeMillis(),
                    laxConfigInt("Laxative_Rapid_Mess_Window_Minutes", com.storynook.PlayerStatsManagement.LaxInconBoost.DEFAULT_WINDOW_MINUTES) * 60_000L,
                    laxConfigDouble("Laxative_Rapid_Mess_Multiplier_Second", com.storynook.PlayerStatsManagement.LaxInconBoost.DEFAULT_SECOND),
                    laxConfigDouble("Laxative_Rapid_Mess_Multiplier_Third", com.storynook.PlayerStatsManagement.LaxInconBoost.DEFAULT_THIRD),
                    punishedWhileLax(player),
                    laxConfigDouble("Laxative_Punishment_Mess_Multiplier", com.storynook.PlayerStatsManagement.LaxInconBoost.DEFAULT_PUNISHED));
            triggerStats.setLaxMess(lax.count(), lax.count() == 0 ? 0L : System.currentTimeMillis());
            double gain = com.storynook.PlayerStatsManagement.LaxInconBoost.gain(accidentInconDelta(triggerStats.getUnderwearType()),
                    lax.multiplier(), triggerStats.getBowelLockIncon());
            if (gain > 0) triggerStats.increaseBowelIncontinence(gain);
        }
        if (PlaySound) {
            PlaySounds.playsounds(targetPlayer,(isBladder ? "pee" : "mess"), 5,1.0,0.2, false);
        }
        if (targetPlayer != player) {
            targetPlayer.sendMessage(plugin.getRandomMessage("Binding_Accident", "?caster?", player.getName()));
            player.sendMessage(plugin.getRandomMessage("Caster_Accident", "?target?", targetPlayer.getName()));
            MessageType = "null";
        }
        switch (MessageType) {
            case "Normal":
                if (isBladder ? stats.getBladderIncontinence() == 10 && !stats.getBladderLockIncon() : stats.getBowelIncontinence() == 10 && !stats.getBowelLockIncon()) {
                    targetPlayer.sendMessage(plugin.getRandomMessage("Full_Incon"));
                }
                else if (isBladder ? stats.getBladderIncontinence() > 7 : stats.getBowelIncontinence() > 7) {
                    targetPlayer.sendMessage(plugin.getRandomMessage("High_Incon"));
                }
                else if (isBladder ? stats.getBladderIncontinence() > 3 : stats.getBowelIncontinence() > 3) {
                    targetPlayer.sendMessage(plugin.getRandomMessage("Medium_Incon"));
                }else {
                    targetPlayer.sendMessage(plugin.getRandomMessage("Genaric"));
                }
                break;
            case "Couldn't Hold":
                targetPlayer.sendMessage(plugin.getRandomMessage("Could_Not_Hold"));
                break;
            case "Body Betrayed":
                targetPlayer.sendMessage(plugin.getRandomMessage("Body_Betrayed"));
                break;
            case "Fear Wetting":
                player.sendMessage(plugin.getRandomMessage("Fear_Wetting"));
                break;
            case "Fear Messing":
                player.sendMessage(plugin.getRandomMessage("Fear_Messing"));
                break;
            case "Bedwetting":
                player.sendMessage(plugin.getRandomMessage("Bedwetting"));
                break;
            case "Lightening":
                player.sendMessage(plugin.getRandomMessage("Ligtening_Accidnet"));
                break;
            case "Tickling":
                player.sendMessage(plugin.getRandomMessage("Tickling"));
                break;
            case "Peeing_Self":
                player.sendMessage(plugin.getRandomMessage("Peeing_self"));
                break;
            case "Pooping_Self":
                player.sendMessage(plugin.getRandomMessage("Pooping_Self"));
                break;
            case "Hypno_Wetting":
                targetPlayer.sendMessage(plugin.getRandomMessage("Hypno_Wetting"));
                break;
            case "Hypno_Messing":
                targetPlayer.sendMessage(plugin.getRandomMessage("Hypno_Messing"));
                break;
            case "SILENT":
                break;
            case "null":
                break;
            default:
                break;
        } 
            
        
        
        if (stats.getDiaperWetness() >= 100 && stats.getDiaperFullness() >= 100) {
            changeLeggingsModel(targetPlayer, 626018);
        }
        else if (stats.getDiaperWetness() >= 100 && stats.getDiaperFullness() < 100) {
            changeLeggingsModel(targetPlayer, 626016);
        }
        else if(stats.getDiaperFullness() >= 100 && stats.getDiaperWetness() < 100){
            changeLeggingsModel(targetPlayer, 626017);
        }
        if (stats.getvisableUnderwear()) {
            PantsCrafting.equipDiaperArmor(targetPlayer, false, true);
        }
        if (isBladder && plugin.getPlayerEffects() != null
                && (wetnessBefore >= 100 || stats.getDiaperWetness() > 100 || unprotected)) {
            plugin.getPlayerEffects().onLeak(targetPlayer);
        }
        // Phase 4: log WARD_HAD_ACCIDENT for any active Nanny watching this player
        try {
            NannyManager mgr = plugin.getNannyManager();
            if (mgr != null) {
                java.util.UUID playerUUID = player.getUniqueId();
                for (NannyData data : mgr.getAllNannies().values()) {
                    boolean isLittle = data.getOwnerUUID().equals(playerUUID)
                            || data.getLittles().contains(playerUUID);
                    if (!isLittle) continue;
                    // An accident (any cause) ends a "use your diaper" no of hers.
                    com.storynook.nanny.PermissionWiring.onAccident(plugin, data, playerUUID);
                    com.storynook.nanny.UseDiaperOrderWiring.onAccident(plugin, data, player, isBladder);
                    NannyEventLog log = mgr.getEventLog(data.getNannyUUID());
                    if (log != null) {
                        log.log(NannyEventLog.NannyEventType.WARD_HAD_ACCIDENT,
                                playerUUID,
                                (isBladder ? "wetting" : "messing") + " type=" + MessageType);
                    }
                }
                // D2: mood-keyed reaction broadcast (bedwetting branch is its own category).
                // Throttled per-(nanny, key, little) inside speakIfNearby; this handles repeat
                // accidents in close succession without a separate cooldown here.
                com.storynook.nanny.NannyChatEngine ce = mgr.getChatEngine();
                if (ce != null) {
                    boolean isBedwetting = "Bedwetting".equals(MessageType);
                    String throttle = isBedwetting ? "accident:bedwetting" : "accident:awake";
                    ce.speakIfNearby(player,
                            data -> {
                                boolean enc = com.storynook.nanny.PermissionWiring.expectsDiaperUse(plugin, data, player.getUniqueId(), true);
                                if (isBedwetting) {
                                    return enc ? "bedwetting_reaction_encouraging" : "bedwetting_reaction";
                                }
                                return enc ? "accident_reaction_encouraging" : "accident_reaction";
                            },
                            throttle, 60_000L,
                            com.storynook.nanny.NannyChatEngine.PRI_ACCIDENT);
                }
            }
        } catch (Throwable t) {
            // never let event logging break the accident pipeline
        }
        // Integrations bus -- accident_handled. ctx.isVoluntary gates voluntary /pee /poop out.
        com.storynook.Integrations.IntegrationsBus bus = plugin.getIntegrationsBus();
        if (bus != null) {
            java.util.Map<String,Object> ctx = new java.util.HashMap<>();
            ctx.put("isVoluntary", isVoluntary);
            ctx.put("underwearType", (int) stats.getUnderwearType());
            ctx.put("isBladder", isBladder);
            bus.fire(targetPlayer,
                    com.storynook.Integrations.events.ActionId.ACCIDENT_HANDLED,
                    null, ctx);
        }
    }

    /** Under a Nanny punishment (only asked while a laxative works). False with no Nanny system. */
    private static boolean punishedWhileLax(Player p) {
        try {
            com.storynook.nanny.NannyManager nm = plugin.getNannyManager();
            return nm != null && nm.underPunishment(p.getUniqueId());
        } catch (RuntimeException | LinkageError e) {
            return false;
        }
    }

    private static int laxConfigInt(String key, int def) {
        Object v = plugin.getGlobalConfig() == null ? null : plugin.getGlobalConfig().get(key);
        return v instanceof Number ? Math.max(0, ((Number) v).intValue()) : def;
    }

    private static double laxConfigDouble(String key, double def) {
        Object v = plugin.getGlobalConfig() == null ? null : plugin.getGlobalConfig().get(key);
        return v instanceof Number ? ((Number) v).doubleValue() : def;
    }

    // Incontinence increase per underwear type on accident.
    // 0=underwear, 1=pull-ups: big increase — accidents are a big deal.
    // 2=diaper, 3=thick diaper: small increase — protection absorbs the consequence.
    private static double accidentInconDelta(int underwearType) {
        switch (underwearType) {
            case 0: return 1.0;   // underwear
            case 1: return 1.0;   // pull-ups
            case 2: return 0.2;   // diaper
            case 3: return 0.1;   // thick diaper
            default: return 0.5;
        }
    }

    private static void changeLeggingsModel(Player player, int modelData) {
        ItemStack leggings = player.getInventory().getLeggings();
        if (leggings != null && leggings.getType() == Material.LEATHER_LEGGINGS) {
            LeatherArmorMeta meta = (LeatherArmorMeta) leggings.getItemMeta();
            if (meta.getCustomModelData() == 626015 || meta.getCustomModelData() == 626016 || meta.getCustomModelData() == 626017) {
                String equipId = pantsEquipmentIdForCmd(modelData);
                setPantsState(meta, modelData, equipId);
                leggings.setItemMeta(meta);
                return;
            }
        }
    }

    /**
     * Apply both the CMD and the matching equippable component to a pants meta.
     * 1.21.4 leather_leggings rendering uses the equippable model ref, so both
     * must move together when the wet/messy state changes.
     */
    private static void setPantsState(ItemMeta meta, int cmd, String equipmentId) {
        meta.setCustomModelData(cmd);
        if (equipmentId != null) {
            EquippableComponent equip = meta.getEquippable();
            equip.setSlot(EquipmentSlot.LEGS);
            equip.setModel(NamespacedKey.minecraft(equipmentId));
            meta.setEquippable(equip);
        }
    }

    private static String pantsEquipmentIdForCmd(int cmd) {
        switch (cmd) {
            case 626015: return "pants";
            case 626016: return "pants_wet";
            case 626017: return "pants_mess";
            case 626018: return "pants_wetmess";
            default: return null;
        }
    }
}
