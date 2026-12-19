package com.storynook;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import com.storynook.AccidentsANDWanrings.HandleAccident;
import com.storynook.menus.SettingsMenu;
import com.storynook.Commands.Give;
import com.storynook.Commands.Laydown;
import com.storynook.Event_Listeners.Changing;
import com.storynook.Event_Listeners.Toilet;
import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.PlayerStatsManagement.SavePlayerStats;
import com.storynook.Commands.EquipArmor;

import net.md_5.bungee.api.ChatColor;


public class CommandHandler implements CommandExecutor, TabCompleter{
    private Plugin plugin;
    public HashMap<UUID, Boolean> NightVisionToggle = new HashMap<>();
    public CommandHandler(Plugin plugin) {
        this.plugin = plugin;
    }
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
       if (command.getName().equalsIgnoreCase("diaperreload")) {
            if(sender instanceof Player && !sender.hasPermission("accidentprone.reload") && !sender.isOp()){
                sender.sendMessage(ChatColor.RED + "You do not have permission to use this command.");
                return true;
            }
                try {
                    sender.sendMessage(ChatColor.GOLD + "Reloading Diaper Plugin...");
                    
                    // Save current player data
                    for (Player player : Bukkit.getOnlinePlayers()) {
                        SavePlayerStats.savePlayerStats(player);
                    }
                    
                    // Reload config
                    plugin.reloadConfig();

                    // Reload any other configuration files
                    plugin.mergeConfigFiles("config.yml");
                    plugin.mergeConfigFiles("sounds.yml");
                    plugin.mergeConfigFiles("messages.yml");
                    plugin.mergeConfigFiles("HyponosisWords.yml");
                    if (plugin.getPlayerEffects() != null) {
                        plugin.getPlayerEffects().reloadSettings();
                    }
                    plugin.mergeConfigFiles("nanny_messages.yml");
                    plugin.mergeConfigFiles("nanny_personalities.yml");

                    // Reload sounds
                    plugin.loadSounds();

                    plugin.loadHypnoWordsConfig();

                    plugin.loadGlobalConfig();
                    plugin.startAutosave();

                    plugin.mergeConfigFiles("integrations.yml");
                    plugin.mergeConfigFiles("design_availability.yml");
                    plugin.loadIntegrationsConfig();
                    if (plugin.getIntegrationsBus() != null) {
                        plugin.getIntegrationsBus().clearAllCooldowns();
                    }

                    if (plugin.getNannyManager() != null) {
                        plugin.getNannyManager().setMembershipProvider(plugin.buildMembershipProvider());
                    }

                    // Flush the changing-table inventory cache so the next open
                    // re-reads fresh YAML state.
                    if (plugin.getChangingTableInventoryManager() != null) {
                        plugin.getChangingTableInventoryManager().clearCache();
                    }

                    // Re-read nanny YAML files now that the merge has updated them
                    if (plugin.getNannyManager() != null
                            && plugin.getNannyManager().getChatEngine() != null) {
                        plugin.getNannyManager().getChatEngine().reload();
                    }

                    // Drop any live hypermess seats so they don't outlive
                    // the config reload (re-spawned on the next tick if the
                    // player's persisted flag is still true).
                    if (plugin.getHypermessManager() != null) {
                        plugin.getHypermessManager().shutdown();
                    }

                    // Reload player data
                    for (Player player : Bukkit.getOnlinePlayers()) {
                        plugin.loadPlayerStats(player);
                    }
                    
                    sender.sendMessage(ChatColor.GREEN + "Diaper Plugin has been reloaded successfully!");
                } catch (Exception e) {
                    sender.sendMessage(ChatColor.RED + "Error while reloading: " + e.getMessage());
                    e.printStackTrace();
                }

            return true;
       }
       if (command.getName().equalsIgnoreCase("welcomebook") && sender instanceof Player) {
            Player player = (Player) sender;
            TutorialBook tutorialBook = new TutorialBook(plugin);
            tutorialBook.giveWelcomeBook(player);

            return true;
        }
       if (command.getName().equalsIgnoreCase("pottyhelp")) {
            if (!(sender instanceof org.bukkit.entity.Player)) {
                sender.sendMessage(org.bukkit.ChatColor.RED + "Players only.");
                return true;
            }
            org.bukkit.entity.Player p = (org.bukkit.entity.Player) sender;
            com.storynook.PlayerStatsManagement.PlayerStats stats = plugin.getPlayerStats(p.getUniqueId());
            if (stats == null) { p.sendMessage(org.bukkit.ChatColor.RED + "Stats not loaded yet."); return true; }
            boolean target;
            if (args.length >= 1 && args[0].equalsIgnoreCase("on")) target = true;
            else if (args.length >= 1 && args[0].equalsIgnoreCase("off")) target = false;
            else target = !stats.getPottyHelp();
            stats.setPottyHelp(target);
            com.storynook.PlayerStatsManagement.SavePlayerStats.savePlayerStats(p);
            p.sendMessage(org.bukkit.ChatColor.GREEN + "Potty help "
                + (target ? "enabled" : "disabled")
                + ". (Your Nanny's owner must also enable Potty Escort.)");
            return true;
        }
       if (command.getName().equalsIgnoreCase("settings") && sender instanceof Player) {
            Player player = (Player) sender;
            SettingsMenu.OpenSettings(player, plugin);

            return true;
        }   
        if (command.getName().equalsIgnoreCase("pee")) {
            Player player;
            if (sender instanceof Player) {
                player = (Player) sender;
            } else if (sender instanceof org.bukkit.command.ConsoleCommandSender
                    || sender instanceof org.bukkit.command.RemoteConsoleCommandSender) {
                if (args.length < 1) {
                    sender.sendMessage("Usage from console: /pee <player>");
                    return true;
                }
                player = plugin.getServer().getPlayer(args[0]);
                if (player == null) { sender.sendMessage("Player not found."); return true; }
            } else {
                return true;
            }
            if (plugin.getDiaperPunishment() != null && plugin.getDiaperPunishment().isBlocked(player)) {
                plugin.getDiaperPunishment().recordViolation(player);
                player.sendMessage(org.bukkit.ChatColor.RED + "Your Nanny says you're not allowed.");
                return true;
            }
            PlayerStats stats = plugin.getPlayerStats(player.getUniqueId());
            if (stats.getBladder() > 10) {
                if (plugin.isOnToilet(player.getUniqueId())) {
                    int preBladder = (int) stats.getBladder();
                    Toilet.relieveOnToilet(stats, true);
                    plugin.resetPottyAccidentStreak(stats.getPlayerUUID());
                    Toilet.fireToiletReaction(plugin, player);
                    if (plugin.getIntegrationsBus() != null) {
                        java.util.Map<String,Object> ctx = new java.util.HashMap<>();
                        ctx.put("bladder", preBladder);
                        ctx.put("bowels", (int) stats.getBowels());
                        ctx.put("stat", "bladder");
                        plugin.getIntegrationsBus().fire(player,
                                com.storynook.Integrations.events.ActionId.TOILET_RELIEF, null, ctx);
                    }
                    com.storynook.nanny.PermissionWiring.onToiletUsed(plugin, player);
                    com.storynook.nanny.NannyAwarenessHelper.onToiletSuccess(plugin, player, /* isBladder= */ true);
                } else {
                    HandleAccident.handleAccident(true, player, true, "Peeing_Self", true);
                }
            }

            return true;
        }
        if (command.getName().equalsIgnoreCase("poop")) {
            Player player;
            if (sender instanceof Player) {
                player = (Player) sender;
            } else if (sender instanceof org.bukkit.command.ConsoleCommandSender
                    || sender instanceof org.bukkit.command.RemoteConsoleCommandSender) {
                if (args.length < 1) {
                    sender.sendMessage("Usage from console: /poop <player>");
                    return true;
                }
                player = plugin.getServer().getPlayer(args[0]);
                if (player == null) { sender.sendMessage("Player not found."); return true; }
            } else {
                return true;
            }
            if (plugin.getDiaperPunishment() != null && plugin.getDiaperPunishment().isBlocked(player)) {
                plugin.getDiaperPunishment().recordViolation(player);
                player.sendMessage(org.bukkit.ChatColor.RED + "Your Nanny says you're not allowed.");
                return true;
            }
            PlayerStats stats = plugin.getPlayerStats(player.getUniqueId());
            if (stats.getBowels() > 10) {
                if (plugin.isOnToilet(player.getUniqueId())) {
                    int preBowels = (int) stats.getBowels();
                    Toilet.relieveOnToilet(stats, false);
                    plugin.resetPottyAccidentStreak(stats.getPlayerUUID());
                    Toilet.fireToiletReaction(plugin, player);
                    if (plugin.getIntegrationsBus() != null) {
                        java.util.Map<String,Object> ctx = new java.util.HashMap<>();
                        ctx.put("bladder", (int) stats.getBladder());
                        ctx.put("bowels", preBowels);
                        ctx.put("stat", "bowels");
                        plugin.getIntegrationsBus().fire(player,
                                com.storynook.Integrations.events.ActionId.TOILET_RELIEF, null, ctx);
                    }
                    com.storynook.nanny.PermissionWiring.onToiletUsed(plugin, player);
                    com.storynook.nanny.NannyAwarenessHelper.onToiletSuccess(plugin, player, /* isBladder= */ false);
                } else {
                    HandleAccident.handleAccident(false, player, true, "Pooping_Self", true);
                }
            }

            return true;
        }
        if (command.getName().equalsIgnoreCase("stats") && sender instanceof Player) {
            PlayerStats stats = plugin.getPlayerStats(((Player) sender).getUniqueId());
            if (stats != null) {
                sender.sendMessage("Your current statistics are:");
                sender.sendMessage("HardCore: " + (stats.getHardcore() ? ChatColor.RED + "On " + SettingsMenu.formatRemainingTime(stats) + " left" : ChatColor.GREEN + "Off"));
                sender.sendMessage("Diaper wetness: " + Math.round(stats.getDiaperWetness()) + "/100");
                if(stats.getDiaperFullness() > 0){sender.sendMessage("Diaper fullness: " + Math.round(stats.getDiaperFullness()) + "/100");}
                sender.sendMessage("Bladder incontinence: " + Math.round(stats.getBladderIncontinence()) + "/10");
                if(stats.getMessing()){sender.sendMessage("Bowel incontinence: " + Math.round(stats.getBowelIncontinence()) + "/10");}
                {
                    String rashStage = com.storynook.PlayerStatsManagement.RashModel.stageFor(stats.getRashPoints(), plugin.getRashSettings()).name();
                    sender.sendMessage("Rash: " + rashStage.charAt(0) + rashStage.substring(1).toLowerCase() + " (" + (int) Math.floor(stats.getRashPoints()) + "%)");
                }
                sender.sendMessage("Stuffers Added: " + ChatColor.GREEN + stats.getLayers());
                // if(stats.getEffectDuration() > 0){sender.sendMessage("You still have: " + stats.getEffectDuration());}
            } else {
                sender.sendMessage("Your current statistics are not available.");
            }
            return true;
        }


        if (command.getName().equalsIgnoreCase("Check") && sender instanceof Player) {
            Player player = (Player) sender;
            PlayerStats stats = plugin.getPlayerStats(player.getUniqueId());
            
            if (stats != null) {
                // Check for target player argument and optional validation
                Player target = null;
                
                if (args.length > 0) {
                    target = Bukkit.getPlayer(args[0]);
                    if (target == null || !plugin.getPlayerStats(target.getUniqueId()).isCaregiver(player.getUniqueId(), true)) {
                        player.sendMessage("You do not have permission to check this player's statistics.");
                        return true;
                    }
                } else {
                    target = player; // Default to checking the sender's own stats if no target is specified
                }
                
                PlayerStats targetStats = plugin.getPlayerStats(target.getUniqueId());
                if (targetStats != null) {

                    Location playerLoc = player.getLocation();
                    Location targetLoc = target.getLocation();
                    
                    double distance = playerLoc.distance(targetLoc);
                    if(distance <=10){
                        plugin.CheckLittles(player, targetStats, target);
                    } else {
                        player.sendMessage("The target player is not within the specified distance.");
                    } 
                } 
                else {
                    player.sendMessage("Cannot fetch target player's statistics.");
                }
            }
            else {
                player.sendMessage("Your current statistics are not available.");
            }
            return true;
        }
    
        if (command.getName().equalsIgnoreCase("caregiver") && sender instanceof Player) {
            if (args.length > 0) {
                PlayerStats stats = plugin.getPlayerStats(((Player) sender).getUniqueId());
                if (stats == null) {
                    sender.sendMessage("Player Stats not available");
                    return true;
                }
        
                switch (args[0].toLowerCase()) {
                    case "add":
                        if (args.length != 2) {
                            sender.sendMessage("Usage: /caregiver add <playername>");
                            return true;
                        }
                        Player target = plugin.getServer().getPlayer(args[1]);
                        if (target == null) {
                            sender.sendMessage("Player not found.");
                            return true;
                        }
                        UUID targetUUID = target.getUniqueId();
                        if (!stats.getCaregivers().contains(targetUUID)) {
                            if (sender != target) {
                                stats.addCaregiver(targetUUID);
                                sender.sendMessage("Added player " + target.getName() + " as a caregiver.");
                            }
                            else{
                                sender.sendMessage("You can't add yourself as a caregiver, silly bab.");
                            }
                        } else {
                            sender.sendMessage("This player is already a caregiver.");
                        }
                        break;
        
                    case "remove":
                        if (args.length != 2) {
                            sender.sendMessage("Usage: /caregiver remove <playername>");
                            return true;
                        }
                        Player targetToRemove = plugin.getServer().getPlayer(args[1]);
                        if (targetToRemove == null) {
                            sender.sendMessage("Player not found.");
                            return true;
                        }
                        UUID targetUUIDToRemove = targetToRemove.getUniqueId();
                        if (stats.getCaregivers().contains(targetUUIDToRemove)) {
                            stats.removeCaregiver(targetUUIDToRemove);
                            sender.sendMessage("Removed player " + targetToRemove.getName() + " as a caregiver.");
                        } else {
                            sender.sendMessage("This player is not a caregiver.");
                        }
                        break;
        
                    case "list":
                        if (args.length != 1) {
                            sender.sendMessage("Usage: /caregiver list");
                            return true;
                        }
                        StringBuilder caregiversList = new StringBuilder();
                        for (UUID uuid : stats.getCaregivers()) {
                            Player caregiver = plugin.getServer().getPlayer(uuid);
                            if (caregiver != null) {
                                caregiversList.append(caregiver.getName()).append(", ");
                            }
                        }
                        if (caregiversList.length() > 0) {
                            sender.sendMessage("Caregivers: " + caregiversList.substring(0, caregiversList.length() - 2));
                        } else {
                            sender.sendMessage("No caregivers found.");
                        }
                        break;
        
                    default:
                        sender.sendMessage("Usage: /caregiver <add|remove|list> [playername]");
                }
            } else {
                sender.sendMessage("Usage: /caregiver <add|remove|list> [playername]");
            }
            return true;
        }

        if (command.getName().equalsIgnoreCase("minfill") && sender instanceof Player) {
            Player player = (Player) sender;
            PlayerStats stats = plugin.getPlayerStats(player.getUniqueId());
        
            if (stats == null) {
                player.sendMessage("Player Stats not available");
                return true;
            }
        
            if (args.length == 1 && args[0].equalsIgnoreCase("help")) {
                player.sendMessage(ChatColor.GOLD + "Usage: /minfill <amount>");
                player.sendMessage(ChatColor.GOLD + "This command sets the minimum fill level before a warning is triggered.");
                player.sendMessage(ChatColor.GOLD + "This number assumes 1 incontinence.");
                player.sendMessage(ChatColor.GOLD + "Example: /minfill 10 would set it so 1 full drop will need to be filled before a warning.");
                player.sendMessage(ChatColor.GOLD + "Example: /minfill 0 would mean complete randomness. This is equivalent to full incontinence.");
                player.sendMessage(ChatColor.GOLD + "Example: /minfill 100 would mean 9 drops are needed before a warning.");
                return true;
            } else if (args.length == 1) {
                // Existing code for setting min fill
                double value;
                try {
                    value = Double.parseDouble(args[0]);
                    stats.setMinFill((int) value);
                    player.sendMessage("Min Fill set to: " + (int)stats.getMinFill());
                    return true;
                } catch (NumberFormatException e) {
                    player.sendMessage("Invalid number format.");
                    return true;
                }
            } else {
                // If the command is not recognized or incorrect usage, provide a message to the user
                player.sendMessage("Usage: /minfill [amount|help]");
                return true;
            }
        }

        if (command.getName().equalsIgnoreCase("lockincon") && sender instanceof Player) {
            Player player = (Player) sender;
            PlayerStats stats = plugin.getPlayerStats(player.getUniqueId());

            if (stats == null) {
                player.sendMessage("Player Stats not available");
                return true;
            }

            if (args.length == 0) {
                player.sendMessage("Usage: /lockincon <bladder|bowel|both> <number> [playername]");
                return true;
            }

            String type = args[0].toLowerCase();
            double value;
            try {
                value = Double.parseDouble(args[1]);
            } catch (NumberFormatException e) {
                player.sendMessage("Invalid number format.");
                return true;
            }

            Player target;
            if (args.length > 2) {
                target = plugin.getServer().getPlayer(args[2]);
                if (target == null) {
                    player.sendMessage("Player not found.");
                    return true;
                }
            } else {
                target = player; // Default to the sender if no target is specified
            }
            PlayerStats targetStats = plugin.getPlayerStats(target.getUniqueId());
            if (targetStats == null) {
                player.sendMessage("Target player stats not available.");
                return true;
            }
            if (!targetStats.isCaregiver(player.getUniqueId(), false) && target != player) {
                player.sendMessage("You do not have permission to use this command on the target player.");
                return true;
            }
            if (targetStats.getHardcore() && target == sender) {
                player.sendMessage("You are in hardcore mode. Ask a caregiver for help.");
                return true;
            }

            if (player != null && sender instanceof Player && target != player) {
                Player senderPlayer = (Player) sender;
                Location senderLocation = senderPlayer.getLocation();
                Location targetLocation = target.getLocation();
        
                // Check the distance between the sender and the target player
                double distance = senderLocation.distance(targetLocation);
                if (distance > 10) {
                    sender.sendMessage("The target player is not within your range of 10 blocks.");
                    return true;
                }
            }

            switch (type) {
                case "bladder":
                    targetStats.setBladderLockIncon(true);
                    targetStats.setBladderIncontinence(value);
                    player.sendMessage("Set bladder incontinence to: " + value);
                    break;
                case "bowel":
                    targetStats.setBowelLockIncon(true);
                    targetStats.setBowelIncontinence(value);
                    player.sendMessage("Set bowel incontinence to: " + value);
                    break;
                case "both":
                    targetStats.setBladderLockIncon(true);
                    targetStats.setBowelLockIncon(true);
                    targetStats.setBladderIncontinence(value);
                    targetStats.setBowelIncontinence(value);
                    player.sendMessage("Set both bladder and bowel incontinence to: " + value);
                    break;
                default:
                    player.sendMessage("Usage: /lockincon <bladder|bowel|both> <number> [playername]");
            }
            return true;
        }

        if (command.getName().equalsIgnoreCase("unlockincon") && sender instanceof Player) {
            Player player = (Player) sender;
            PlayerStats stats = plugin.getPlayerStats(player.getUniqueId());

            if (stats == null) {
                return true;
            }

            if(args.length == 0){
                sender.sendMessage("Usage: /unlockincon <bladder|bowel|both> [playername]");
                return true;
            }
            
            Player target;
            if (args.length > 1) {
                target = plugin.getServer().getPlayer(args[1]);
                if (target == null) {
                    player.sendMessage("Player not found.");
                    return true;
                }
            } else {
                target = player; // Default to the sender if no target is specified
            }
            PlayerStats targetStats = plugin.getPlayerStats(target.getUniqueId());
            if (targetStats == null) {
                player.sendMessage("Target player stats not available.");
                return true;
            }
            if (!targetStats.isCaregiver(player.getUniqueId(), false) && target != player) {
                player.sendMessage("You do not have permission to use this command on the target player.");
                return true;
            }
            if (targetStats.getHardcore() && target == sender) {
                player.sendMessage("You are in hardcore mode. Ask a caregiver for help.");
                return true;
            }

            if (player != null && sender instanceof Player && target != player) {
                Player senderPlayer = (Player) sender;
                Location senderLocation = senderPlayer.getLocation();
                Location targetLocation = target.getLocation();
        
                // Check the distance between the sender and the target player
                double distance = senderLocation.distance(targetLocation);
                if (distance > 10) {
                    sender.sendMessage("The target player is not within your range of 10 blocks.");
                    return true;
                }
            }

            // Check and unlock based on the argument provided
            String type = args.length > 0 ? args[0].toLowerCase() : "both";
            targetStats.unlockIncon(type);
            sender.sendMessage("Incontinence settings have been unlocked for the specified type.");

            return true;
        }
        //Nighjt Vision Toggle Command
        if ((command.getName().equalsIgnoreCase("nightvision") || command.getName().equalsIgnoreCase("nv")) && sender instanceof Player) {
            Player player = (Player) sender;
            if (!player.hasPermission("accidentprone.nightvision") && !player.isOp()) {
                player.sendMessage("You do not have permission to use this command.");
                return true;
            }
            UUID playerUUID = player.getUniqueId();
            boolean currentState = NightVisionToggle.getOrDefault(playerUUID, false);
            NightVisionToggle.put(playerUUID, !currentState);
    
            return true;
        }

        //Change Command
        if (command.getName().equalsIgnoreCase("change")) {
            // Make this command console-only
            if (!(sender instanceof Player)) {
                // Console command - use console output
                if (args.length != 1) {
                    plugin.getLogger().info("Usage: /change <playername>");
                    return true;
                }
                
                Player target = plugin.getServer().getPlayer(args[0]);
                if (target == null) {
                    plugin.getLogger().info("Player not found. " + args[0]);
                    return true;
                }
                PlayerStats targetStats = plugin.getPlayerStats(target.getUniqueId());
                int fromtype = targetStats.getUnderwearType();
                Changing changing = new Changing(plugin);
                changing.commandChange(target, 3, fromtype);
                plugin.getLogger().info("Changed underwear type for player: " + target.getName());
                return true;
            } else {
                // If a player tries to use this command, send them a message
                sender.sendMessage("This command can only be used from the console.");
                return true;
            }
        }
        //Hypnosis Selection
        if (command.getName().equalsIgnoreCase("hypno") && sender instanceof Player) {
            Player player = (Player) sender;
            if (!player.hasPermission("accidentprone.hypno.select") && !player.isOp()) {
                player.sendMessage("You do not have permission to use this command.");
                return true;
            }
            if (args.length != 2) {
                player.sendMessage("Usage: /hypno <word> <wetting|messing>");
                return true;
            }
            String triggerType = args[1].toLowerCase();
            if (!triggerType.equals("wetting") && !triggerType.equals("messing")) {
                player.sendMessage("Type must be 'wetting' or 'messing'.");
                return true;
            }
            ItemStack item = player.getInventory().getItemInMainHand();
            if (item == null || !item.hasItemMeta()) {
                player.sendMessage("You must be holding a hypnosis clock.");
                return true;
            }
            ItemMeta meta = item.getItemMeta();
            if (item.getType() == Material.CLOCK && meta.getPersistentDataContainer().has(
                new NamespacedKey(plugin, "hypnosis"),
                PersistentDataType.BYTE)) {
                    meta.getPersistentDataContainer().set(
                        new NamespacedKey(plugin, "HypnoTriggerWord"), PersistentDataType.STRING, args[0]);
                    meta.getPersistentDataContainer().set(
                        new NamespacedKey(plugin, "HypnoType"), PersistentDataType.STRING, triggerType);
                    item.setItemMeta(meta);
                    player.sendMessage("Trigger word set to '" + args[0] + "' (" + triggerType + ").");
            } else {
                player.sendMessage("You must be holding a hypnosis clock.");
            }
            return true;
        }

        // if (command.getName().equalsIgnoreCase("laydown") && sender instanceof Player) {
        //     Player player = (Player) sender;
        //     Laydown.layPlayerDown(player);
        //     player.sendMessage("You have laid down.");
        //     return true;
        // }
        if (command.getName().equalsIgnoreCase("equiparmor") && sender instanceof Player) {
            if (!(sender instanceof Player)) {
                sender.sendMessage("Only players can use this command.");
                return true;
            }
            
            if (args.length != 1) {
                sender.sendMessage("Usage: /equiparmor <playername>");
                return true;
            }
            
            Player target = plugin.getServer().getPlayer(args[0]);
            if (target == null) {
                sender.sendMessage("Player not found.");
                return true;
            }

            EquipArmor.equipArmor((Player)sender, target);
            return true;
        }

        if (command.getName().equalsIgnoreCase("debug")) {
            // Console-like senders = the server console AND RCON. RCON arrives
            // as RemoteConsoleCommandSender (neither Player nor the main
            // ConsoleCommandSender), so it must be allowed explicitly or every
            // /debug over RCON silently bails here.
            boolean isConsole = (sender instanceof ConsoleCommandSender)
                    || (sender instanceof org.bukkit.command.RemoteConsoleCommandSender);
            if (!(sender instanceof Player) && !isConsole) {
                return true;
            }

            // Check permissions (console/RCON are inherently privileged).
            if (!isConsole) {
                Player player = (Player) sender;
                if (!player.hasPermission("accidentprone.debug") && !player.isOp()) {
                    player.sendMessage("You do not have permission to use this command.");
                    return true;
                }
            }
            
            if (args.length == 0) {
                sender.sendMessage("Usage: /debug <bladder|bowel|both|type|wetness|fullness|Laxeffectduration|rash> <number> [playername]");
                return true;
            }

            if (args.length >= 1 && args[0].equalsIgnoreCase("bulge")) {
                String bulgeUsage = "Usage: /debug bulge <0-10|grow|off|glue|follow|turn|tp> [player]";
                if (args.length < 2) {
                    sender.sendMessage(bulgeUsage);
                    return true;
                }
                Player bulgeTarget = args.length > 2 ? plugin.getServer().getPlayer(args[2])
                        : (sender instanceof Player ? (Player) sender : null);
                if (bulgeTarget == null) {
                    sender.sendMessage("Player not found (give a player name).");
                    return true;
                }
                String bulgeReply = plugin.getBulgePreview() == null ? "The bulge prototype is not running."
                        : plugin.getBulgePreview().debug(bulgeTarget, args[1].toLowerCase());
                sender.sendMessage(bulgeReply == null ? bulgeUsage : bulgeReply);
                return true;
            }

            if (args.length >= 1 && args[0].equalsIgnoreCase("fx")) {
                if (args.length < 2) {
                    sender.sendMessage("Usage: /debug fx <drops|stink [dust|lines]|puddle|off> [player]");
                    return true;
                }
                // "/debug fx stink dust|lines [player]": the optional style shifts the player argument.
                String fxStyle = null;
                int fxPlayerIdx = 2;
                if (args[1].equalsIgnoreCase("stink") && args.length >= 3
                        && (args[2].equalsIgnoreCase("dust") || args[2].equalsIgnoreCase("lines"))) {
                    fxStyle = args[2].toLowerCase();
                    fxPlayerIdx = 3;
                }
                Player fxTarget = args.length > fxPlayerIdx ? plugin.getServer().getPlayer(args[fxPlayerIdx])
                        : (sender instanceof Player ? (Player) sender : null);
                if (fxTarget == null) {
                    sender.sendMessage("Player not found (give a player name).");
                    return true;
                }
                String fxKind = args[1].toLowerCase();
                if (!java.util.List.of("drops", "stink", "puddle", "off").contains(fxKind)) {
                    sender.sendMessage("Usage: /debug fx <drops|stink [dust|lines]|puddle|off> [player]");
                    return true;
                }
                if (plugin.getPlayerEffects() == null) {
                    sender.sendMessage("Effects are not running.");
                    return true;
                }
                plugin.getPlayerEffects().debugForce(fxTarget, fxKind, fxStyle);
                sender.sendMessage("Effect " + fxKind + " for " + fxTarget.getName()
                        + (fxKind.equals("off") ? " cleared." : (fxKind.equals("puddle") ? " placed." : " forced on for 60 seconds.")));
                return true;
            }

            if (args.length >= 1 && args[0].equalsIgnoreCase("release_highchair")) {
                if (!sender.isOp()) {
                    sender.sendMessage("§cOp-only.");
                    return true;
                }
                if (args.length < 2) {
                    sender.sendMessage("Usage: /debug release_highchair <player>");
                    return true;
                }
                Player target = plugin.getServer().getPlayer(args[1]);
                if (target == null) {
                    sender.sendMessage("Player not found.");
                    return true;
                }
                com.storynook.furniture.highchair.HighchairListener hl = plugin.getHighchairListener();
                com.storynook.furniture.highchair.HighchairRegistry hr = plugin.getHighchairRegistry();
                if (hl == null || hr == null) {
                    sender.sendMessage("Highchair system not initialised.");
                    return true;
                }
                if (hr.highchairIdForLittle(target.getUniqueId()) == null) {
                    sender.sendMessage("Player isn't in a highchair.");
                    return true;
                }
                hl.releaseLittle(target.getUniqueId());
                sender.sendMessage("Released " + target.getName() + " from highchair.");
                return true;
            }

            if (args.length >= 1 && args[0].equalsIgnoreCase("nuke_new_cribs")) {
                if (!sender.isOp()) {
                    sender.sendMessage("§cOp-only.");
                    return true;
                }
                int removed = 0;
                com.storynook.furniture.CribRegistry registry = plugin.getCribRegistry();
                com.storynook.furniture.CribPdcKeys keys = plugin.getCribPdcKeysForDebug();
                for (org.bukkit.World w : Bukkit.getWorlds()) {
                    for (org.bukkit.Chunk ch : w.getLoadedChunks()) {
                        for (org.bukkit.entity.Entity e : ch.getEntities()) {
                            if (!(e instanceof org.bukkit.entity.Interaction inter)) continue;
                            if (!inter.getScoreboardTags().contains(com.storynook.furniture.CribPdcKeys.SCOREBOARD_TAG)) continue;
                            com.storynook.furniture.Crib c = com.storynook.furniture.Crib.fromPdc(inter, keys);
                            if (c != null) {
                                org.bukkit.entity.Entity disp = Bukkit.getEntity(c.displayUuid());
                                if (disp != null) disp.remove();
                                if (registry != null) registry.unregister(c.id());
                            }
                            inter.remove();
                            removed++;
                        }
                    }
                }
                sender.sendMessage("§eNuked " + removed + " new-system crib entities.");
                return true;
            }

            // ---- Testing aids for the pants-management / mercy-break features ----
            // (op-gated like the rest of /debug; not gameplay features). These
            // reach behavior-score + diaper-punishment state that no other
            // command exposes, so the carry features can be tested solo.

            if (args.length >= 1 && args[0].equalsIgnoreCase("score")) {
                if (!sender.isOp()) { sender.sendMessage("§cOp-only."); return true; }
                if (args.length < 3) {
                    sender.sendMessage("Usage (testing): /debug score <delta> <player>");
                    return true;
                }
                int delta;
                try { delta = Integer.parseInt(args[1]); }
                catch (NumberFormatException e) { sender.sendMessage("Delta must be an integer."); return true; }
                Player target = plugin.getServer().getPlayer(args[2]);
                if (target == null) { sender.sendMessage("Player not found."); return true; }
                com.storynook.nanny.NannyManager mgr = plugin.getNannyManager();
                com.storynook.nanny.BehaviorScoreboard sb = (mgr == null) ? null : mgr.getBehaviorScoreboard();
                if (mgr == null || sb == null) { sender.sendMessage("Nanny behavior system not available."); return true; }
                java.util.List<java.util.UUID> nannyIds = mgr.getLittleToNannies().get(target.getUniqueId());
                if (nannyIds == null || nannyIds.isEmpty()) { sender.sendMessage("That player has no Nanny watching them."); return true; }
                // A Nanny can be listed twice for her owner (owner + little): apply once per Nanny.
                for (java.util.UUID nannyId : new java.util.LinkedHashSet<>(nannyIds)) {
                    com.storynook.nanny.NannyData nd = mgr.getAllNannies().get(nannyId);
                    if (nd != null) {
                        sb.recordRaw(nd, target.getUniqueId(), "debug_score", delta);
                        sender.sendMessage("§e[debug] " + nd.getName() + " score for " + target.getName()
                                + " is now " + sb.getScore(nd, target.getUniqueId()));
                    }
                }
                return true;
            }

            // Testing aid: stock a Nanny's personal supplies directly, so test
            // scripts can set up a Nanny without opening her menu.
            if (args.length >= 1 && args[0].equalsIgnoreCase("nannygive")) {
                if (!sender.isOp()) { sender.sendMessage("§cOp-only."); return true; }
                if (args.length < 4) {
                    sender.sendMessage("Usage (testing): /debug nannygive <player> <item> <count> [variation]");
                    return true;
                }
                int count;
                try { count = Integer.parseInt(args[3]); }
                catch (NumberFormatException e) {
                    sender.sendMessage("Usage (testing): /debug nannygive <player> <item> <count> [variation]");
                    return true;
                }
                if (count < 1 || count > 64) {
                    sender.sendMessage("Usage (testing): /debug nannygive <player> <item> <count> [variation]");
                    return true;
                }
                Player target = plugin.getServer().getPlayer(args[1]);
                if (target == null) { sender.sendMessage("Player not found."); return true; }
                com.storynook.nanny.NannyManager mgr = plugin.getNannyManager();
                if (mgr == null) { sender.sendMessage("Nanny system not available."); return true; }
                com.storynook.nanny.NannyData nd = mgr.getNannyForOwner(target.getUniqueId());
                if (nd == null) {
                    java.util.List<java.util.UUID> nannyIds = mgr.getLittleToNannies().get(target.getUniqueId());
                    if (nannyIds != null) {
                        for (java.util.UUID nannyId : nannyIds) {
                            com.storynook.nanny.NannyData littleNanny = mgr.getAllNannies().get(nannyId);
                            if (littleNanny != null) { nd = littleNanny; break; }
                        }
                    }
                }
                if (nd == null) { sender.sendMessage(target.getName() + " has no Nanny."); return true; }
                String item = args[2];
                String variation = args.length >= 5 ? args[4] : "";
                ItemStack stack = Give.buildItem(item, variation, count);
                if (stack == null) { sender.sendMessage("Unknown item: " + item); return true; }
                int requested = stack.getAmount();
                com.storynook.nanny.NannyInventoryManager invMgr = mgr.getInventoryManager();
                if (invMgr == null) { sender.sendMessage("Nanny inventory system not available."); return true; }
                ItemStack notFitted = invMgr.addToPersonalInventory(nd, stack);
                nd.save(plugin.getDataFolder());
                // addToPersonalInventory returns what did not fit (null when all fitted).
                int added = notFitted == null ? requested : requested - notFitted.getAmount();
                if (added < requested) {
                    sender.sendMessage("Supplies full: added " + added + " of " + count + ".");
                } else {
                    sender.sendMessage("Added " + count + " x " + item + " to " + nd.getName() + "'s supplies.");
                }
                if (com.storynook.debug.TestEvents.isEnabled()) {
                    com.storynook.debug.TestEvents.event("nanny_supplies_add", target.getName(),
                            "item", item, "count", String.valueOf(count));
                }
                return true;
            }

            if (args.length >= 1 && args[0].equalsIgnoreCase("state")) {
                if (!isConsole && !sender.isOp()) { sender.sendMessage("§cOp-only."); return true; }
                if (args.length < 2) {
                    sender.sendMessage("Usage (testing): /debug state <player>");
                    return true;
                }
                Player target = plugin.getServer().getPlayer(args[1]);
                if (target == null) { sender.sendMessage("Player not found."); return true; }
                com.storynook.PlayerStatsManagement.PlayerStats stats = plugin.getPlayerStats(target.getUniqueId());
                if (stats == null) { sender.sendMessage("Target player stats not available."); return true; }
                sender.sendMessage("STATE " + target.getName());
                for (String line : com.storynook.debug.StateDump.lines(stats)) {
                    sender.sendMessage(line);
                }
                return true;
            }

            if (args.length >= 1 && args[0].equalsIgnoreCase("punish")) {
                if (!sender.isOp()) { sender.sendMessage("§cOp-only."); return true; }
                if (args.length < 3) {
                    sender.sendMessage("Usage (testing): /debug punish <days> <player>");
                    return true;
                }
                int days;
                try { days = Integer.parseInt(args[1]); }
                catch (NumberFormatException e) { sender.sendMessage("Days must be an integer."); return true; }
                Player target = plugin.getServer().getPlayer(args[2]);
                if (target == null) { sender.sendMessage("Player not found."); return true; }
                com.storynook.nanny.NannyManager mgr = plugin.getNannyManager();
                if (mgr == null || plugin.getDiaperPunishment() == null) { sender.sendMessage("Nanny punishment system not available."); return true; }
                java.util.List<java.util.UUID> nannyIds = mgr.getLittleToNannies().get(target.getUniqueId());
                if (nannyIds == null || nannyIds.isEmpty()) { sender.sendMessage("That player has no Nanny watching them."); return true; }
                com.storynook.nanny.NannyData nd = mgr.getAllNannies().get(nannyIds.get(0));
                if (nd == null) { sender.sendMessage("Nanny data not found."); return true; }
                plugin.getDiaperPunishment().start(nd, target, days);
                sender.sendMessage("§e[debug] started " + days + "-day diaper punishment on " + target.getName()
                        + " (Nanny " + nd.getName() + ").");
                return true;
            }

            if (args.length >= 1 && args[0].equalsIgnoreCase("unpunish")) {
                if (!sender.isOp()) { sender.sendMessage("§cOp-only."); return true; }
                if (args.length < 2) {
                    sender.sendMessage("Usage (testing): /debug unpunish <player>");
                    return true;
                }
                Player target = plugin.getServer().getPlayer(args[1]);
                if (target == null) { sender.sendMessage("Player not found."); return true; }
                if (plugin.getDiaperPunishment() == null) { sender.sendMessage("Nanny punishment system not available."); return true; }
                plugin.getDiaperPunishment().forgive(target);
                sender.sendMessage("§e[debug] forgave any active diaper punishment on " + target.getName() + ".");
                return true;
            }

            if (args.length >= 1 && args[0].equalsIgnoreCase("accident")) {
                if (!isConsole && !sender.isOp()) { sender.sendMessage("§cOp-only."); return true; }
                if (args.length < 2) {
                    sender.sendMessage("Usage (testing): /debug accident <bladder|bowel|both> [player]");
                    return true;
                }
                String which = args[1].toLowerCase();
                if (!which.equals("bladder") && !which.equals("bowel") && !which.equals("both")) {
                    sender.sendMessage("Usage (testing): /debug accident <bladder|bowel|both> [player]");
                    return true;
                }
                Player target;
                if (args.length >= 3) {
                    target = plugin.getServer().getPlayer(args[2]);
                    if (target == null) { sender.sendMessage("Player not found."); return true; }
                } else if (sender instanceof Player) {
                    target = (Player) sender;
                } else {
                    sender.sendMessage("Please specify a playername when using this command from the console.");
                    return true;
                }
                if (plugin.getPlayerStats(target.getUniqueId()) == null) {
                    sender.sendMessage("Target player stats not available."); return true;
                }
                if (which.equals("bladder") || which.equals("both")) {
                    com.storynook.AccidentsANDWanrings.HandleAccident.handleAccident(true, target, true, "Debug_Accident", true);
                }
                if (which.equals("bowel") || which.equals("both")) {
                    com.storynook.AccidentsANDWanrings.HandleAccident.handleAccident(false, target, true, "Debug_Accident", true);
                }
                sender.sendMessage("§e[debug] forced " + which + " accident on " + target.getName() + ".");
                return true;
            }

            if (args.length >= 1 && args[0].equalsIgnoreCase("incon")) {
                if (!isConsole && !sender.isOp()) { sender.sendMessage("§cOp-only."); return true; }
                if (args.length < 3) {
                    sender.sendMessage("Usage (testing): /debug incon <bladder|bowel|both> <value> [player]");
                    return true;
                }
                String which = args[1].toLowerCase();
                if (!which.equals("bladder") && !which.equals("bowel") && !which.equals("both")) {
                    sender.sendMessage("Usage (testing): /debug incon <bladder|bowel|both> <value> [player]");
                    return true;
                }
                double value;
                try { value = Double.parseDouble(args[2]); }
                catch (NumberFormatException e) { sender.sendMessage("Invalid number format."); return true; }
                Player target;
                if (args.length >= 4) {
                    target = plugin.getServer().getPlayer(args[3]);
                    if (target == null) { sender.sendMessage("Player not found."); return true; }
                } else if (sender instanceof Player) {
                    target = (Player) sender;
                } else {
                    sender.sendMessage("Please specify a playername when using this command from the console.");
                    return true;
                }
                PlayerStats incStats = plugin.getPlayerStats(target.getUniqueId());
                if (incStats == null) { sender.sendMessage("Target player stats not available."); return true; }
                if (which.equals("bladder") || which.equals("both")) {
                    incStats.setBladderLockIncon(true);
                    incStats.setBladderIncontinence(value);
                }
                if (which.equals("bowel") || which.equals("both")) {
                    incStats.setBowelLockIncon(true);
                    incStats.setBowelIncontinence(value);
                }
                sender.sendMessage("§e[debug] set " + which + " incon to " + value + " on " + target.getName() + " (locked).");
                return true;
            }

            if (args.length >= 1 && args[0].equalsIgnoreCase("forceaccident")) {
                if (!isConsole && !sender.isOp()) { sender.sendMessage("§cOp-only."); return true; }
                Player target;
                if (args.length >= 2) {
                    target = plugin.getServer().getPlayer(args[1]);
                    if (target == null) { sender.sendMessage("Player not found."); return true; }
                } else if (sender instanceof Player) {
                    target = (Player) sender;
                } else {
                    sender.sendMessage("Please specify a playername when using this command from the console.");
                    return true;
                }
                if (plugin.getPlayerStats(target.getUniqueId()) == null) {
                    sender.sendMessage("Target player stats not available."); return true;
                }
                boolean isBladder = Math.random() < 0.5;
                com.storynook.AccidentsANDWanrings.HandleAccident.handleAccident(isBladder, target, true, "Debug_ForceAccident", true);
                sender.sendMessage("§e[debug] forced random accident on " + target.getName() + " (" + (isBladder ? "bladder" : "bowel") + ").");
                return true;
            }

            String type = args[0].toLowerCase();

            if (args.length < 2) {
                sender.sendMessage("Usage: /debug " + type + " <number> [playername]");
                return true;
            }
            
            double value;
            try {
                value = Double.parseDouble(args[1]);
            } catch (NumberFormatException e) {
                sender.sendMessage("Invalid number format.");
                return true;
            }

            Player target;
            if (args.length > 2) {
                target = plugin.getServer().getPlayer(args[2]);
                if (target == null) {
                    sender.sendMessage("Player not found.");
                    return true;
                }
            } else {
                // If no target specified, default to sender or error for console
                if (isConsole) {
                    sender.sendMessage("Please specify a playername when using this command from the console.");
                    return true;
                } else {
                    target = (Player)sender;
                }
            }

            PlayerStats targetStats = plugin.getPlayerStats(target.getUniqueId());
            if (targetStats == null) {
                sender.sendMessage("Target player stats not available.");
                return true;
            }

            switch(type) {
                case "bladder":
                    targetStats.setBladder(value);
                    sender.sendMessage("Set bladder to: " + value);
                    break;
                case "bowel":
                    targetStats.setBowels(value);
                    sender.sendMessage("Set bowels to: " + value);
                    break;
                case "both":
                    targetStats.setBladder(value);
                    targetStats.setBowels(value);
                    sender.sendMessage("Set both bladder and bowel to: " + value);
                    break;
                case "type":
                    com.storynook.nanny.SelfChangeGuard.exempt(() -> targetStats.setUnderwearType((int) value));
                    break;
                case "wetness":
                    targetStats.setDiaperWetness(value);
                    sender.sendMessage("Set diaper wetness to: " + value);
                    break;
                case "fullness":
                    targetStats.setDiaperFullness(value);
                    sender.sendMessage("Set diaper fullness to: " + value);
                    break;
                case "laxeffectduration":
                    targetStats.setLaxEffectDuration((int)value);
                    sender.sendMessage("Set duration to: " + value);
                    break;
                case "rash":
                    targetStats.setRashPoints((float)value);
                    sender.sendMessage("Set rash points to: " + value);
                    break;
                case "give":
                     if (args.length < 3 || args.length > 5) {
                        sender.sendMessage("Usage: /debug give <quantity> <player> <item> [<variation>]");
                        return true;
                    }

                    String playerName = args[2];
                    String item = args[3];
                    String variation = "";
                    int quanity = 0;

                    if (args.length >= 4) {
                        boolean takesVariation = item.equalsIgnoreCase("crib")
                                || item.equalsIgnoreCase("pants")
                                || item.equalsIgnoreCase("Nanny")
                                || item.equalsIgnoreCase("underwear")
                                || item.equalsIgnoreCase("pullup")
                                || item.equalsIgnoreCase("diaper")
                                || item.equalsIgnoreCase("thick_diaper")
                                || item.equalsIgnoreCase("paci")
                                || item.equalsIgnoreCase("highchair")
                                || item.equalsIgnoreCase("changing_table");
                        if (takesVariation && args.length >= 5) {
                            variation = args[4];
                        }
                        try {
                            quanity = Integer.parseInt(args[1]);
                        } catch (NumberFormatException e) {
                            sender.sendMessage("Invalid number format. Please provide a valid number for quantity.");
                            return true;
                        }
                    }

                    Player targetPlayer = plugin.getServer().getPlayer(playerName);
                    if (targetPlayer == null) {
                        sender.sendMessage("Player not found.");
                        return true;
                    }
                    Give.GiveItem(targetPlayer, item, variation, quanity);
                    break;
                default:
                    sender.sendMessage("Usage: /debug <bladder|bowel|both|type|wetness|fullness|Laxeffectduration|timeworn|give> <number> [playername]");
            }
            return true;
        }
        if (command.getName().equalsIgnoreCase("nanny")) {
            return plugin.getNannyCommand().handle(sender, args);
        }

        if (command.getName().equalsIgnoreCase("backpack") && sender instanceof Player p) {
            plugin.getBackpackManager().openFor(p);
            return true;
        }

        if (command.getName().equalsIgnoreCase("forceaccident") && sender instanceof Player p) {
            if (!p.hasPermission("accidentprone.perk.forceaccident")) {
                p.sendMessage(ChatColor.RED + "You don't have access to this perk.");
                return true;
            }
            if (args.length != 2) {
                p.sendMessage("Usage: /forceaccident <bladder|bowel> <player>");
                return true;
            }
            String which = args[0].toLowerCase();
            boolean isBladder;
            if (which.equals("bladder")) isBladder = true;
            else if (which.equals("bowel") || which.equals("bowels")) isBladder = false;
            else {
                p.sendMessage("Type must be 'bladder' or 'bowel'.");
                return true;
            }
            Player target = Bukkit.getPlayer(args[1]);
            if (target == null) {
                p.sendMessage(ChatColor.RED + "Player not found.");
                return true;
            }
            if (target.getUniqueId().equals(p.getUniqueId())) {
                p.sendMessage(ChatColor.YELLOW + "Use /pee or /poop on yourself.");
                return true;
            }
            PlayerStats targetStats = plugin.getPlayerStats(target.getUniqueId());
            if (targetStats == null) {
                p.sendMessage(ChatColor.RED + "Target stats not available.");
                return true;
            }
            if (!targetStats.isCaregiver(p.getUniqueId(), true)) {
                p.sendMessage(ChatColor.RED + "You are not a caregiver of this player.");
                return true;
            }
            if (p.getLocation().distance(target.getLocation()) > 10) {
                p.sendMessage(ChatColor.RED + "Target must be within 10 blocks.");
                return true;
            }
            HandleAccident.handleAccident(isBladder, target, true,
                    isBladder ? "Forced_Wetting" : "Forced_Messing", false);
            p.sendMessage(ChatColor.GREEN + "Forced " + (isBladder ? "bladder" : "bowel")
                    + " accident on " + target.getName() + ".");
            return true;
        }

        if (command.getName().equalsIgnoreCase("nannyhere") && sender instanceof Player p) {
            Object nannyFlag = plugin.getGlobalConfig().get("Nanny");
            if (!(nannyFlag instanceof Boolean && (Boolean) nannyFlag) || plugin.getNannyManager() == null) {
                p.sendMessage(ChatColor.RED + "The Nanny system isn't enabled on this server.");
                return true;
            }
            long now = System.currentTimeMillis();
            long cooldownSec = (Long) plugin.getGlobalConfig().getOrDefault("NannyHere_Cooldown_Seconds", 60L);
            Long last = plugin.lastNannyHereMillis.get(p.getUniqueId());
            if (last != null && now - last < cooldownSec * 1000L) {
                long remain = (cooldownSec * 1000L - (now - last)) / 1000L;
                p.sendMessage(ChatColor.YELLOW + "Wait " + remain + "s before summoning again.");
                return true;
            }
            com.storynook.nanny.NannyData nanny = plugin.getNannyManager().getNannyForOwner(p.getUniqueId());
            if (nanny == null) {
                p.sendMessage(ChatColor.RED + "You don't have a Nanny.");
                return true;
            }
            plugin.getNannyManager().summonToPlayer(nanny.getNannyUUID(), p);
            plugin.lastNannyHereMillis.put(p.getUniqueId(), now);
            p.sendMessage(ChatColor.GREEN + "Your Nanny has been summoned.");
            return true;
        }

        if ((command.getName().equalsIgnoreCase("hypermess")
                || command.getName().equalsIgnoreCase("hyperwet")
                || command.getName().equalsIgnoreCase("intenselax"))
                && sender instanceof Player p) {
            String node;
            java.util.function.Function<PlayerStats, Boolean> getter;
            java.util.function.BiConsumer<PlayerStats, Boolean> setter;
            String perkLabel;
            switch (command.getName().toLowerCase()) {
                case "hypermess":
                    node = "accidentprone.perk.hypermess";
                    getter = PlayerStats::getHyperMessEnabled;
                    setter = PlayerStats::setHyperMessEnabled;
                    perkLabel = "Hyper-mess";
                    break;
                case "hyperwet":
                    node = "accidentprone.perk.hyperwet";
                    getter = PlayerStats::getHyperWetEnabled;
                    setter = PlayerStats::setHyperWetEnabled;
                    perkLabel = "Hyper-wet";
                    break;
                default: // intenselax
                    node = "accidentprone.perk.laxative.intense";
                    getter = PlayerStats::getLaxativeIntenseEnabled;
                    setter = PlayerStats::setLaxativeIntenseEnabled;
                    perkLabel = "Intense-Laxative";
            }
            if (!p.hasPermission(node)) {
                p.sendMessage(ChatColor.RED + "You don't have access to this perk.");
                return true;
            }
            PlayerStats stats = plugin.getPlayerStats(p.getUniqueId());
            if (stats == null) {
                p.sendMessage(ChatColor.RED + "Stats not available.");
                return true;
            }
            if (args.length == 0) {
                p.sendMessage(perkLabel + " is currently "
                        + (getter.apply(stats) ? ChatColor.GREEN + "ON" : ChatColor.RED + "OFF"));
                return true;
            }
            String arg = args[0].toLowerCase();
            if (arg.equals("on")) {
                setter.accept(stats, true);
                p.sendMessage(perkLabel + " " + ChatColor.GREEN + "ON");
            } else if (arg.equals("off")) {
                setter.accept(stats, false);
                p.sendMessage(perkLabel + " " + ChatColor.RED + "OFF");
            } else {
                p.sendMessage("Usage: /" + command.getName() + " [on|off]");
            }
            return true;
        }

        return false;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        // Hide tab-complete suggestions for commands the sender can't run.
        String cmdName = command.getName().toLowerCase();
        String requiredNode = switch (cmdName) {
            case "debug" -> "accidentprone.debug";
            case "check" -> "accidentprone.check";
            case "caregiver" -> "accidentprone.caregiver";
            case "lockincon" -> "accidentprone.lockincon";
            case "unlockincon" -> "accidentprone.unlockincon";
            case "minfill" -> "accidentprone.minfill";
            case "equiparmor" -> "accidentprone.equiparmor";
            case "change" -> null;
            case "hypno" -> "accidentprone.hypno.select";
            case "nanny" -> "accidentprone.nanny.use";
            case "forceaccident" -> "accidentprone.perk.forceaccident";
            default -> null;
        };
        if (requiredNode != null && sender instanceof Player p && !p.hasPermission(requiredNode)) {
            return java.util.Collections.emptyList();
        }
        List<String> completions = new ArrayList<>();
        if (command.getName().equalsIgnoreCase("debug")) {
            if (args.length == 1) { // First argument completion
                completions.add("bladder");
                completions.add("bowel");
                completions.add("both");
                completions.add("type");
                completions.add("wetness");
                completions.add("fullness");
                completions.add("Laxeffectduration");
                completions.add("rash");
                completions.add("give");
                completions.add("nuke_new_cribs");
                completions.add("release_highchair");
                completions.add("fx");
                completions.add("bulge");
                completions.add("score");
                completions.add("nannygive");
                completions.add("punish");
                completions.add("unpunish");
                // completions.add("showfill");
            }
            else if (args.length == 2 && args[0].equalsIgnoreCase("bulge")) {
                completions.addAll(java.util.List.of("0", "3", "6", "7", "10", "grow", "off", "glue", "follow", "turn", "tp"));
            }
            else if (args.length == 2 && args[0].equalsIgnoreCase("fx")) {
                completions.addAll(java.util.List.of("drops", "stink", "puddle", "off"));
            }
            else if (args.length == 3 && args[0].equalsIgnoreCase("fx") && args[1].equalsIgnoreCase("stink")) {
                completions.add("dust");
                completions.add("lines");
                for (Player player : Bukkit.getOnlinePlayers()) {
                    completions.add(player.getName());
                }
            }
            else if (args.length == 3 && args[0].equalsIgnoreCase("fx")) {
                for (Player player : Bukkit.getOnlinePlayers()) {
                    completions.add(player.getName());
                }
            }
            else if (args.length == 2) {
                if (args[0].equalsIgnoreCase("release_highchair")) {
                    com.storynook.furniture.highchair.HighchairRegistry hr = plugin.getHighchairRegistry();
                    java.util.List<String> contained = new java.util.ArrayList<>();
                    if (hr != null) {
                        for (java.util.UUID u : hr.containedLittles()) {
                            org.bukkit.entity.Player p = plugin.getServer().getPlayer(u);
                            if (p != null) contained.add(p.getName());
                        }
                    }
                    String prefix = args[1].toLowerCase();
                    contained.removeIf(n -> !n.toLowerCase().startsWith(prefix));
                    return contained;
                }
            }
            else if (args.length == 3) {
                if (args[0].equalsIgnoreCase("give")) {
                    // Add online player names to completions
                    for (Player player : Bukkit.getOnlinePlayers()) {
                        completions.add(player.getName());
                    }
                }
            }
            else if (args.length == 4) {
                if (args[0].equalsIgnoreCase("give")){
                    completions.add("Underwear");
                    completions.add("Pullup");
                    completions.add("Diaper");
                    completions.add("Thick_Diaper");
                    completions.add("Laxative");
                    completions.add("Diaper_pail");
                    completions.add("Washer");
                    completions.add("Toilet");
                    completions.add("Crib");
                    completions.add("Pants");
                    completions.add("Paci");
                    completions.add("Nanny");
                    completions.add("Highchair");
                    completions.add("Changing_Table");
                }
            }
            else if (args.length == 5) {
                String previousArg = args[3];
                if(previousArg.equalsIgnoreCase("Crib")) {
                    completions.add("ACACIA");
                    completions.add("BIRCH");
                    completions.add("DARK_OAK");
                    completions.add("JUNGLE");
                    completions.add("MANGROVE");
                    completions.add("OAK");
                    completions.add("SPRUCE");
                    completions.add("WARPED");
                    completions.add("QUARTZ");
                    completions.add("CHERRY");
                }
                else if (previousArg.equalsIgnoreCase("Underwear")) {
                    addDesignVariations(completions, 0);
                }
                else if (previousArg.equalsIgnoreCase("Pullup")) {
                    addDesignVariations(completions, 1);
                }
                else if (previousArg.equalsIgnoreCase("Diaper")) {
                    addDesignVariations(completions, 2);
                }
                else if (previousArg.equalsIgnoreCase("Thick_Diaper")) {
                    addDesignVariations(completions, 3);
                }
                else if (previousArg.equalsIgnoreCase("Pants")){
                    completions.add("WHITE");
                    completions.add("LIGHT_GRAY");
                    completions.add("GRAY");
                    completions.add("BLACK");
                    completions.add("RED");
                    completions.add("ORANGE");
                    completions.add("YELLOW");
                    completions.add("LIME");
                    completions.add("GREEN");
                    completions.add("LIGHT_BLUE");
                    completions.add("CYAN");
                    completions.add("BLUE");
                    completions.add("PURPLE");
                    completions.add("MAGENTA");
                    completions.add("PINK");
                    completions.add("BROWN");
                }
                else if (previousArg.equalsIgnoreCase("Nanny")){
                    completions.add("Player_NPC");
                    completions.add("Warden");
                    completions.add("Iron_Golem");
                    completions.add("Enderman");
                    completions.add("Zombie");
                    completions.add("Skeleton");
                    completions.add("Creeper");
                    completions.add("Wither_Skeleton");
                    completions.add("Witch");
                    completions.add("Villager");
                }
                else if (previousArg.equalsIgnoreCase("Paci")){
                    for (com.storynook.PaciRegistry.PaciDef def : com.storynook.PaciRegistry.getAll()) {
                        completions.add(def.giveKey);
                    }
                }
                else if (previousArg.equalsIgnoreCase("Highchair")) {
                    completions.add("light_blue");
                    completions.add("pink");
                }
                else if (previousArg.equalsIgnoreCase("Changing_Table")) {
                    completions.addAll(
                        com.storynook.furniture.changingtable.ChangingTableRegistry.colorKeys());
                }
            }
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("type")) {
            completions.add("0");
            completions.add("1");
            completions.add("2");
            completions.add("3");
        } 
        else if (args.length == 3 && !args[0].equalsIgnoreCase("give")) {
            // Add online player names to completions
            for (Player player : Bukkit.getOnlinePlayers()) {
                completions.add(player.getName());
            }
        }
        else if (command.getName().equalsIgnoreCase("caregiver")) {
            if (args.length == 1) { // First argument completion
                completions.add("add");
                completions.add("remove");
                completions.add("list");
                return completions; // Filter based on arguments (optional)
            }
            else if (args.length == 2) {
                // Add online player names to completions
                for (Player player : Bukkit.getOnlinePlayers()) {
                    completions.add(player.getName());
                }
            }
        }
        else if (command.getName().equalsIgnoreCase("lockincon")) {
            if (args.length == 1) { // First argument completion
                completions.add("bladder");
                completions.add("bowel");
                completions.add("both");
                return completions; // Filter based on arguments (optional)
            }
            else if (args.length == 2) {
                completions.add("1");
                completions.add("2");
                completions.add("3");
                completions.add("4");
                completions.add("5");
                completions.add("6");
                completions.add("7");
                completions.add("8");
                completions.add("9");
                completions.add("10");
            }
            else if (args.length == 3) {
                // Add online player names to completions
                for (Player player : Bukkit.getOnlinePlayers()) {
                    completions.add(player.getName());
                }
            }
        }
        else if (command.getName().equalsIgnoreCase("unlockincon")) {
            if (args.length == 1) { // First argument completion
                completions.add("bladder");
                completions.add("bowel");
                completions.add("both");
                return completions; // Filter based on arguments (optional)
            }else if (args.length == 2) {
                // Add online player names to completions
                for (Player player : Bukkit.getOnlinePlayers()) {
                    completions.add(player.getName());
                }
            }
        }
        else if (command.getName().equalsIgnoreCase("check")) {
            if (args.length == 1) {
                // Add online player names to completions
                for (Player player : Bukkit.getOnlinePlayers()) {
                    completions.add(player.getName());
                }
            }
        }
        else if (command.getName().equalsIgnoreCase("equiparmor")) {
            if (args.length == 1) {
                // Add online player names to completions
                for (Player player : Bukkit.getOnlinePlayers()) {
                    completions.add(player.getName());
                }
            }
        }
        else if (command.getName().equalsIgnoreCase("hypno")) {
            if (args.length == 1){
                for (String word : plugin.getHypnoWords()) {
                    completions.add(word);
                }
            } else if (args.length == 2) {
                completions.add("wetting");
                completions.add("messing");
            }
        }
        if (command.getName().equalsIgnoreCase("nanny")) {
            return plugin.getNannyCommand().tabComplete(sender, args);
        }
        else if (command.getName().equalsIgnoreCase("forceaccident")) {
            if (args.length == 1) {
                completions.add("bladder");
                completions.add("bowel");
            } else if (args.length == 2 && sender instanceof Player p) {
                for (Player online : Bukkit.getOnlinePlayers()) {
                    if (online.getUniqueId().equals(p.getUniqueId())) continue;
                    PlayerStats os = plugin.getPlayerStats(online.getUniqueId());
                    if (os == null) continue;
                    if (!os.isCaregiver(p.getUniqueId(), true)) continue;
                    if (p.getLocation().distance(online.getLocation()) > 10) continue;
                    completions.add(online.getName());
                }
            }
        }

        return completions; // Always return the list, potentially empty.
    }

    /**
     * Adds tab-complete suggestions for design variations of a given underwear
     * category. Always offers "default" plus any non-default designs registered
     * in {@link com.storynook.DesignRegistry}.
     */
    private static void addDesignVariations(List<String> completions, int category) {
        completions.add("default");
        for (com.storynook.DesignRegistry.DesignDef def :
                com.storynook.DesignRegistry.getDesignsForCategory(category)) {
            if (def.designId == 0) continue; // already covered by "default"
            if (def.giveKey != null && !def.giveKey.isEmpty()) {
                completions.add(def.giveKey);
            }
        }
    }
}
