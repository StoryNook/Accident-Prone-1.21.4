package com.storynook.Commands;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import com.storynook.Plugin;
import com.storynook.items.Nanny;
import com.storynook.menus.NannyMenu;
import com.storynook.nanny.NannyChatEngine;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyManager;

import net.md_5.bungee.api.ChatColor;

public class NannyCommand {

    private final Plugin plugin;

    public NannyCommand(Plugin plugin) {
        this.plugin = plugin;
    }

    public boolean handle(CommandSender sender, String[] args) {
        if (args.length == 0) {
            sendUsage(sender);
            return true;
        }
        String sub = args[0].toLowerCase();
        switch (sub) {
            case "give":     return handleGive(sender, args);
            case "list":     return handleList(sender);
            case "remove":   return handleRemove(sender, args);
            case "info":     return handleInfo(sender, args);
            case "settings": return handleSettings(sender);
            case "sethome":  return handleSetHome(sender);
            case "clearhome": return handleClearHome(sender);
            case "release":  return handleRelease(sender, args);
            case "summon":   return handleSummon(sender);
            case "reload":   return handleReload(sender);
            case "rules":    return handleRules(sender, args);
            case "permit":   return handlePermit(sender, args);
            case "aistats":  return handleAiStats(sender);
            case "usage":    return handleUsage(sender, args);
            case "credit":   return handleCredit(sender, args);
            case "lockroom":   return handleLockRoom(sender);
            case "unlockroom": return handleUnlockRoom(sender);
            case "link":    return handleLink(sender, args);
            case "unlink":  return handleUnlink(sender);
            case "refresh": return handleRefresh(sender, args);
            default:
                sendUsage(sender);
                return true;
        }
    }

    public List<String> tabComplete(CommandSender sender, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            for (String s : Arrays.asList("give", "list", "remove", "info", "settings", "sethome", "clearhome", "release", "summon", "reload", "rules", "permit", "aistats", "usage", "credit", "lockroom", "unlockroom", "link", "unlink", "refresh")) {
                if (s.startsWith(args[0].toLowerCase())) out.add(s);
            }
            return out;
        }
        String sub = args[0].toLowerCase();
        if ((sub.equals("give") || sub.equals("remove") || sub.equals("info") || sub.equals("release") || sub.equals("rules")) && args.length == 2) {
            String prefix = args[1].toLowerCase();
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase().startsWith(prefix)) out.add(p.getName());
            }
        }
        if ((sub.equals("usage") && args.length == 2)
                || (sub.equals("credit") && args.length == 3)) {
            String prefix = args[args.length - 1].toLowerCase();
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase().startsWith(prefix)) out.add(p.getName());
            }
        }
        if (sub.equals("permit")) {
            String prefix = args[args.length - 1].toLowerCase();
            if (args.length == 2) {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.getName().toLowerCase().startsWith(prefix)) out.add(p.getName());
                }
            } else if (args.length == 3) {
                for (com.storynook.nanny.PermissionLedger.Subject s : com.storynook.nanny.PermissionLedger.Subject.values()) {
                    String n = s.name().toLowerCase();
                    if (n.startsWith(prefix)) out.add(n);
                }
            } else if (args.length == 4) {
                for (String s : Arrays.asList("yes", "no")) {
                    if (s.startsWith(prefix)) out.add(s);
                }
            }
        }
        if (sub.equals("credit") && args.length == 2) {
            for (String s : Arrays.asList("add", "remove", "show")) {
                if (s.startsWith(args[1].toLowerCase())) out.add(s);
            }
        }
        if (sub.equals("link") && args.length == 2) {
            String prefix = args[1].toLowerCase();
            for (String p : java.util.Arrays.asList("patreon", "subscribestar")) {
                if (p.startsWith(prefix)) out.add(p);
            }
        }
        return out;
    }

    // ---------- Subcommand handlers ----------

    private boolean handleGive(CommandSender sender, String[] args) {
        if (!sender.hasPermission("accidentprone.nanny.give") && !sender.isOp()) {
            sender.sendMessage(ChatColor.RED + "No permission.");
            return true;
        }
        if (!plugin.citizensEnabled) {
            sender.sendMessage(ChatColor.RED + "Citizens2 is required for the Nanny system.");
            return true;
        }
        if (args.length < 2) {
            sender.sendMessage(ChatColor.YELLOW + "Usage: /nanny give <player> [name]");
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage(ChatColor.RED + "Player not found: " + args[1]);
            return true;
        }
        String name = args.length >= 3 ? joinFromIndex(args, 2) : null;
        target.getInventory().addItem(Nanny.createNannyEgg(name));
        sender.sendMessage(ChatColor.GREEN + "Gave a Nanny Egg to " + target.getName() + ".");
        target.sendMessage(ChatColor.GOLD + "You received a Nanny Egg!");
        return true;
    }

    private boolean handleList(CommandSender sender) {
        if (!sender.hasPermission("accidentprone.nanny.admin") && !sender.isOp()) {
            sender.sendMessage(ChatColor.RED + "No permission.");
            return true;
        }
        NannyManager mgr = plugin.getNannyManager();
        if (mgr == null) { sender.sendMessage(ChatColor.RED + "Nanny system not initialised."); return true; }
        if (mgr.getAllNannies().isEmpty()) {
            sender.sendMessage(ChatColor.GRAY + "No Nannies on this server.");
            return true;
        }
        sender.sendMessage(ChatColor.GOLD + "Nannies (" + mgr.getAllNannies().size() + "):");
        for (NannyData data : mgr.getAllNannies().values()) {
            OfflinePlayer owner = Bukkit.getOfflinePlayer(data.getOwnerUUID());
            String ownerName = owner.getName() != null ? owner.getName() : data.getOwnerUUID().toString();
            String status = data.isDormant() ? ChatColor.RED + "dormant" :
                    (mgr.getActiveNannies().containsKey(data.getNannyUUID())
                        ? ChatColor.GREEN + "active"
                        : ChatColor.GRAY + "offline");
            sender.sendMessage(ChatColor.GRAY + "- " + ChatColor.WHITE + data.getName()
                    + ChatColor.GRAY + " (owner: " + ownerName + ", littles: " + data.getLittles().size()
                    + ", " + status + ChatColor.GRAY + ")");
        }
        return true;
    }

    private boolean handleRemove(CommandSender sender, String[] args) {
        if (!sender.hasPermission("accidentprone.nanny.admin") && !sender.isOp()) {
            sender.sendMessage(ChatColor.RED + "No permission.");
            return true;
        }
        if (args.length < 2) {
            sender.sendMessage(ChatColor.YELLOW + "Usage: /nanny remove <player>");
            return true;
        }
        OfflinePlayer target = Bukkit.getOfflinePlayer(args[1]);
        if (target.getUniqueId() == null) {
            sender.sendMessage(ChatColor.RED + "Player not found: " + args[1]);
            return true;
        }
        NannyManager mgr = plugin.getNannyManager();
        if (mgr == null) { sender.sendMessage(ChatColor.RED + "Nanny system not initialised."); return true; }
        NannyData data = mgr.getNannyForOwner(target.getUniqueId());
        if (data == null) {
            sender.sendMessage(ChatColor.GRAY + target.getName() + " has no Nanny.");
            return true;
        }
        mgr.deleteNanny(data.getNannyUUID());
        sender.sendMessage(ChatColor.GREEN + "Removed Nanny " + data.getName() + ".");
        return true;
    }

    private boolean handleInfo(CommandSender sender, String[] args) {
        if (!(sender instanceof Player) && args.length < 2) {
            sender.sendMessage(ChatColor.YELLOW + "Usage: /nanny info <player>");
            return true;
        }
        UUID lookupUUID;
        String lookupName;
        if (args.length >= 2) {
            if (!sender.hasPermission("accidentprone.nanny.admin") && !sender.isOp()) {
                sender.sendMessage(ChatColor.RED + "No permission to view others.");
                return true;
            }
            OfflinePlayer target = Bukkit.getOfflinePlayer(args[1]);
            lookupUUID = target.getUniqueId();
            lookupName = target.getName() != null ? target.getName() : args[1];
        } else {
            Player p = (Player) sender;
            lookupUUID = p.getUniqueId();
            lookupName = p.getName();
        }
        NannyManager mgr = plugin.getNannyManager();
        if (mgr == null) { sender.sendMessage(ChatColor.RED + "Nanny system not initialised."); return true; }
        NannyData data = mgr.getNannyForOwner(lookupUUID);
        if (data == null) {
            sender.sendMessage(ChatColor.GRAY + lookupName + " has no Nanny.");
            return true;
        }
        sender.sendMessage(ChatColor.GOLD + "=== " + data.getName() + " ===");
        sender.sendMessage(ChatColor.GRAY + "Owner: " + ChatColor.WHITE + lookupName);
        sender.sendMessage(ChatColor.GRAY + "Littles: " + ChatColor.WHITE + data.getLittles().size());
        sender.sendMessage(ChatColor.GRAY + "Mood: " + ChatColor.WHITE + data.getMoodTier().name());
        sender.sendMessage(ChatColor.GRAY + "Home: " + ChatColor.WHITE + data.getHomeWorld()
                + " " + (int) data.getHomeX() + "," + (int) data.getHomeY() + "," + (int) data.getHomeZ());
        sender.sendMessage(ChatColor.GRAY + "Dormant: " + ChatColor.WHITE + data.isDormant());
        sender.sendMessage(ChatColor.GRAY + "Active: " + ChatColor.WHITE
                + mgr.getActiveNannies().containsKey(data.getNannyUUID()));
        return true;
    }

    private boolean handleSettings(CommandSender sender) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.RED + "Players only.");
            return true;
        }
        NannyMenu.open((Player) sender, plugin);
        return true;
    }

    private boolean handleSetHome(CommandSender sender) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.RED + "Players only.");
            return true;
        }
        Player p = (Player) sender;
        NannyManager mgr = plugin.getNannyManager();
        if (mgr == null) { p.sendMessage(ChatColor.RED + "Nanny system not initialised."); return true; }
        NannyData data = mgr.getNannyForOwner(p.getUniqueId());
        if (data == null) { p.sendMessage(ChatColor.RED + "You don't own a Nanny."); return true; }
        if (mgr.isLittleLeashedAnywhere(p.getUniqueId())) {
            p.sendMessage(ChatColor.RED + "You can't change your home while on a Nanny's leash.");
            return true;
        }
        mgr.setHome(data.getNannyUUID(), p.getLocation());
        p.sendMessage(ChatColor.GREEN + "Nanny home set to your current location.");
        return true;
    }

    private boolean handleClearHome(CommandSender sender) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.RED + "Players only.");
            return true;
        }
        Player p = (Player) sender;
        NannyManager mgr = plugin.getNannyManager();
        if (mgr == null) { p.sendMessage(ChatColor.RED + "Nanny system not initialised."); return true; }
        NannyData data = mgr.getNannyForOwner(p.getUniqueId());
        if (data == null) { p.sendMessage(ChatColor.RED + "You don't own a Nanny."); return true; }
        if (mgr.isLittleLeashedAnywhere(p.getUniqueId())) {
            p.sendMessage(ChatColor.RED + "You can't clear your home while on a Nanny's leash.");
            return true;
        }
        if (!data.isHomeSet()) {
            p.sendMessage(ChatColor.YELLOW + "No home was set.");
            return true;
        }
        mgr.clearHome(data.getNannyUUID());
        p.sendMessage(ChatColor.GREEN + "Nanny home cleared. Leash discipline is now disabled until you set a new home.");
        return true;
    }

    private boolean handleRelease(CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.RED + "Players only.");
            return true;
        }
        Player owner = (Player) sender;
        NannyManager mgr = plugin.getNannyManager();
        if (mgr == null) { owner.sendMessage(ChatColor.RED + "Nanny system not initialised."); return true; }
        NannyData data = mgr.getNannyForOwner(owner.getUniqueId());
        if (data == null) { owner.sendMessage(ChatColor.RED + "You don't own a Nanny."); return true; }
        UUID littleUUID;
        if (args.length >= 2) {
            OfflinePlayer target = Bukkit.getOfflinePlayer(args[1]);
            if (target == null || target.getUniqueId() == null) {
                owner.sendMessage(ChatColor.RED + "Unknown player: " + args[1]);
                return true;
            }
            littleUUID = target.getUniqueId();
        } else {
            // Default to releasing self (owner == little in the typical case)
            littleUUID = owner.getUniqueId();
        }
        if (!data.isLeashed(littleUUID)) {
            owner.sendMessage(ChatColor.YELLOW + "That player isn't currently on your Nanny's leash.");
            return true;
        }
        mgr.releaseLeash(data.getNannyUUID(), littleUUID);
        owner.sendMessage(ChatColor.GREEN + "Released.");
        return true;
    }

    private boolean handleSummon(CommandSender sender) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.RED + "Players only.");
            return true;
        }
        Player p = (Player) sender;
        NannyManager mgr = plugin.getNannyManager();
        if (mgr == null) { p.sendMessage(ChatColor.RED + "Nanny system not initialised."); return true; }
        NannyData data = mgr.getNannyForOwner(p.getUniqueId());
        if (data == null) { p.sendMessage(ChatColor.RED + "You don't own a Nanny."); return true; }
        mgr.summonToPlayer(data.getNannyUUID(), p);
        p.sendMessage(ChatColor.GREEN + "Nanny summoned.");
        return true;
    }

    private boolean handleReload(CommandSender sender) {
        if (!sender.isOp() && !sender.hasPermission("accidentprone.nanny.admin")) {
            sender.sendMessage(ChatColor.RED + "No permission.");
            return true;
        }
        // Read config.yml from disk first: the AI providers and the membership unlock are
        // built from plugin.getConfig(), which loadGlobalConfig() alone does not refresh.
        plugin.reloadConfig();
        plugin.loadGlobalConfig();
        NannyManager mgr = plugin.getNannyManager();
        if (mgr != null) mgr.reload();
        plugin.getNannyRoom().refreshAndLog();   // one clear line about the Nanny chat room
        sender.sendMessage(ChatColor.GREEN + "Nanny config reloaded.");
        return true;
    }

    /**
     * /nanny permit <player> <subject> yes|no [minutes] -- the OWNER of the little's
     * Nanny (or an admin) sets a permission directly. "no" is a locked denial the
     * model cannot lift (expires after [minutes] if given); "yes" is a grant for
     * [minutes] (default: the ledger's grant time).
     */
    private boolean handlePermit(CommandSender sender, String[] args) {
        if (args.length < 4) {
            sender.sendMessage(ChatColor.YELLOW + "Usage: /nanny permit <player> <potty|leave_home|change_self|remove_clothing> yes|no [minutes]");
            return true;
        }
        com.storynook.nanny.PermissionLedger.Subject subject =
                com.storynook.nanny.PermissionLedger.Subject.fromWord(args[2]);
        if (subject == null) { sender.sendMessage(ChatColor.RED + "Unknown subject: " + args[2]); return true; }
        boolean yes;
        if (args[3].equalsIgnoreCase("yes")) yes = true;
        else if (args[3].equalsIgnoreCase("no")) yes = false;
        else { sender.sendMessage(ChatColor.RED + "Say yes or no."); return true; }
        long minutes = 0;
        if (args.length >= 5) {
            try { minutes = Long.parseLong(args[4]); } catch (NumberFormatException e) { minutes = -1; }
            if (minutes < 1 || minutes > 10080) { sender.sendMessage(ChatColor.RED + "Minutes must be 1-10080."); return true; }
        }
        org.bukkit.OfflinePlayer target = Bukkit.getPlayerExact(args[1]);
        if (target == null) { sender.sendMessage(ChatColor.RED + args[1] + " is not online."); return true; }
        NannyManager mgr = plugin.getNannyManager();
        if (mgr == null) { sender.sendMessage(ChatColor.RED + "Nanny system not initialised."); return true; }
        boolean admin = sender.isOp() || sender.hasPermission("accidentprone.nanny.admin");
        UUID senderId = sender instanceof Player ? ((Player) sender).getUniqueId() : null;
        UUID littleId = target.getUniqueId();
        List<UUID> nannyIds = mgr.getLittleToNannies().get(littleId);
        int changed = 0;
        long now = System.currentTimeMillis();
        if (nannyIds != null) {
            for (UUID nid : nannyIds) {
                NannyData d = mgr.getAllNannies().get(nid);
                if (d == null) continue;
                if (!admin && (senderId == null || !senderId.equals(d.getOwnerUUID()))) continue;
                com.storynook.nanny.PermissionLedger ledger = com.storynook.nanny.PermissionWiring.ledgerFor(plugin, d);
                if (yes) {
                    ledger.allowByOwner(littleId, subject, minutes * 60L, now);
                    // A yes to changing themselves frees the little from what she last put them in.
                    if (subject == com.storynook.nanny.PermissionLedger.Subject.CHANGE_SELF) d.clearPutInType(littleId);
                }
                else ledger.deny(littleId, subject, com.storynook.nanny.PermissionLedger.BY_OWNER, true,
                        minutes > 0 ? now + minutes * 60_000L : 0L, now);
                d.save(plugin.getDataFolder());
                changed++;
            }
        }
        if (changed == 0) {
            sender.sendMessage(ChatColor.RED + "You do not own a Nanny that looks after " + args[1] + ".");
            return true;
        }
        sender.sendMessage(ChatColor.GREEN + subject.name().toLowerCase() + " for " + args[1] + ": "
                + (yes ? "allowed" : "not allowed (locked)")
                + (minutes > 0 ? " for " + minutes + " min" : (yes ? " for the default time" : ""))
                + " (" + changed + " Nanny" + (changed == 1 ? "" : "s") + ").");
        return true;
    }

    private boolean handleRules(CommandSender sender, String[] args) {
        Player target;
        if (args.length >= 2) {
            if (!sender.isOp() && !sender.hasPermission("accidentprone.nanny.admin")) {
                sender.sendMessage(ChatColor.RED + "No permission to view others.");
                return true;
            }
            target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(ChatColor.RED + args[1] + " is not online.");
                return true;
            }
        } else if (sender instanceof Player) {
            target = (Player) sender;
        } else {
            sender.sendMessage(ChatColor.YELLOW + "Usage: /nanny rules <player>");
            return true;
        }
        NannyManager mgr = plugin.getNannyManager();
        if (mgr == null) { sender.sendMessage(ChatColor.RED + "Nanny system not initialised."); return true; }
        NannyChatEngine engine = mgr.getChatEngine();
        if (engine == null) { sender.sendMessage(ChatColor.RED + "Nanny chat is not active."); return true; }
        UUID id = target.getUniqueId();
        // As a little first, then as an owner (same two ways a Nanny relates to a player).
        NannyData data = null;
        List<UUID> nannyIds = mgr.getLittleToNannies().get(id);
        if (nannyIds != null) {
            for (UUID nid : nannyIds) {
                NannyData d = mgr.getAllNannies().get(nid);
                if (d != null) { data = d; break; }
            }
        }
        if (data == null) data = mgr.getNannyForOwner(id);
        if (data == null) {
            sender.sendMessage(ChatColor.GRAY + target.getName() + " has no Nanny.");
            return true;
        }
        String mood = data.getMoodTier() == null ? "CARING" : data.getMoodTier().name();
        sender.sendMessage(ChatColor.GOLD + "=== " + data.getName() + "'s rules (" + mood + ") ===");
        int n = 1;
        for (com.storynook.nanny.NannyRules.Rule r : engine.rulesFor(data)) {
            sender.sendMessage(ChatColor.WHITE + "" + n + ". " + r.text + ChatColor.GRAY + "  (" + r.score + ")");
            n++;
        }
        if (n == 1) sender.sendMessage(ChatColor.GRAY + "No special rules.");
        com.storynook.nanny.BehaviorScoreboard sb = mgr.getBehaviorScoreboard();
        if (sb != null) {
            int score = sb.getScore(data, id);
            int streak = sb.getStreak(data, id);
            sender.sendMessage(ChatColor.GRAY + "Your behaviour score: " + ChatColor.WHITE + score
                    + ChatColor.GRAY + "  (streak " + streak + ")");
            sender.sendMessage(ChatColor.GRAY + engine.describeScore(score));
        }
        return true;
    }

    private boolean handleAiStats(CommandSender sender) {
        if (!sender.isOp() && !sender.hasPermission("accidentprone.nanny.admin")) {
            sender.sendMessage(ChatColor.RED + "No permission.");
            return true;
        }
        NannyManager mgr = plugin.getNannyManager();
        NannyChatEngine engine = mgr == null ? null : mgr.getChatEngine();
        com.storynook.nanny.AiRequestQueue.Stats s = engine == null ? null : engine.getAiStats();
        if (s == null) {
            sender.sendMessage(ChatColor.RED + "AI chat is not active.");
            return true;
        }
        sender.sendMessage(ChatColor.GOLD + "AI queue: " + s.running + "/" + s.maxConcurrent
                + " running, " + s.waiting + "/" + s.maxQueued + " waiting");
        sender.sendMessage(ChatColor.GRAY + "Completed: " + s.completed + "   Refused: " + s.rejected
                + "   Expired: " + s.expired);
        sender.sendMessage(ChatColor.GRAY + "Average wait: " + s.avgWaitMs + " ms   Average reply time: "
                + s.avgLatencyMs + " ms");
        sender.sendMessage(ChatColor.GRAY + "Tokens: " + s.promptTokens + " in, " + s.completionTokens + " out");
        long[] ps = engine.getPromptStats();
        long realAvg = s.completed == 0 ? 0 : s.promptTokens / s.completed;
        sender.sendMessage(ChatColor.GRAY + "Average prompt: ~" + ps[1] + " tokens estimated over " + ps[0]
                + " requests since start (the model counted " + realAvg + " per request). Limit: Nanny.Chat.AI.Prompt_Budget_Tokens.");
        String addr = engine.describeAiAddress();
        if (addr != null) sender.sendMessage(ChatColor.GRAY + "AI address: " + addr);
        return true;
    }

    private void sendUsage(CommandSender sender) {
        sender.sendMessage(ChatColor.GOLD + "Nanny commands:");
        sender.sendMessage(ChatColor.GRAY + "  /nanny give <player> [name]");
        sender.sendMessage(ChatColor.GRAY + "  /nanny list");
        sender.sendMessage(ChatColor.GRAY + "  /nanny remove <player>");
        sender.sendMessage(ChatColor.GRAY + "  /nanny info [player]");
        sender.sendMessage(ChatColor.GRAY + "  /nanny settings");
        sender.sendMessage(ChatColor.GRAY + "  /nanny sethome");
        sender.sendMessage(ChatColor.GRAY + "  /nanny clearhome");
        sender.sendMessage(ChatColor.GRAY + "  /nanny release [<player>]");
        sender.sendMessage(ChatColor.GRAY + "  /nanny summon");
        sender.sendMessage(ChatColor.GRAY + "  /nanny reload");
        sender.sendMessage(ChatColor.GRAY + "  /nanny rules [player]");
        sender.sendMessage(ChatColor.GRAY + "  /nanny permit <player> <subject> yes|no [minutes]");
        sender.sendMessage(ChatColor.GRAY + "  /nanny aistats");
        sender.sendMessage(ChatColor.GRAY + "  /nanny usage [player]");
        if (isAdmin(sender) || !(sender instanceof Player)) {
            sender.sendMessage(ChatColor.GRAY + "  /nanny credit <add|remove|show> <player> [dollars] [note]");
        }
    }

    private static boolean isAdmin(CommandSender sender) {
        return sender.isOp() || sender.hasPermission("accidentprone.nanny.admin");
    }

    /** Online player, else an offline player who has played here; null if neither. */
    @SuppressWarnings("deprecation")
    private static OfflinePlayer findPlayer(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) return online;
        OfflinePlayer off = Bukkit.getOfflinePlayer(name);
        return off.hasPlayedBefore() ? off : null;
    }

    private boolean handleUsage(CommandSender sender, String[] args) {
        com.storynook.nanny.AiUsageStore store = plugin.getAiUsageStore();
        if (store == null || !store.isEnabled()) {
            sender.sendMessage(ChatColor.GRAY + "AI chat usage is not tracked on this server.");
            return true;
        }
        OfflinePlayer target;
        if (args.length >= 2) {
            target = findPlayer(args[1]);
            if (target == null) {
                sender.sendMessage(ChatColor.RED + "Unknown player: " + args[1]);
                return true;
            }
            boolean self = sender instanceof Player && ((Player) sender).getUniqueId().equals(target.getUniqueId());
            if (!self && !isAdmin(sender)) {
                sender.sendMessage(ChatColor.RED + "No permission to view others.");
                return true;
            }
        } else if (sender instanceof Player) {
            target = (Player) sender;
        } else {
            sender.sendMessage(ChatColor.YELLOW + "Usage: /nanny usage <player>");
            return true;
        }
        UUID id = target.getUniqueId();
        java.time.LocalDate today = java.time.LocalDate.now();
        com.storynook.nanny.AiUsageBook book = store.book();
        String tier = store.tierOf(id);
        long allowance = book.allowance(tier);
        long used, starterLeft, purchased;
        boolean starterGranted;
        synchronized (book) {
            com.storynook.nanny.AiUsageBook.Account a = book.get(id, today);
            used = a.usedMonth;
            starterLeft = a.starterLeft;
            purchased = a.purchased;
            starterGranted = a.starterGranted;
        }
        String name = target.getName() != null ? target.getName() : id.toString();
        sender.sendMessage(ChatColor.GOLD + "AI chat allowance for " + name);
        sender.sendMessage(ChatColor.GRAY + "Tier: " + ChatColor.WHITE + (tier == null ? "none" : tier));
        sender.sendMessage(ChatColor.GRAY + "This month: " + ChatColor.WHITE
                + com.storynook.nanny.AiUsageStore.formatMoney(used) + " of "
                + com.storynook.nanny.AiUsageStore.formatMoney(allowance) + " used");
        if (starterGranted) {
            sender.sendMessage(ChatColor.GRAY + "Starter credit left: " + ChatColor.WHITE
                    + com.storynook.nanny.AiUsageStore.formatMoney(starterLeft));
        }
        sender.sendMessage(ChatColor.GRAY + "Purchased credit: " + ChatColor.WHITE
                + com.storynook.nanny.AiUsageStore.formatMoney(purchased));
        sender.sendMessage(ChatColor.GRAY + "Monthly allowance resets on "
                + com.storynook.nanny.AiUsageStore.formatResetDate(
                        com.storynook.nanny.AiUsageBook.resetDate(today)));
        return true;
    }

    /** /nanny credit add|remove|show <player> [dollars] [note...] : console or admin only. */
    private boolean handleCredit(CommandSender sender, String[] args) {
        boolean console = sender instanceof org.bukkit.command.ConsoleCommandSender;
        if (!console && !isAdmin(sender)) {
            sender.sendMessage(ChatColor.RED + "No permission.");
            return true;
        }
        com.storynook.nanny.AiUsageStore store = plugin.getAiUsageStore();
        if (store == null || !store.isEnabled()) {
            sender.sendMessage(ChatColor.GRAY + "AI chat usage is not tracked on this server.");
            return true;
        }
        String action = args.length >= 2 ? args[1].toLowerCase() : "";
        boolean show = action.equals("show");
        if (!show && !action.equals("add") && !action.equals("remove")) {
            sender.sendMessage(ChatColor.YELLOW + "Usage: /nanny credit <add|remove|show> <player> [dollars] [note...]");
            return true;
        }
        if (args.length < 3 || (!show && args.length < 4)) {
            sender.sendMessage(ChatColor.YELLOW + (show
                    ? "Usage: /nanny credit show <player>"
                    : "Usage: /nanny credit " + action + " <player> <dollars> [note...]"));
            return true;
        }
        OfflinePlayer target = findPlayer(args[2]);
        if (target == null) {
            sender.sendMessage(ChatColor.RED + "Unknown player: " + args[2]);
            return true;
        }
        UUID id = target.getUniqueId();
        String name = target.getName() != null ? target.getName() : args[2];
        java.time.LocalDate today = java.time.LocalDate.now();
        com.storynook.nanny.AiUsageBook book = store.book();
        if (show) {
            long purchased;
            synchronized (book) { purchased = book.get(id, today).purchased; }
            sender.sendMessage(ChatColor.GRAY + name + " has purchased credit: " + ChatColor.WHITE
                    + com.storynook.nanny.AiUsageStore.formatMoney(purchased));
            return true;
        }
        double dollars;
        try {
            dollars = Double.parseDouble(args[3]);
        } catch (NumberFormatException e) {
            dollars = Double.NaN;
        }
        if (Double.isNaN(dollars) || Double.isInfinite(dollars) || dollars <= 0 || dollars > 1000) {
            sender.sendMessage(ChatColor.RED + "The amount must be a number above 0 and at most 1000 dollars.");
            return true;
        }
        long micros = com.storynook.nanny.AiUsageBook.toMicros(dollars);
        if (micros <= 0) {
            sender.sendMessage(ChatColor.RED + "That amount is too small.");
            return true;
        }
        long oldBalance;
        long newBalance;
        synchronized (book) {
            oldBalance = book.get(id, today).purchased;
            newBalance = book.addCredit(id, action.equals("add") ? micros : -micros, today);
        }
        // What really changed: a removal cannot take the balance below 0.
        long changed = Math.abs(newBalance - oldBalance);
        store.saveSoon();
        String note = args.length >= 5 ? joinFromIndex(args, 4) : "";
        String by = console ? "CONSOLE" : sender.getName();
        store.appendCreditLog(com.storynook.nanny.AiUsageStore.creditLogLine(
                java.time.Instant.now(), by, action, name, id, changed, newBalance, note));
        sender.sendMessage(ChatColor.GREEN + (action.equals("add") ? "Added " : "Removed ")
                + com.storynook.nanny.AiUsageStore.formatMoney(changed) + (action.equals("add") ? " to " : " from ")
                + name + ". Purchased credit is now "
                + com.storynook.nanny.AiUsageStore.formatMoney(newBalance) + ".");
        return true;
    }

    private static String joinFromIndex(String[] arr, int start) {
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < arr.length; i++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(arr[i]);
        }
        return sb.toString();
    }

    /**
     * /nanny lockroom — collects every door, trapdoor, and lever within a
     * 16-block cube around the issuing owner into the owner's Nanny's
     * lockedRoomBlocks list. Requires ROOM_LOCKDOWN capability.
     */
    private boolean handleLockRoom(org.bukkit.command.CommandSender sender) {
        if (!(sender instanceof org.bukkit.entity.Player)) {
            sender.sendMessage(org.bukkit.ChatColor.RED + "Players only.");
            return true;
        }
        org.bukkit.entity.Player player = (org.bukkit.entity.Player) sender;
        com.storynook.nanny.NannyManager mgr = plugin.getNannyManager();
        if (mgr == null) {
            player.sendMessage(org.bukkit.ChatColor.RED + "Nanny system not initialised.");
            return true;
        }
        com.storynook.nanny.NannyData data = mgr.getNannyForOwner(player.getUniqueId());
        if (data == null) {
            player.sendMessage(org.bukkit.ChatColor.RED + "You don't own a Nanny.");
            return true;
        }
        if (!com.storynook.nanny.NannyPolicy.allows(data, com.storynook.nanny.Capability.ROOM_LOCKDOWN)) {
            player.sendMessage(org.bukkit.ChatColor.RED + "Room lockdown requires WARDEN mood (or CUSTOM with the toggle on).");
            return true;
        }

        java.util.List<String> blocks = data.getLockedRoomBlocks();
        blocks.clear();
        org.bukkit.Location origin = player.getLocation();
        org.bukkit.World w = origin.getWorld();
        if (w == null) return true;
        int r = 16;
        int hx = origin.getBlockX(), hy = origin.getBlockY(), hz = origin.getBlockZ();
        int count = 0;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                for (int dy = -4; dy <= 4; dy++) {
                    org.bukkit.block.Block b = w.getBlockAt(hx + dx, hy + dy, hz + dz);
                    if (isDoorOrLever(b.getType())) {
                        blocks.add(w.getName() + "," + b.getX() + "," + b.getY() + "," + b.getZ());
                        count++;
                    }
                }
            }
        }
        data.save(plugin.getDataFolder());
        player.sendMessage(org.bukkit.ChatColor.GREEN + "Room locked: " + count + " block(s) sealed.");
        return true;
    }

    private boolean handleUnlockRoom(org.bukkit.command.CommandSender sender) {
        if (!(sender instanceof org.bukkit.entity.Player)) {
            sender.sendMessage(org.bukkit.ChatColor.RED + "Players only.");
            return true;
        }
        org.bukkit.entity.Player player = (org.bukkit.entity.Player) sender;
        com.storynook.nanny.NannyManager mgr = plugin.getNannyManager();
        if (mgr == null) return true;
        com.storynook.nanny.NannyData data = mgr.getNannyForOwner(player.getUniqueId());
        if (data == null) {
            player.sendMessage(org.bukkit.ChatColor.RED + "You don't own a Nanny.");
            return true;
        }
        int n = data.getLockedRoomBlocks().size();
        data.getLockedRoomBlocks().clear();
        data.save(plugin.getDataFolder());
        player.sendMessage(org.bukkit.ChatColor.GREEN + "Room unlocked: " + n + " block(s) released.");
        return true;
    }

    private static boolean isDoorOrLever(org.bukkit.Material m) {
        switch (m) {
            case OAK_DOOR: case SPRUCE_DOOR: case BIRCH_DOOR: case JUNGLE_DOOR:
            case ACACIA_DOOR: case DARK_OAK_DOOR: case CRIMSON_DOOR: case WARPED_DOOR:
            case IRON_DOOR:
            case OAK_TRAPDOOR: case SPRUCE_TRAPDOOR: case BIRCH_TRAPDOOR: case JUNGLE_TRAPDOOR:
            case ACACIA_TRAPDOOR: case DARK_OAK_TRAPDOOR: case CRIMSON_TRAPDOOR: case WARPED_TRAPDOOR:
            case IRON_TRAPDOOR:
            case LEVER:
                return true;
            default:
                return false;
        }
    }

    private boolean handleLink(org.bukkit.command.CommandSender sender, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.RED + "Only players can link memberships.");
            return true;
        }
        if (!plugin.getConfig().getBoolean("Nanny.Membership.Allow_Linking", true)) {
            sender.sendMessage(ChatColor.GRAY + "Membership linking is not enabled on this server.");
            return true;
        }
        Player p = (Player) sender;
        if (args.length < 2) {
            sender.sendMessage(ChatColor.YELLOW + "Usage: /nanny link <patreon|subscribestar> [code|state]");
            return true;
        }
        String provider = args[1].toLowerCase();

        // Find the concrete provider from the composite
        com.storynook.nanny.MembershipProvider root = plugin.getNannyManager().getMembershipProvider();
        com.storynook.nanny.membership.PatreonMembershipProvider patreon = null;
        com.storynook.nanny.membership.SubscribestarMembershipProvider ss = null;
        if (root instanceof com.storynook.nanny.membership.CompositeMembershipProvider) {
            for (com.storynook.nanny.MembershipProvider mp :
                    ((com.storynook.nanny.membership.CompositeMembershipProvider) root).getProviders()) {
                if (mp instanceof com.storynook.nanny.membership.PatreonMembershipProvider)
                    patreon = (com.storynook.nanny.membership.PatreonMembershipProvider) mp;
                if (mp instanceof com.storynook.nanny.membership.SubscribestarMembershipProvider)
                    ss = (com.storynook.nanny.membership.SubscribestarMembershipProvider) mp;
            }
        }

        if (args.length == 2) {
            // Send the authorize URL
            String url;
            if ("patreon".equals(provider) && patreon != null) {
                url = patreon.buildAuthorizeUrl(p.getUniqueId());
            } else if ("subscribestar".equals(provider) && ss != null) {
                url = ss.buildAuthorizeUrl(p.getUniqueId());
            } else {
                sender.sendMessage(ChatColor.RED + "That provider is not enabled on this server.");
                return true;
            }
            net.md_5.bungee.api.chat.TextComponent msg = new net.md_5.bungee.api.chat.TextComponent(
                    ChatColor.AQUA + "[Click here to link your " + provider + " account]");
            msg.setClickEvent(new net.md_5.bungee.api.chat.ClickEvent(
                    net.md_5.bungee.api.chat.ClickEvent.Action.OPEN_URL, url));
            p.spigot().sendMessage(msg);
            p.sendMessage(ChatColor.GRAY + "After authorizing, copy the code from the redirect page,");
            p.sendMessage(ChatColor.GRAY + "then run " + ChatColor.WHITE + "/nanny link " + provider + " <code>");
            return true;
        }

        // Code-paste path: args[2] = "code|state"
        String combined = args[2];
        int pipe = combined.indexOf('|');
        if (pipe < 0) {
            sender.sendMessage(ChatColor.RED + "Bad code format. Paste the full code from the redirect page.");
            return true;
        }
        final String code = combined.substring(0, pipe);
        final String state = combined.substring(pipe + 1);

        if ("patreon".equals(provider) && patreon != null) {
            final com.storynook.nanny.membership.PatreonMembershipProvider pp = patreon;
            org.bukkit.Bukkit.getScheduler().runTaskAsynchronously(plugin, new Runnable() {
                @Override public void run() {
                    try {
                        boolean ok = pp.linkFromCode(p.getUniqueId(), code, state);
                        final String msg2 = ok
                                ? ChatColor.GREEN + "[Nanny] Linked! AI tier unlocked for active patrons."
                                : ChatColor.YELLOW + "[Nanny] Linked, but no active subscription was found.";
                        org.bukkit.Bukkit.getScheduler().runTask(plugin, new Runnable() {
                            @Override public void run() { if (p.isOnline()) p.sendMessage(msg2); }
                        });
                    } catch (Exception e) {
                        final String err = e.getMessage();
                        org.bukkit.Bukkit.getScheduler().runTask(plugin, new Runnable() {
                            @Override public void run() { if (p.isOnline()) p.sendMessage(ChatColor.RED + "[Nanny] Link failed: " + err); }
                        });
                    }
                }
            });
            return true;
        }
        if ("subscribestar".equals(provider) && ss != null) {
            final com.storynook.nanny.membership.SubscribestarMembershipProvider sp = ss;
            org.bukkit.Bukkit.getScheduler().runTaskAsynchronously(plugin, new Runnable() {
                @Override public void run() {
                    try {
                        boolean ok = sp.linkFromCode(p.getUniqueId(), code, state);
                        final String msg2 = ok
                                ? ChatColor.GREEN + "[Nanny] Linked! AI tier unlocked."
                                : ChatColor.YELLOW + "[Nanny] Linked, but no active subscription was found.";
                        org.bukkit.Bukkit.getScheduler().runTask(plugin, new Runnable() {
                            @Override public void run() { if (p.isOnline()) p.sendMessage(msg2); }
                        });
                    } catch (Exception e) {
                        final String err = e.getMessage();
                        org.bukkit.Bukkit.getScheduler().runTask(plugin, new Runnable() {
                            @Override public void run() { if (p.isOnline()) p.sendMessage(ChatColor.RED + "[Nanny] Link failed: " + err); }
                        });
                    }
                }
            });
            return true;
        }
        sender.sendMessage(ChatColor.RED + "That provider is not enabled on this server.");
        return true;
    }

    private boolean handleUnlink(org.bukkit.command.CommandSender sender) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(ChatColor.RED + "Only players can unlink.");
            return true;
        }
        Player p = (Player) sender;
        com.storynook.PlayerStatsManagement.PlayerStats stats = plugin.getPlayerStats(p.getUniqueId());
        if (stats == null) {
            sender.sendMessage(ChatColor.RED + "Stats not loaded.");
            return true;
        }
        stats.setNannyMembershipProvider("");
        stats.setNannyMembershipEmail("");
        stats.setNannyMembershipRefreshToken("");
        stats.setNannyMembershipTier("");
        stats.setNannyMembershipStatus("UNLINKED");
        stats.setNannyMembershipLastCheck("");
        com.storynook.PlayerStatsManagement.SavePlayerStats.savePlayerStats(p);
        sender.sendMessage(ChatColor.GREEN + "[Nanny] Membership unlinked.");
        return true;
    }

    private boolean handleRefresh(org.bukkit.command.CommandSender sender, String[] args) {
        if (!sender.hasPermission("accidentprone.nanny.admin") && !sender.isOp()) {
            sender.sendMessage(ChatColor.RED + "/nanny refresh requires admin permission.");
            return true;
        }
        java.util.UUID target = null;
        if (args.length >= 2) {
            Player tp = org.bukkit.Bukkit.getPlayerExact(args[1]);
            if (tp != null) target = tp.getUniqueId();
        } else if (sender instanceof Player) {
            target = ((Player) sender).getUniqueId();
        }
        if (target == null) {
            sender.sendMessage(ChatColor.YELLOW + "Usage: /nanny refresh [player]");
            return true;
        }
        plugin.getNannyManager().getMembershipProvider().refresh(target);
        sender.sendMessage(ChatColor.GRAY + "Refresh dispatched.");
        return true;
    }
}
