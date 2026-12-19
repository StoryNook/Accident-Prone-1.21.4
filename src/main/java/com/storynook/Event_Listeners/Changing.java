package com.storynook.Event_Listeners;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import javax.swing.text.html.parser.Entity;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.components.EquippableComponent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitRunnable;

import com.storynook.PlaySounds;
import com.storynook.Plugin;
import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.items.CustomItemCheck;
import com.storynook.items.underwear;
import com.storynook.items.CustomItemCoolDown;
import com.storynook.nanny.Capability;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyManager;
import com.storynook.nanny.NannyPolicy;

public class Changing implements Listener{
    static HashMap<UUID, Boolean> Justchanged = new HashMap<>();
    static HashMap<UUID, Double> distanceinBlocks = new HashMap<>();

    private static Plugin plugin;
    public Changing(Plugin plugin) {
        this.plugin = plugin;
    }

    /**
     * 1.21.4 migration: maps known armor CustomModelData values to their
     * vanilla equippable model id. Used to lazy-stamp items created before
     * Wave 3 of the migration so they render correctly when worn.
     *
     * Source: tools/migration/equipment-definitions.json (kept in sync by hand —
     * only for non-design armour; design CMDs come from DesignRegistry).
     */
    private static final java.util.Map<Integer, String> ARMOR_CMD_TO_EQUIPMENT_ID = java.util.Map.ofEntries(
        java.util.Map.entry(626001, "diapers_thick"),
        java.util.Map.entry(626002, "undies"),
        java.util.Map.entry(626003, "pull-up"),
        java.util.Map.entry(626009, "diaper"),
        java.util.Map.entry(626015, "pants"),
        java.util.Map.entry(626016, "pants_wet"),
        java.util.Map.entry(626017, "pants_mess"),
        java.util.Map.entry(626018, "pants_wetmess"),
        java.util.Map.entry(626022, "diaper_wet"),
        java.util.Map.entry(626023, "diaper_mess"),
        java.util.Map.entry(626024, "diaper_wetmess"),
        java.util.Map.entry(626025, "diapers_thick_wet"),
        java.util.Map.entry(626026, "diapers_thick_mess"),
        java.util.Map.entry(626027, "diapers_thick_wetmess"),
        java.util.Map.entry(626028, "pull-up_wet"),
        java.util.Map.entry(626029, "pull-up_mess"),
        java.util.Map.entry(626030, "pull-up_wetmess"),
        java.util.Map.entry(626031, "undies_wet"),
        java.util.Map.entry(626032, "undies_mess"),
        java.util.Map.entry(626033, "undies_wetmess")
    );

    /**
     * Lookup the equippable model id for a known armor CMD, or null if the
     * CMD is not a known armor item (e.g. inventory icon, non-armor custom
     * item). Design CMDs are answered by DesignRegistry.
     */
    public static String equipmentIdForCmd(int cmd) {
        String id = ARMOR_CMD_TO_EQUIPMENT_ID.get(cmd);
        if (id != null) return id;
        // Registered designs (data-driven, with fallback to the default design's model).
        return com.storynook.DesignRegistry.equipmentIdForCmd(cmd);
    }

    /**
     * Idempotently stamp the equippable component on a stack whose CMD is a
     * known armor CMD but whose equippable component has not yet been set
     * (e.g. items created in player inventories before the 1.21.4 migration).
     * No-op if the stack is null, has no CMD, already has equippable, or its
     * CMD is not in the armor map.
     */
    public static void stampEquippableIfArmorCMD(ItemStack stack) {
        if (stack == null) return;
        ItemMeta meta = stack.getItemMeta();
        if (meta == null || !meta.hasCustomModelData() || meta.hasEquippable()) return;
        String equipId = ARMOR_CMD_TO_EQUIPMENT_ID.get(meta.getCustomModelData());
        if (equipId == null) return;
        EquippableComponent equip = meta.getEquippable();
        equip.setSlot(EquipmentSlot.LEGS);
        equip.setModel(NamespacedKey.minecraft(equipId));
        meta.setEquippable(equip);
        stack.setItemMeta(meta);
    }


    // @EventHandler
    // public void onPlayerInteractWithEntity(PlayerInteractEntityEvent event) {
    //     if (event.getRightClicked() instanceof Player) {

    //         Player actor = event.getPlayer();
    //         Player target = (Player) event.getRightClicked();
        
    //         if (target instanceof Player){
    //             int rightclicktimes = plugin.rightclickCount.getOrDefault(actor.getUniqueId(), 0);
    //             PlayerStats targetStats = plugin.getPlayerStats(target.getUniqueId());
    //             ItemStack item = actor.getInventory().getItemInMainHand();
    //             if (targetStats != null && targetStats.getOptin()) {
    //                 if (targetStats != null && targetStats.isCaregiver(actor.getUniqueId(), true)) {
    //                     if (item != null && item.getType() != Material.AIR) {
    //                         ItemMeta meta = item.getItemMeta();
    //                         if (meta != null && meta.hasCustomModelData()) {
    //                             int customModelData = item.getItemMeta().getCustomModelData();
    //                             if (item.getType() == Material.CLOCK) {
                                    
    //                                 Hypno.HypnoInteract(actor, target);
    //                                 return;
    //                             }
    //                             if (item == null || !item.hasItemMeta() || !item.getItemMeta().hasCustomModelData()) {
    //                                 return;
    //                             }
    //                             if (!CustomItemCheck.VailidUnderwear(item)) {
    //                                 return;
    //                             }
    //                             rightclicktimes++;
    //                             if (rightclicktimes > 1) {
    //                                 // rightclicktimes = 1;
    //                                 plugin.rightclickCount.put(actor.getUniqueId(), rightclicktimes);
    //                                 return;
    //                             }
    //                             else if (rightclicktimes == 1){
    //                                 plugin.firstimeran.put(actor.getUniqueId(), true);
    //                                 plugin.rightclickCount.put(actor.getUniqueId(), rightclicktimes);
    //                                 // playAudio(actor, customModelData, targetStats.getUnderwearType());
    //                                 handleRightClickHold(actor, target, true, customModelData, targetStats.getUnderwearType());
    //                             }
    //                             else {
    //                                 return;
    //                             }
    //                         }
    //                     }
    //                     if (item != null && item.getType() == Material.AIR && actor.isSneaking()) {
    //                         rightclicktimes++;
    //                         if (rightclicktimes > 1) {
    //                             // rightclicktimes = 1;
    //                             plugin.rightclickCount.put(actor.getUniqueId(), rightclicktimes);
    //                             return;
    //                         }
    //                         else if (rightclicktimes == 1){
    //                             plugin.firstimeran.put(actor.getUniqueId(), true);
    //                             plugin.rightclickCount.put(actor.getUniqueId(), rightclicktimes);
    //                             plugin.CheckLittles(actor, targetStats, target);
    //                         }
    //                         else {
    //                             return;
    //                         }
    //                     }
    //                 }
    //             }
    //         }
    //     }
    // }
            
    // @EventHandler
    // public void onPlayerInteract(PlayerInteractEvent event) {
    //     Player actor = event.getPlayer();
    //     PlayerStats Stats = plugin.getPlayerStats(actor.getUniqueId());
    //     ItemStack itemInHand = actor.getInventory().getItemInMainHand();
    //     if (itemInHand != null && itemInHand.getType() != Material.AIR) {
    //         ItemMeta meta = itemInHand.getItemMeta();
    //         if (meta != null && meta.hasCustomModelData()) {
    //             int rightclicktimes = plugin.rightclickCount.getOrDefault(actor.getUniqueId(), 0);
    //             int customModelData = meta.getCustomModelData();
    //             if (customModelData == 626007) {
    //                 event.setCancelled(true); // Cancel the interaction
    //                 if (Stats.getOptin() && Stats.getLayers() < 4) {
    //                     //Cooldown
    //                     CustomItemCoolDown cooldown = new CustomItemCoolDown();
    //                     if(cooldown.cooldown.contains(actor.getUniqueId())){
    //                         return;
    //                     }
    //                     cooldown.Cooldown(actor, 5);

    //                     int maxLayers = 0;
    //                     switch(Stats.getUnderwearType()) {
    //                         case 0: maxLayers = 1; break;
    //                         case 1: maxLayers = 2; break;
    //                         case 2: maxLayers = 3; break;
    //                         case 3: maxLayers = 4; break;
    //                         default: return;
    //                     }
    //                     if (Stats.getLayers() >= maxLayers) {
    //                         actor.sendMessage(ChatColor.RED + "You cannot add more layers with your current underwear.");
    //                         return;
    //                     }
    //                     if (Stats.getDiaperWetness() >= 100) {
    //                         actor.sendMessage(ChatColor.RED + "It's a little too late for that, don't you think?");
    //                         return;
    //                     }
    //                     Stats.setLayers(Stats.getLayers() + 1);
    //                     actor.sendMessage(ChatColor.GREEN + "Added a layer! Current layers: " + Stats.getLayers());

    //                     if (itemInHand.getAmount() > 1) {
    //                         itemInHand.setAmount(itemInHand.getAmount() - 1);
    //                     } else {
    //                         actor.getInventory().setItemInMainHand(null);
    //                     }
    //                 }
    //                 return; // Exit the method to prevent further execution
    //             }
    //             else if(CustomItemCheck.VailidUnderwear(itemInHand)){
    //                 if (event.getAction().name().contains("RIGHT_CLICK")) {
    //                     if (itemInHand == null || !itemInHand.hasItemMeta() || !itemInHand.getItemMeta().hasCustomModelData()) {
    //                         plugin.rightclickCount.put(actor.getUniqueId(), 0);
    //                         plugin.firstimeran.put(actor.getUniqueId(), false);
    //                         return;
    //                     } else if (Stats.getHardcore()) {
    //                         actor.sendMessage("You are in HardCore mode. You should ask a caregiver for help.");
    //                         return;
    //                     }
    //                     else if (!Stats.getOptin()) {
    //                         return;
    //                     }
    //                     else {
    //                         rightclicktimes++;
    //                         if (rightclicktimes > 1) {
    //                             plugin.rightclickCount.put(actor.getUniqueId(), rightclicktimes);
    //                             return;
    //                         }
    //                         else if (rightclicktimes == 1){
    //                             plugin.firstimeran.put(actor.getUniqueId(), true);
    //                             plugin.rightclickCount.put(actor.getUniqueId(), rightclicktimes);
    //                             // playAudio(actor, customModelData, Stats.getUnderwearType());
    //                             handleRightClickHold(actor, null, false, customModelData, Stats.getUnderwearType());
    //                         }
    //                         else {
    //                             return;
    //                         }
    //                     }
    //                 }
    //             }
                
    //         }
    //         else if (itemInHand.getType() == Material.CLOCK) {
    //             Hypno.HypnoInteract(actor, null);
    //         }
    //     }
    // }
            
    public static void handleRightClickHold(Player actor, Player target, boolean isCaregiverInteraction, int totype, int fromtype) {
        // Phase 5a: caregiver-blocking gate. If the target's Nanny has
        // BLOCK_CAREGIVERS permission and the actor is not the Nanny's owner,
        // cancel the interaction.
        try {
            if (target != null && actor != null && actor != target) {
                NannyManager mgr = plugin.getNannyManager();
                if (mgr != null) {
                    java.util.UUID actorUUID = actor.getUniqueId();
                    for (NannyData data : mgr.getAllNannies().values()) {
                        boolean isLittle = data.getOwnerUUID().equals(target.getUniqueId())
                                || data.getLittles().contains(target.getUniqueId());
                        if (!isLittle) continue;
                        if (!NannyPolicy.allows(data, Capability.BLOCK_CAREGIVERS)) continue;
                        if (!data.getOwnerUUID().equals(actorUUID)) {
                            actor.sendMessage(org.bukkit.ChatColor.RED + "["
                                    + data.getName() + "] Only " + data.getName()
                                    + " or her owner may change this little.");
                            return;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            // never break the change pipeline on a policy lookup failure
        }
        if (!isCaregiverInteraction && refuseSelfChange(actor)) {
            plugin.rightclickCount.put(actor.getUniqueId(), 0);
            plugin.firstimeran.put(actor.getUniqueId(), false);
            return;
        }
        playAudio(actor, totype, fromtype);
        if (plugin.rightclickCount.get(actor.getUniqueId()) > 0 && plugin.firstimeran.get(actor.getUniqueId())) {
            plugin.firstimeran.put(actor.getUniqueId(), false);
            BossBar bossBar = Bukkit.createBossBar(ChatColor.GREEN + "Changing", BarColor.BLUE, BarStyle.SOLID);
            bossBar.addPlayer(actor);
            bossBar.setProgress(0.0); // Start with progress 0 (empty)

            int timeLeft; // Time in seconds

            if (isCaregiverInteraction && target != null) {
                PlayerStats stats = plugin.getPlayerStats(target.getUniqueId());
                timeLeft = stats.getDiaperFullness() > 50 ? 5 : 3;
            }
            else{
                PlayerStats stats = plugin.getPlayerStats(actor.getUniqueId());
                timeLeft = (int) Math.min(10, Math.max(5, stats.getDiaperFullness() * 0.1));
            }

            // Speed boost: 33% faster when the little is on a changing table.
            UUID littleId = (isCaregiverInteraction && target != null)
                ? target.getUniqueId() : actor.getUniqueId();
            if (plugin.getChangingTableRegistry() != null
                && plugin.getChangingTableRegistry().isLittleOnTable(littleId)) {
                timeLeft = (int) Math.max(1, Math.round(timeLeft * 0.667));
            }
            // Hypermess slowdown: little is mounted on a hypermess seat -> longer change.
            Player slowdownTarget = (isCaregiverInteraction && target != null) ? target : actor;
            if (plugin.getHypermessManager() != null
                && plugin.getHypermessManager().isStuck(slowdownTarget)) {
                double mult = ((Number) plugin.getGlobalConfig()
                    .getOrDefault("Hypermess_Change_Multiplier", 3.0)).doubleValue();
                timeLeft = (int) Math.max(1, Math.round(timeLeft * mult));
            }

            final int finalTimeLeft = timeLeft;
            BukkitRunnable task = new BukkitRunnable() {
                private int ticksLeft = 20 * finalTimeLeft; // Convert seconds to ticks
                @Override
                public void run() {
                    if (isCaregiverInteraction && target != null) {
                        Player caregiver = (Player) actor;
                        Location senderLocation = caregiver.getLocation();
                        Location targetLocation = target.getLocation();
                
                        // Check the distance between the sender and the target player
                        double distance = (!caregiver.isOnline() || !target.isOnline()
                                || senderLocation.getWorld() != targetLocation.getWorld())
                                ? Double.MAX_VALUE : senderLocation.distance(targetLocation);
                        distanceinBlocks.put(actor.getUniqueId(), distance);
                    }
                    if (ticksLeft <= 0) {
                        bossBar.removePlayer(actor);
                        handleInteraction(actor, target, isCaregiverInteraction);
                        stopAudio(actor, totype, fromtype);
                        plugin.rightclickCount.put(actor.getUniqueId(), 0);
                        this.cancel();
                    } else {
                        ItemStack item = actor.getInventory().getItemInMainHand();
                        if (item == null || !item.hasItemMeta() || !CustomItemCheck.VailidUnderwear(item) || (isCaregiverInteraction && distanceinBlocks.get(actor.getUniqueId()) > 3)) {
                            plugin.rightclickCount.put(actor.getUniqueId(), 0);
                            bossBar.removePlayer(actor);
                            stopAudio(actor,totype, fromtype);
                            this.cancel();
                        }
                        ticksLeft--;
                        double progress = (double) ticksLeft / (20 * finalTimeLeft);
                        bossBar.setProgress(progress);
                    }
                }
            };

            task.runTaskTimer(plugin, 0L, 1L); // Run every tick
        }
    }

    public void commandChange(Player target, int totype, int fromtype) {
        playAudio(target, totype, fromtype);
        int timeLeft; // Time in seconds
        PlayerStats stats = plugin.getPlayerStats(target.getUniqueId());
        timeLeft = stats.getDiaperFullness() > 50 ? 5 : 3;

        if (plugin.getChangingTableRegistry() != null
            && plugin.getChangingTableRegistry().isLittleOnTable(target.getUniqueId())) {
            timeLeft = (int) Math.max(1, Math.round(timeLeft * 0.667));
        }
        if (plugin.getHypermessManager() != null
            && plugin.getHypermessManager().isStuck(target)) {
            double mult = ((Number) plugin.getGlobalConfig()
                .getOrDefault("Hypermess_Change_Multiplier", 3.0)).doubleValue();
            timeLeft = (int) Math.max(1, Math.round(timeLeft * mult));
        }

        final int finalTimeLeft = timeLeft;
        BukkitRunnable task = new BukkitRunnable() {
            private int ticksLeft = 20 * finalTimeLeft; // Convert seconds to ticks
            @Override
            public void run() {

                if (ticksLeft <= 0) {
                    stopAudio(target, totype, fromtype);
                    target.sendMessage(ChatColor.GREEN + "You got changed and cleaned!");
                    distributeUsedItems(target, target, stats);
                    ItemStack diaper = new ItemStack(Material.SLIME_BALL, 1);
                    ItemMeta meta = diaper.getItemMeta();
                    meta.setDisplayName("Thick Diaper");
                    meta.setCustomModelData(626003);
                    EquippableComponent equip = meta.getEquippable();
                    equip.setSlot(EquipmentSlot.LEGS);
                    equip.setModel(NamespacedKey.minecraft("pull-up"));
                    meta.setEquippable(equip);
                    diaper.setItemMeta(meta);
                    com.storynook.nanny.SelfChangeGuard.exempt(() -> resetAndUpdateStats(stats, diaper, target, target));   // console command
                    if (plugin != null && plugin.getHypermessManager() != null) {
                        plugin.getHypermessManager().unstick(target);
                    }
                    this.cancel();
                } else {
                    ticksLeft--;
                }
            }
        };

        task.runTaskTimer(plugin, 0L, 1L); // Run every tick
    }

    private static void playAudio(Player player, int totype, int fromtype) {
        if ((totype == 626002 && fromtype != 0) || fromtype != 0) {
            PlaySounds.playsounds(player, "changing", 5, 1.0, 0.2, true);
        }
    }

    private static void stopAudio(Player player, int totype, int fromtype) {
        if ((totype == 626002 && fromtype != 0) || fromtype !=0) {
            PlaySounds.stopSounds(player);
        }
    }
    private static final java.util.Map<UUID, Long> lockedNotified = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * A little cannot change their own protection while it is locked (the "Armor Lock" flag in her
     * menu, the timed lock a repeated self change sets) or while they serve a diaper punishment,
     * unless she has said yes (change_self). Checked where a self change starts and where it
     * completes; told to the little once per 15 seconds. Returns true when refused.
     */
    private static boolean refuseSelfChange(Player actor) {
        String why = null;
        try {
            PlayerStats st = plugin.getPlayerStats(actor.getUniqueId());
            com.storynook.nanny.NannyData locker = com.storynook.nanny.SelfChangeWiring.refusingNanny(plugin, actor);
            if (st != null && st.isDiaperPunishment()) {
                why = "You are serving a diaper punishment, so you cannot change yourself.";
            } else if (locker != null) {
                why = "[" + locker.getName() + "] Your protection is locked. Ask " + locker.getName() + " to change you.";
            }
        } catch (Throwable t) {
            return false;   // never break the change pipeline on a lookup failure
        }
        if (why == null) return false;
        long now = System.currentTimeMillis();
        Long last = lockedNotified.get(actor.getUniqueId());
        if (last == null || now - last > 15_000L) {
            lockedNotified.put(actor.getUniqueId(), now);
            actor.sendMessage(ChatColor.RED + why);
        }
        return true;
    }

    private static void handleInteraction(Player actor, Player target, boolean isCaregiverInteraction) {
        if (!isCaregiverInteraction) {
            target = actor;
            if (refuseSelfChange(actor)) return;   // locked while the timer ran
        }
        PlayerStats stats = plugin.getPlayerStats(target.getUniqueId());
        ItemStack item = actor.getInventory().getItemInMainHand();

        if (CustomItemCheck.VailidUnderwear(item)) {
            // Capture pre-change stat values for the change_on_table ctx —
            // applyChange() zeroes wetness/fullness, so reading them after the
            // change would produce ctx{wetness:0, fullness:0} and the bus's
            // state predicate (wet > 0 || full > 0) would always be false.
            int preWetness  = (int) stats.getDiaperWetness();
            int preFullness = (int) stats.getDiaperFullness();
            int preBladder  = (int) stats.getBladder();
            int preBowels   = (int) stats.getBowels();
            int preHyd      = (int) stats.getHydration();

            // Remove or decrement the item the actor is holding
            decrementItem(actor, item);
            // Logic to provide items based on wetness and fullness
            distributeUsedItems(actor, target, stats);

            // Reset and update target-side stats. A little changing themselves is reported to their
            // Nanny's rule by PlayerStats.applyUnderwear (SelfChangeGuard); a caregiver's change is exempt.
            if (actor == target) applyChangeAsOwn(target, item);
            else applyChange(target, item);
            if (com.storynook.debug.TestEvents.isEnabled()) {
                com.storynook.debug.TestEvents.event("change",
                        com.storynook.debug.TestNames.of(target),
                        "by", actor == target ? "self" : "player",
                        "actor", com.storynook.debug.TestNames.of(actor));
            }

            if (actor == target) {
                actor.sendMessage(ChatColor.GREEN + "You got changed and cleaned!");
            }
            else if(actor != target){
                actor.sendMessage(ChatColor.GREEN + "You changed: " + target.getName());
                target.sendMessage(ChatColor.GREEN + "You were changed by: " + actor.getName() + " Be sure to thank them!");
            }

            // Fire change_on_table integration if the little is on a changing table.
            if (plugin.getChangingTableRegistry() != null
                    && plugin.getChangingTableRegistry().isLittleOnTable(target.getUniqueId())) {
                java.util.Map<String, Object> ctx = new java.util.HashMap<>();
                ctx.put("wetness",   preWetness);
                ctx.put("fullness",  preFullness);
                ctx.put("bladder",   preBladder);
                ctx.put("bowels",    preBowels);
                ctx.put("hydration", preHyd);
                plugin.getIntegrationsBus().fire(actor,
                    com.storynook.Integrations.events.ActionId.CHANGE_ON_TABLE, target, ctx);
            }
        } else{
            if (item == null || !item.hasItemMeta() || !item.getItemMeta().hasCustomModelData()) {
                return;
            }
        }
    }

    /**
     * Builds the soiled-diaper item-stack representing what {@code target} was
     * wearing just BEFORE a change happens (call this before {@link #applyChange},
     * which zeroes wetness/fullness). Returns null if the pre-change state was
     * clean (nothing to stash). Delegates to the existing {@code underwear.create*}
     * factory methods so player-side change flow and Nanny-side autonomous change
     * produce identical items — same CMD, same metadata (worn-by, soiling values,
     * rash points), same icon in inventory.
     *
     * @param target       the little who was just changed (used as the "owner"
     *                     tag on the produced item)
     * @param underwearType pre-change underwear type (0=undies, 1=pull-up,
     *                     2=diaper, 3=thick diaper)
     * @param wetness      pre-change wetness (0-100)
     * @param fullness     pre-change fullness (0-100)
     * @param rashPoints   pre-change rash points (carried over as the
     *                     "timeworn" param to the factory; the factories use
     *                     it to stamp rash effects)
     * @return a freshly-built ItemStack, or {@code null} if there was nothing
     *         soiled to stash.
     */
    public static ItemStack createDirtyDiaperItem(Player target, int underwearType,
                                                  int wetness, int fullness, int rashPoints) {
        if (target == null) return null;
        // Dispatch mirrors the player-side flow at the bottom of this file's
        // handleInteraction (lines ~494). Keep these branches aligned.
        if (fullness > 0 && underwearType > 0) {
            return com.storynook.items.underwear.createStinkyDiaper(target, wetness, fullness, rashPoints);
        } else if (wetness > 0 && underwearType == 1) {
            return com.storynook.items.underwear.createWetPullup(target, wetness, fullness, rashPoints);
        } else if (wetness > 0 && underwearType == 2) {
            return com.storynook.items.underwear.createWetDiaper(target, wetness, fullness, rashPoints);
        } else if (wetness > 0 && underwearType == 3) {
            return com.storynook.items.underwear.createWetThickDiaper(target, wetness, fullness, rashPoints);
        } else if (wetness >= 100 && fullness >= 100) {
            return com.storynook.items.underwear.createWetANDDirtyUndies(target, wetness, fullness, rashPoints);
        } else if (wetness >= 100 && underwearType == 0) {
            return com.storynook.items.underwear.createWetUndies(target, wetness, fullness, rashPoints);
        } else if (fullness >= 100 && underwearType == 0) {
            return com.storynook.items.underwear.createDirtyUndies(target, wetness, fullness, rashPoints);
        }
        return null;
    }

    /**
     * What a removed diaper or underwear turns into when it is NOT soiled enough for
     * {@link #createDirtyDiaperItem}: the plain clean item of its type (the same item the player
     * flow hands back), so nothing vanishes. Null when the item is a soiled one or unknown.
     */
    public static ItemStack createCleanReturnItem(int underwearType, int wetness, int fullness) {
        switch (com.storynook.nanny.RemovedItemKind.classify(underwearType, wetness, fullness)) {
            case CLEAN_UNDIES: return com.storynook.items.underwear.Underwear();
            case CLEAN_PULLUP: return com.storynook.items.underwear.Pullup();
            case CLEAN_DIAPER: return com.storynook.items.underwear.Diaper();
            case CLEAN_THICK_DIAPER: return com.storynook.items.underwear.ThickDiaper();
            default: return null;
        }
    }

    /**
     * Tracks littles currently in a Nanny-driven timed change. Keyed by little
     * UUID — at most one Nanny may change a given little at a time. Cleared
     * by the timer on both success and cancellation paths.
     */
    private static final java.util.Set<UUID> nannyChangeInFlight =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** True if a Nanny-driven timed change is in progress for this little. */
    public static boolean isNannyChangeInProgress(UUID littleId) {
        return littleId != null && nannyChangeInFlight.contains(littleId);
    }

    /**
     * Nanny-side timed change flow. Mirrors the caregiver right-click flow
     * (boss bar + per-tick changing sound + fuller-diapers-take-longer
     * scaling + changing-table speed boost) but without an actor-held item —
     * the clean diaper is supplied directly from the Nanny's inventory.
     *
     * <p>Cancels if the little disconnects, dies, leaves the world, or walks
     * &gt; 3 blocks from the Nanny during the timer. On completion calls
     * {@link #applyChange}; the supplied {@code onSuccess} runs immediately
     * after to handle soiled-item stash, armor relock, event logging, etc.
     *
     * <p>The boss bar is shown to the little (they're the one being changed),
     * and the changing sound plays at the little's position.
     *
     * @return false if a change was already in flight for this little (caller
     *         should treat as "still working" — onCancel will NOT run), true
     *         if the timer was started
     */
    public static boolean startNannyTimedChange(org.bukkit.entity.Entity nannyEntity,
                                                Player little,
                                                ItemStack cleanDiaper,
                                                Runnable onSuccess,
                                                Runnable onCancel) {
        if (little == null || cleanDiaper == null || plugin == null) return false;
        UUID littleId = little.getUniqueId();
        if (!nannyChangeInFlight.add(littleId)) return false;

        PlayerStats stats = plugin.getPlayerStats(littleId);
        if (stats == null) {
            nannyChangeInFlight.remove(littleId);
            return false;
        }

        // Nanny is the slowest of the three change paths (player self-change
        // is 5–10s, player caregiver is 3–5s). Messy (fullness) dominates the
        // scaling — incentive for the Nanny to put the little on a changing
        // table, which collapses duration back to the caregiver range.
        //   base                = 8s (Nanny is just slower)
        //   + fullness * 0.10s  = 0..10s of extra "messy work"
        //   + wetness  * 0.03s  = 0..3s of extra "wet work"
        //   total range         = 8..21s
        //   on changing table   = × 0.33, floor 3s -> 3..7s (back to normal)
        int baseSec        = 8;
        int fullnessExtra  = (int) Math.round(stats.getDiaperFullness() * 0.10);
        int wetnessExtra   = (int) Math.round(stats.getDiaperWetness()  * 0.03);
        int timeLeft       = Math.min(25, baseSec + fullnessExtra + wetnessExtra);

        if (plugin.getChangingTableRegistry() != null
                && plugin.getChangingTableRegistry().isLittleOnTable(littleId)) {
            timeLeft = (int) Math.max(3, Math.round(timeLeft * 0.33));
        }

        BossBar bossBar = Bukkit.createBossBar(
                ChatColor.LIGHT_PURPLE + "Being changed", BarColor.PINK, BarStyle.SOLID);
        bossBar.addPlayer(little);
        bossBar.setProgress(0.0);

        PlaySounds.playsounds(little, "changing", 5, 1.0, 0.2, true);

        final int totalTicks = 20 * timeLeft;
        new BukkitRunnable() {
            private int ticksLeft = totalTicks;
            @Override
            public void run() {
                if (!little.isOnline() || little.isDead()) {
                    cancelChange();
                    return;
                }
                if (nannyEntity == null || !nannyEntity.isValid()) {
                    cancelChange();
                    return;
                }
                if (!little.getWorld().equals(nannyEntity.getWorld())
                        || little.getLocation().distanceSquared(nannyEntity.getLocation()) > 9.0) {
                    cancelChange();
                    return;
                }
                if (ticksLeft <= 0) {
                    completeChange();
                    return;
                }
                ticksLeft--;
                bossBar.setProgress(1.0 - ((double) ticksLeft / totalTicks));
            }
            private void completeChange() {
                cleanupUI();
                nannyChangeInFlight.remove(littleId);
                applyChange(little, cleanDiaper);
                if (onSuccess != null) onSuccess.run();
                releaseFromTableIfSeated();
                this.cancel();
            }
            private void cancelChange() {
                cleanupUI();
                nannyChangeInFlight.remove(littleId);
                if (onCancel != null) onCancel.run();
                releaseFromTableIfSeated();
                this.cancel();
            }
            /**
             * If the little was laid on a changing table for this Nanny change,
             * stand them back up now. Only the Nanny path calls
             * startNannyTimedChange, so player-side lay-downs (which release on
             * sneak-exit) are unaffected.
             */
            private void releaseFromTableIfSeated() {
                if (plugin.getChangingTableRegistry() != null
                        && plugin.getChangingTableRegistry().isLittleOnTable(littleId)
                        && plugin.getChangingTableListener() != null) {
                    plugin.getChangingTableListener().releaseLittleFromTable(little);
                }
            }
            private void cleanupUI() {
                try { bossBar.removePlayer(little); } catch (Throwable ignored) {}
                try { PlaySounds.stopSounds(little); } catch (Throwable ignored) {}
            }
        }.runTaskTimer(plugin, 0L, 1L);
        return true;
    }

    /**
     * Performs the diaper-change stat mutation on {@code target} without any
     * actor-side UI (no boss bar, no held-item validation, no distance check,
     * no soiled-item distribution to an actor's inventory). Used by the
     * existing handleInteraction flow (after the boss-bar timer succeeds) and
     * by NannyCareEngine when the Nanny acts autonomously.
     *
     * Reads the new underwearType from cleanDiaper's CustomModelData and
     * resets wetness, fullness, timeWorn, layers via {@link #resetAndUpdateStats}.
     * No-op if any argument is null, target stats are unavailable, or the
     * clean diaper has no CustomModelData.
     */
    public static void applyChange(Player target, ItemStack cleanDiaper) {
        com.storynook.nanny.SelfChangeGuard.exempt(() -> applyChangeAsOwn(target, cleanDiaper));
    }

    /** The change itself; counted as the little's own doing (SelfChangeGuard) unless the caller is exempt. */
    private static void applyChangeAsOwn(Player target, ItemStack cleanDiaper) {
        if (target == null || cleanDiaper == null) return;
        PlayerStats stats = plugin.getPlayerStats(target.getUniqueId());
        if (stats == null) return;
        ItemMeta meta = cleanDiaper.getItemMeta();
        if (meta == null || !meta.hasCustomModelData()) return;
        // 1.21.4 lazy-stamp: legacy items in player inventories (created
        // before Wave 3 of the migration) lack the equippable component.
        // Re-equipping is the primary user-visible touch point, so stamp
        // the component here before the leggings are re-rendered.
        stampEquippableIfArmorCMD(cleanDiaper);
        resetAndUpdateStats(stats, cleanDiaper, target, target);
        if (plugin != null && plugin.getHypermessManager() != null) {
            plugin.getHypermessManager().unstick(target);
        }
    }
            
    private static void distributeUsedItems(Player actor, Player target, PlayerStats stats) {
        // Distribute items according to the target's diaper status

        if(stats.getDiaperFullness() > 0 && stats.getUnderwearType() > 0){ItemStack stinkydiaper = underwear.createStinkyDiaper(target, (int)stats.getDiaperWetness(),(int)stats.getDiaperFullness(),(int) stats.getRashPoints());actor.getInventory().addItem(stinkydiaper);}
        else if(stats.getDiaperWetness() > 0 && stats.getUnderwearType() == 1){ItemStack wetpullup = underwear.createWetPullup(target, (int)stats.getDiaperWetness(),(int)stats.getDiaperFullness(),(int) stats.getRashPoints()); actor.getInventory().addItem(wetpullup);}
        else if(stats.getDiaperWetness() > 0 && stats.getUnderwearType() == 2){ItemStack wetdiaper = underwear.createWetDiaper(target, (int)stats.getDiaperWetness(),(int)stats.getDiaperFullness(),(int) stats.getRashPoints());actor.getInventory().addItem(wetdiaper);}
        else if(stats.getDiaperWetness() > 0 && stats.getUnderwearType() == 3){ItemStack wetthickdiaper = underwear.createWetThickDiaper(target, (int)stats.getDiaperWetness(),(int)stats.getDiaperFullness(),(int) stats.getRashPoints());actor.getInventory().addItem(wetthickdiaper);}
        else if (stats.getDiaperWetness() >= 100 && stats.getDiaperFullness() >= 100){
            ItemStack wetANDdirtyunderwear = underwear.createWetANDDirtyUndies(target, (int)stats.getDiaperWetness(),(int)stats.getDiaperFullness(),(int) stats.getRashPoints());actor.getInventory().addItem(wetANDdirtyunderwear);
        }
        else if(stats.getDiaperWetness() >= 100 && stats.getUnderwearType() == 0){ItemStack wetunderwear = underwear.createWetUndies(target, (int)stats.getDiaperWetness(),(int)stats.getDiaperFullness(),(int) stats.getRashPoints());actor.getInventory().addItem(wetunderwear);}
        else if(stats.getDiaperFullness() >= 100 && stats.getUnderwearType() == 0){ItemStack dirtyunderwear = underwear.createDirtyUndies(target, (int)stats.getDiaperWetness(),(int)stats.getDiaperFullness(),(int) stats.getRashPoints());actor.getInventory().addItem(dirtyunderwear);}
        else if (stats.getDiaperFullness() == 0 && stats.getDiaperWetness() == 0 || stats.getUnderwearType() == 0 && stats.getDiaperWetness() < 100) {
            switch (stats.getUnderwearType()) {
                case 0:
                    actor.getInventory().addItem(underwear.Underwear());
                    break;
                case 1:
                    actor.getInventory().addItem(underwear.Pullup());
                    break;
                case 2:
                    actor.getInventory().addItem(underwear.Diaper());
                    break;
                case 3:
                    actor.getInventory().addItem(underwear.ThickDiaper());
                    break;
                default:
                    break;
            }
        }
    }
            
    private static void decrementItem(Player actor, ItemStack item) {
        // Decrement or remove the item from the actor's inventory

        int currentAmount = item.getAmount();
        if (currentAmount > 1) {
            item.setAmount(currentAmount - 1);
        } else {
            actor.getInventory().setItemInMainHand(null);
        }
    }

    private static void resetAndUpdateStats(PlayerStats stats, ItemStack Underwear, Player target, Player actor) {
        //See if the player is already bound and therefore needs to be freed
        if (stats.getDiaperBondedTo() != null) {
            UUID bondedToUUID = stats.getDiaperBondedTo();

            // Check if the player who was bonded to is online
            Player bondedPlayer = plugin.getServer().getPlayer(bondedToUUID);
            
            if (bondedPlayer != null) {
                // Player is online, remove from their stats directly
                PlayerStats bondedStats = plugin.getPlayerStats(bondedToUUID);
                if (bondedStats != null) {
                    bondedStats.removeMyDiaperBindee(target.getUniqueId());
                }
            } else {
                // Player is offline, need to load their stats file and remove the binding
                File playerFile = plugin.getPlayerFile(bondedToUUID);
                if (playerFile.exists()) {
                    try {
                        FileConfiguration config = YamlConfiguration.loadConfiguration(playerFile);
                        if (config.contains("MyDiaperBindees")) {
                            List<String> boundTo = config.getStringList("MyDiaperBindees");
                            boundTo.remove(target.getUniqueId().toString());
                            config.set("MyDiaperBindees", boundTo);
                            config.save(playerFile);
                        }
                    } catch (IOException e) {
                        plugin.getLogger().warning("Failed to update offline player stats for " + bondedToUUID);
                        e.printStackTrace();
                    }
                }
            }
            
            stats.setDiaperBondedTo(null);
        }
        int customModelData = Underwear.getItemMeta().getCustomModelData();
        // Read the Binding_Diapers configuration value
        boolean bindingDiapers = false;
        UUID itemCraftedUUID = null;
        if (plugin.getGlobalConfig() != null) {
            Object bindingValue = plugin.getGlobalConfig().get("Binding_Diapers");
            if (bindingValue instanceof Boolean) {
                bindingDiapers = (Boolean) bindingValue;
            }
        }
        if (bindingDiapers) {
            ItemMeta meta = Underwear.getItemMeta();
            if (meta != null) {
                NamespacedKey curseKey = new NamespacedKey(plugin, "cursed");
                NamespacedKey uuidKey = new NamespacedKey(plugin, "crafted_by_uuid");
                
                // Check if item is cursed
                boolean isCursed = meta.getPersistentDataContainer().has(curseKey, PersistentDataType.BYTE);
                
                // Check if item was crafted by the current player
                boolean craftedByPlayer = false;
                if (meta.getPersistentDataContainer().has(uuidKey, PersistentDataType.STRING)) {
                    String itemUUID = meta.getPersistentDataContainer().get(uuidKey, PersistentDataType.STRING);
                    if (itemUUID != null) {
                        try {
                            itemCraftedUUID = UUID.fromString(itemUUID);
                            craftedByPlayer = itemCraftedUUID.equals(target.getUniqueId());
                        } catch (IllegalArgumentException e) {
                            // Invalid UUID format
                        }
                    }
                }
                if (isCursed && !craftedByPlayer) {
                    stats.setDiaperBondedTo(itemCraftedUUID);
                    PlayerStats CasterStats = plugin.getPlayerStats(itemCraftedUUID);
                    CasterStats.addMyDiaperBindee(target.getUniqueId());
                }
            }
        }
        // Reset stats and set new underwear type
        stats.setDiaperFullness(0);
        stats.setDiaperWetness(0);
        stats.setRashPoints(0);
        stats.setLayers(0);
        com.storynook.DesignRegistry.DesignDef def = com.storynook.DesignRegistry.findByCleanCmd(customModelData);
        if (def != null) {
            int resolved = com.storynook.DesignGate.resolveDesignOnEquip(
                    plugin, target, def.category, def.designId, def.giveKey);
            stats.applyUnderwear(def.category, resolved);
        }
        Justchanged.put(target.getUniqueId(), true);
        PantsCrafting.equipDiaperArmor(target, true, false);
        plugin.manageParticleEffects(target);
    }
}
