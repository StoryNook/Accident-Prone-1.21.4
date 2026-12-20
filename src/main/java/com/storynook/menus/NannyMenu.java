package com.storynook.menus;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;

import com.storynook.Plugin;
import com.storynook.nanny.BehaviorScoreboard;
import com.storynook.nanny.Capability;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyManager;

import net.md_5.bungee.api.ChatColor;

public class NannyMenu implements Listener {

    private static final String TITLE_GENERAL  = "Nanny Settings";
    private static final String TITLE_LITTLES    = "Nanny Littles";
    private static final String TITLE_BEHAVIOR = "Nanny Behavior";
    private static final String TITLE_SUPPLIES = "Nanny Supplies";
    private static final String TITLE_ADVANCED = "Nanny Advanced";
    private static final String TITLE_ORES = "Nanny Ore Call-outs";
    /** The small menu a little (not the owner) gets by right-clicking their Nanny: join or leave her chat room. */
    private static final String TITLE_ROOM = "Nanny Chat";

    private final Plugin plugin;

    // Per-player paging for littles tab
    private static final Map<UUID, Integer> littlesPage = new HashMap<>();
    // Which Nanny's chat-room menu each little has open
    private static final Map<UUID, UUID> roomMenuNanny = new HashMap<>();
    // Maps player-head display name -> target UUID for littles tab clicks
    private static final Map<String, UUID> littleHeadMap = new HashMap<>();
    // What the Supplies view showed in slots 18-35 when it was filled, per viewing player. On close only the
    // slots the player changed are written back, so what she ate/restocked/crafted meanwhile is kept.
    private static final Map<UUID, ItemStack[]> suppliesSnapshots = new HashMap<>();

    public NannyMenu(Plugin plugin) {
        this.plugin = plugin;
    }

    // ---------- Visual helpers ----------

    private static final String BULLET_ON  = ChatColor.GREEN + "▶ ";
    private static final String BULLET_OFF = ChatColor.DARK_GRAY + "• ";

    private static ItemStack glow(ItemStack item) {
        ItemMeta m = item.getItemMeta();
        if (m == null) return item;
        m.addEnchant(Enchantment.UNBREAKING, 1, true);
        m.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        item.setItemMeta(m);
        return item;
    }

    private static NamespacedKey capKey(Plugin plugin) {
        return new NamespacedKey(plugin, "nanny_capability");
    }

    private static void tagCapability(ItemStack item, Capability cap, Plugin plugin) {
        ItemMeta m = item.getItemMeta();
        if (m == null) return;
        m.getPersistentDataContainer().set(capKey(plugin), PersistentDataType.STRING, cap.name());
        item.setItemMeta(m);
    }

    private static Capability readCapability(ItemStack item, Plugin plugin) {
        if (item == null) return null;
        ItemMeta m = item.getItemMeta();
        if (m == null) return null;
        String stored = m.getPersistentDataContainer().get(capKey(plugin), PersistentDataType.STRING);
        if (stored == null) return null;
        try { return Capability.valueOf(stored); }
        catch (IllegalArgumentException e) { return null; }
    }

    // Friendly title + bullet-list description per Capability (player-facing).
    private static final Map<Capability, String[]> CAP_INFO = new EnumMap<>(Capability.class);
    static {
        CAP_INFO.put(Capability.POTTY_REMINDERS, new String[] {
            "Potty Reminders",
            "Sends in-chat reminders when a little's bladder",
            "or bowels get high.",
            "Heads-up only - never forces an action."
        });
        CAP_INFO.put(Capability.ARMOR_LOCK, new String[] {
            "Armor Lock",
            "Prevents the little from removing their pants",
            "or diaper armor on their own.",
            "Nanny / caregiver must unlock to change them."
        });
        CAP_INFO.put(Capability.CRIB_PLACEMENT, new String[] {
            "Crib Placement",
            "When a little gets tired the Nanny walks them",
            "to the nearest 'Crib' armor stand and seats them.",
            "Auto-disables once the little sleeps it off."
        });
        CAP_INFO.put(Capability.BLOCK_CAREGIVERS, new String[] {
            "Block Other Caregivers",
            "Other players' caregiver actions are denied",
            "on this Nanny's littles.",
            "Useful when you want exclusive control."
        });
        CAP_INFO.put(Capability.FORCE_FEED_LAXATIVE, new String[] {
            "Force-Feed Laxative",
            "Nanny may give a little a laxative when their",
            "bowels stay too low for too long.",
            "Bowels feature must be enabled."
        });
        CAP_INFO.put(Capability.FORCE_FEED_DIURETIC, new String[] {
            "Force-Feed Diuretic",
            "Nanny may give a little a diuretic when their",
            "behaviour calls for a punishment: their bladder",
            "fills faster for a while. Accidents must be enabled."
        });
        CAP_INFO.put(Capability.BINDING_LEGGINGS, new String[] {
            "Binding Leggings (diaper lock)",
            "Nanny can lock a little's diaper on: they cannot",
            "change out of it, but may still use a toilet.",
            "Requires the Binding Diapers global flag."
        });
        CAP_INFO.put(Capability.LOCKING_PANTS, new String[] {
            "Locking Pants",
            "Nanny can lock pants over the locked diaper: the",
            "little can neither change nor use a toilet. When",
            "the pants come off, the diaper lock stays."
        });
        CAP_INFO.put(Capability.LEASH_WARD, new String[] {
            "Leash Little",
            "Nanny can attach a lead to a little and walk",
            "them around the world.",
            "Little cannot detach the lead themselves."
        });
        CAP_INFO.put(Capability.HYPNOSIS_USE, new String[] {
            "Hypnosis Use",
            "Nanny can use the hypnosis clock on a little",
            "to apply trigger words.",
            "Requires the Hypnosis global flag."
        });
        CAP_INFO.put(Capability.ROOM_LOCKDOWN, new String[] {
            "Room Lockdown",
            "Nanny can mark a room and prevent the little",
            "from leaving the area until released.",
            "Cancels on disconnect / Nanny death."
        });
        CAP_INFO.put(Capability.EVIL_CRAFTING, new String[] {
            "Evil Crafting",
            "Unlocks the cursed crafting recipes",
            "(binding diapers, etc).",
            "Only relevant if Evil supplies are enabled."
        });
        CAP_INFO.put(Capability.DIAPER_PUNISHMENT, new String[] {
            "Diaper Punishment",
            "Lock the little into a binding diaper, block their",
            "toilet use for 1-30 Minecraft days. 3 violations",
            "escalate to cursed indestructible pants."
        });
        CAP_INFO.put(Capability.TRAP_USE, new String[] {
            "Use Traps",
            "Nanny can put a little in a trap she has",
            "seen used in her home: on the owner's word,",
            "or as a discipline of her own.",
            "(Held back: not in this update.)"
        });
        CAP_INFO.put(Capability.BASIC_CARE, new String[] {
            "Basic Care",
            "Always-on baseline behavior - feeding,",
            "hydrating, comforting.",
            "Cannot be disabled."
        });
    }

    private static String[] capInfo(Capability cap) {
        String[] info = CAP_INFO.get(cap);
        if (info != null) return info;
        return new String[] { cap.name(), ChatColor.GRAY + "(no description available)" };
    }

    // Mood tier descriptions surfaced on the wool buttons.
    private static String[] moodDescription(NannyData.MoodTier tier) {
        switch (tier) {
            case SWEET:  return new String[] {
                "Permissive - reminders only, no enforcement.",
                "Best for casual / story play."
            };
            case CARING: return new String[] {
                "Default. Light reminders, no force.",
                "Standard caregiver behavior."
            };
            case STRICT: return new String[] {
                "Enforces armor lock + crib placement.",
                "Tired littles get walked to a crib."
            };
            case WARDEN: return new String[] {
                "Full enforcement: blocks other caregivers,",
                "force-feeds laxatives, leashes, room lockdown."
            };
            case CUSTOM: return new String[] {
                "Pick exactly which capabilities are on",
                "in the Advanced tab."
            };
            default: return new String[] { "" };
        }
    }

    // ---------- Entry point ----------

    public static void open(Player player, Plugin plugin) {
        openGeneral(player, plugin);
    }

    private static NannyData getOwnedNanny(Player player, Plugin plugin) {
        NannyManager mgr = plugin.getNannyManager();
        if (mgr == null) return null;
        return mgr.getNannyForOwner(player.getUniqueId());
    }

    // ---------- General tab ----------

    public static void openGeneral(Player player, Plugin plugin) {
        Inventory menu = Bukkit.createInventory(player, 9 * 3, TITLE_GENERAL);
        NannyData data = getOwnedNanny(player, plugin);

        if (data == null) {
            ItemStack none = new ItemStack(Material.BARRIER);
            ItemMeta nm = none.getItemMeta();
            if (nm != null) {
                nm.setDisplayName(ChatColor.RED + "No Nanny");
                nm.setLore(Arrays.asList(
                    ChatColor.GRAY + "You don't own a Nanny.",
                    ChatColor.GRAY + "Ask an admin for a Nanny Egg."
                ));
                none.setItemMeta(nm);
            }
            menu.setItem(13, none);
            placeTabs(menu, "general");
            player.openInventory(menu);
            return;
        }

        ItemStack name = new ItemStack(Material.NAME_TAG);
        ItemMeta nameMeta = name.getItemMeta();
        if (nameMeta != null) {
            nameMeta.setDisplayName(ChatColor.AQUA + "Nanny Name");
            nameMeta.setLore(Arrays.asList(
                ChatColor.GRAY + "Current: " + ChatColor.WHITE + data.getName(),
                ChatColor.YELLOW + "Click to rename"
            ));
            name.setItemMeta(nameMeta);
        }

        ItemStack skin = new ItemStack(Material.PLAYER_HEAD);
        ItemMeta skinMeta = skin.getItemMeta();
        if (skinMeta != null) {
            String shown = (data.getSkinUrl() == null || data.getSkinUrl().isEmpty())
                    ? "(default)"
                    : data.getSkinUrl();
            skinMeta.setDisplayName(ChatColor.AQUA + "Skin");
            skinMeta.setLore(Arrays.asList(
                ChatColor.GRAY + "Copies another player's skin by name.",
                ChatColor.GRAY + "Current: " + ChatColor.WHITE + shown,
                ChatColor.YELLOW + "Click to set"
            ));
            skin.setItemMeta(skinMeta);
        }

        boolean following = data.isFollowMode();
        ItemStack follow = new ItemStack(following ? Material.LEAD : Material.STRING);
        ItemMeta followMeta = follow.getItemMeta();
        if (followMeta != null) {
            followMeta.setDisplayName((following ? ChatColor.GREEN : ChatColor.GRAY) + "Follow Mode");
            followMeta.setLore(Arrays.asList(
                following ? ChatColor.GREEN + "✔ Following you" : ChatColor.GRAY + "✘ Staying put",
                ChatColor.GRAY + "When on, the Nanny walks after you",
                ChatColor.GRAY + "and teleports if you leave the area.",
                ChatColor.YELLOW + "Click to toggle"
            ));
            follow.setItemMeta(followMeta);
        }
        if (following) glow(follow);

        ItemStack home = new ItemStack(Material.RED_BED);
        ItemMeta homeMeta = home.getItemMeta();
        if (homeMeta != null) {
            homeMeta.setDisplayName(ChatColor.AQUA + "Set Home");
            homeMeta.setLore(Arrays.asList(
                ChatColor.GRAY + "Sets Nanny's home to your current location.",
                ChatColor.GRAY + "Radius: " + data.getHomeRadius() + " blocks"
            ));
            home.setItemMeta(homeMeta);
        }

        ItemStack summon = new ItemStack(Material.ENDER_PEARL);
        ItemMeta summonMeta = summon.getItemMeta();
        if (summonMeta != null) {
            summonMeta.setDisplayName(ChatColor.AQUA + "Summon");
            summonMeta.setLore(Arrays.asList(ChatColor.GRAY + "Teleport Nanny to you."));
            summon.setItemMeta(summonMeta);
        }

        menu.setItem(10, name);
        menu.setItem(12, skin);
        menu.setItem(14, follow);
        menu.setItem(16, home);

        com.storynook.nanny.home.HomeScanner homeScanner =
                plugin.getNannyManager() == null ? null : plugin.getNannyManager().getHomeScanner();
        boolean autoHome = data.isHomeAuto();
        com.storynook.nanny.home.HomeArea homeArea = homeScanner == null ? null : homeScanner.areaFor(data);
        ItemStack areaItem = new ItemStack(Material.FILLED_MAP);
        ItemMeta areaMeta = areaItem.getItemMeta();
        if (areaMeta != null) {
            areaMeta.setDisplayName(ChatColor.GREEN + "Home Area: " + (autoHome ? "Grows by itself" : "Fixed radius"));
            areaMeta.setLore(Arrays.asList(
                autoHome ? ChatColor.GRAY + "Home grows where you and her littles"
                         : ChatColor.GRAY + "Home is " + data.getHomeRadius() + " blocks round her home point.",
                autoHome ? ChatColor.GRAY + "build, open things and farm, and" : ChatColor.GRAY + "",
                autoHome ? ChatColor.GRAY + "shrinks where nothing happens." : ChatColor.GRAY + "",
                autoHome && homeArea != null
                        ? ChatColor.GRAY + "Now: " + homeArea.size() + " squares of 8 x 8 blocks" : ChatColor.GRAY + "",
                ChatColor.YELLOW + "Click to switch"
            ));
            areaItem.setItemMeta(areaMeta);
        }
        menu.setItem(19, areaItem);

        ItemStack outlineItem = new ItemStack(Material.SPYGLASS);
        ItemMeta outlineMeta = outlineItem.getItemMeta();
        if (outlineMeta != null) {
            outlineMeta.setDisplayName(ChatColor.GREEN + "Show Home Outline");
            outlineMeta.setLore(Arrays.asList(
                ChatColor.GRAY + "Draws the edge of her home at your",
                ChatColor.GRAY + "feet for 30 seconds. Only you see it.",
                ChatColor.YELLOW + "Click to show"
            ));
            outlineItem.setItemMeta(outlineMeta);
        }
        menu.setItem(20, outlineItem);

        if (autoHome) {
            ItemStack addItem = new ItemStack(Material.LIME_CONCRETE);
            ItemMeta addMeta = addItem.getItemMeta();
            if (addMeta != null) {
                addMeta.setDisplayName(ChatColor.GREEN + "Add Where I'm Standing");
                addMeta.setLore(Arrays.asList(
                    ChatColor.GRAY + "Makes the square you stand on part",
                    ChatColor.GRAY + "of her home, and keeps it there."
                ));
                addItem.setItemMeta(addMeta);
            }
            menu.setItem(23, addItem);
            ItemStack removeItem = new ItemStack(Material.RED_CONCRETE);
            ItemMeta removeMeta = removeItem.getItemMeta();
            if (removeMeta != null) {
                removeMeta.setDisplayName(ChatColor.RED + "Remove Where I'm Standing");
                removeMeta.setLore(Arrays.asList(
                    ChatColor.GRAY + "Takes the square you stand on out of",
                    ChatColor.GRAY + "her home; it will not grow back."
                ));
                removeItem.setItemMeta(removeMeta);
            }
            menu.setItem(24, removeItem);
        }
        menu.setItem(22, summon);

        // Behavior history info item (bottom-right of General tab)
        {
            ItemStack histItem = new ItemStack(Material.WRITABLE_BOOK);
            ItemMeta hm = histItem.getItemMeta();
            if (hm != null) {
                hm.setDisplayName(ChatColor.AQUA + "Behavior History");
                java.util.List<String> lore = new java.util.ArrayList<>();
                BehaviorScoreboard sb = plugin.getNannyManager() == null ? null
                        : plugin.getNannyManager().getBehaviorScoreboard();
                java.util.List<UUID> littlesAndOwner = new java.util.ArrayList<>(data.getLittles());
                if (!littlesAndOwner.contains(data.getOwnerUUID())) littlesAndOwner.add(data.getOwnerUUID());
                if (sb == null || littlesAndOwner.isEmpty()) {
                    lore.add(ChatColor.GRAY + "(no littles yet)");
                } else {
                    for (UUID w : littlesAndOwner) {
                        org.bukkit.OfflinePlayer op = Bukkit.getOfflinePlayer(w);
                        String pname = op.getName() == null ? w.toString().substring(0, 8) : op.getName();
                        int score = sb.getScore(data, w);
                        int streak = sb.getStreak(data, w);
                        lore.add(ChatColor.WHITE + pname + ChatColor.GRAY + ": "
                                + (score < 0 ? ChatColor.RED : ChatColor.GREEN) + "score=" + score
                                + ChatColor.GRAY + " streak=" + streak);
                    }
                }
                hm.setLore(lore);
                histItem.setItemMeta(hm);
            }
            menu.setItem(26, histItem);
        }

        placeTabs(menu, "general");

        player.openInventory(menu);
    }

    // ---------- Littles tab ----------

    public static void openLittles(Player player, Plugin plugin, int page) {
        Inventory menu = Bukkit.createInventory(player, 9 * 6, TITLE_LITTLES);
        NannyData data = getOwnedNanny(player, plugin);

        UUID playerUUID = player.getUniqueId();
        littlesPage.put(playerUUID, page);
        placeTabs(menu, "littles");

        if (data == null) {
            ItemStack none = new ItemStack(Material.BARRIER);
            ItemMeta nm = none.getItemMeta();
            if (nm != null) {
                nm.setDisplayName(ChatColor.RED + "No Nanny");
                none.setItemMeta(nm);
            }
            menu.setItem(22, none);
            player.openInventory(menu);
            return;
        }

        List<Player> onlinePlayers = new ArrayList<>(Bukkit.getOnlinePlayers());
        // The owner is shown in the list so they can toggle themselves off.
        // Owner is a little by default (auto-added in NannyManager.createNanny);
        // toggling off here removes them from the LITTLE classification.

        int perPage = 36; // slots 9..44
        int start = page * perPage;
        int end = Math.min(start + perPage, onlinePlayers.size());

        int slot = 9;
        for (int i = start; i < end; i++) {
            Player other = onlinePlayers.get(i);
            UUID otherUUID = other.getUniqueId();
            ItemStack head = new ItemStack(Material.PLAYER_HEAD, 1);
            SkullMeta hm = (SkullMeta) head.getItemMeta();
            boolean isLittle = data.getLittles().contains(otherUUID);
            if (hm != null) {
                hm.setOwningPlayer(other);
                hm.setDisplayName((isLittle ? ChatColor.GREEN : ChatColor.GRAY) + other.getName());
                List<String> headLore = new ArrayList<>();
                headLore.add(isLittle ? ChatColor.GREEN + "✔ Little of this Nanny"
                                      : ChatColor.GRAY + "✘ Not a little");
                headLore.add(ChatColor.YELLOW + "Click to toggle");
                if (isLittle) {
                    String pet = data.getPetNames(otherUUID);
                    headLore.add(ChatColor.GRAY + "Pet names: " + ChatColor.WHITE
                            + (pet.isEmpty() ? "none (she uses their name)" : pet));
                    headLore.add(ChatColor.YELLOW + "Right-click to choose pet names");
                }
                hm.setLore(headLore);
                head.setItemMeta(hm);
            }
            if (isLittle) glow(head);
            menu.setItem(slot++, head);
            littleHeadMap.put(other.getName(), otherUUID);
        }

        if (page > 0) {
            ItemStack prev = new ItemStack(Material.RED_STAINED_GLASS_PANE);
            ItemMeta pm = prev.getItemMeta();
            if (pm != null) { pm.setDisplayName("Previous Page"); prev.setItemMeta(pm); }
            menu.setItem(45, prev);
        }
        if (end < onlinePlayers.size()) {
            ItemStack next = new ItemStack(Material.GREEN_STAINED_GLASS_PANE);
            ItemMeta nm = next.getItemMeta();
            if (nm != null) { nm.setDisplayName("Next Page"); next.setItemMeta(nm); }
            menu.setItem(53, next);
        }

        player.openInventory(menu);
    }

    // ---------- Behavior tab ----------

    public static void openBehavior(Player player, Plugin plugin) {
        Inventory menu = Bukkit.createInventory(player, 9 * 4, TITLE_BEHAVIOR);
        NannyData data = getOwnedNanny(player, plugin);
        placeTabs(menu, "behavior");

        if (data == null) {
            ItemStack none = new ItemStack(Material.BARRIER);
            ItemMeta nm = none.getItemMeta();
            if (nm != null) {
                nm.setDisplayName(ChatColor.RED + "No Nanny");
                none.setItemMeta(nm);
            }
            menu.setItem(13, none);
            player.openInventory(menu);
            return;
        }

        // Mood tier display: 5 slots, current selection highlighted
        NannyData.MoodTier current = data.getMoodTier();
        menu.setItem(10, moodItem(NannyData.MoodTier.SWEET,  Material.PINK_WOOL,    current));
        menu.setItem(11, moodItem(NannyData.MoodTier.CARING, Material.LIGHT_BLUE_WOOL, current));
        menu.setItem(12, moodItem(NannyData.MoodTier.STRICT, Material.ORANGE_WOOL,  current));
        menu.setItem(13, moodItem(NannyData.MoodTier.WARDEN, Material.RED_WOOL,     current));
        menu.setItem(14, moodItem(NannyData.MoodTier.CUSTOM, Material.PURPLE_WOOL,  current));

        // Chat enabled toggle
        boolean chatOn = data.isChatEnabled();
        ItemStack chat = new ItemStack(Material.PAPER);
        ItemMeta chatMeta = chat.getItemMeta();
        if (chatMeta != null) {
            chatMeta.setDisplayName((chatOn ? ChatColor.GREEN : ChatColor.GRAY) + "Chat");
            chatMeta.setLore(Arrays.asList(
                chatOn ? ChatColor.GREEN + "✔ Enabled" : ChatColor.GRAY + "✘ Disabled",
                ChatColor.GRAY + "When off, the Nanny will not speak",
                ChatColor.GRAY + "or respond to messages.",
                ChatColor.YELLOW + "Click to toggle"
            ));
            chat.setItemMeta(chatMeta);
        }
        if (chatOn) glow(chat);

        // Chat respond-to cycle (bullet list with current marked)
        NannyData.ChatRespondTo rt = data.getChatRespondTo();
        ItemStack respondTo = new ItemStack(Material.OAK_SIGN);
        ItemMeta rtMeta = respondTo.getItemMeta();
        if (rtMeta != null) {
            rtMeta.setDisplayName(ChatColor.AQUA + "Chat Scope");
            List<String> lore = new ArrayList<>();
            lore.add(ChatColor.GRAY + "Who the Nanny will reply to:");
            lore.add((rt == NannyData.ChatRespondTo.OWNER  ? BULLET_ON : BULLET_OFF)
                    + ChatColor.WHITE + "OWNER " + ChatColor.GRAY + "- only you");
            lore.add((rt == NannyData.ChatRespondTo.LISTED ? BULLET_ON : BULLET_OFF)
                    + ChatColor.WHITE + "LISTED " + ChatColor.GRAY + "- you + your littles");
            lore.add((rt == NannyData.ChatRespondTo.ANYONE ? BULLET_ON : BULLET_OFF)
                    + ChatColor.WHITE + "ANYONE " + ChatColor.GRAY + "- any nearby player");
            lore.add(ChatColor.YELLOW + "Click to cycle");
            rtMeta.setLore(lore);
            respondTo.setItemMeta(rtMeta);
        }

        menu.setItem(21, chat);
        menu.setItem(23, respondTo);

        boolean tidyOn = data.isTidyChests();
        ItemStack tidy = new ItemStack(Material.HOPPER);
        ItemMeta tidyMeta = tidy.getItemMeta();
        if (tidyMeta != null) {
            tidyMeta.setDisplayName((tidyOn ? ChatColor.GREEN : ChatColor.GRAY) + "Tidy Chests");
            tidyMeta.setLore(Arrays.asList(
                tidyOn ? ChatColor.GREEN + "✔ Enabled" : ChatColor.GRAY + "✘ Disabled",
                ChatColor.GRAY + "With nothing else to do she sorts",
                ChatColor.GRAY + "the chests, one small move at a time:",
                ChatColor.GRAY + "split items together, each kind of",
                ChatColor.GRAY + "thing in its own chest.",
                ChatColor.YELLOW + "Click to toggle"
            ));
            tidy.setItemMeta(tidyMeta);
        }
        if (tidyOn) glow(tidy);
        menu.setItem(22, tidy);

        // Where she talks (owner settings): nearby chat, channels without a distance, and her private room.
        boolean localOn = data.isTalksInLocal();
        ItemStack local = new ItemStack(Material.BELL);
        ItemMeta localMeta = local.getItemMeta();
        if (localMeta != null) {
            localMeta.setDisplayName((localOn ? ChatColor.GREEN : ChatColor.GRAY) + "Talks in Local");
            localMeta.setLore(Arrays.asList(
                localOn ? ChatColor.GREEN + "✔ Enabled" : ChatColor.GRAY + "✘ Disabled",
                ChatColor.GRAY + "She answers and speaks in nearby chat",
                ChatColor.GRAY + "(Local, or plain chat).",
                ChatColor.GRAY + "Off: she keeps out of it and only talks",
                ChatColor.GRAY + "to littles who can hear her chat room.",
                ChatColor.YELLOW + "Click to toggle"
            ));
            local.setItemMeta(localMeta);
        }
        if (localOn) glow(local);
        menu.setItem(15, local);

        boolean globalOn = data.isTalksInGlobal();
        ItemStack global = new ItemStack(Material.NOTE_BLOCK);
        ItemMeta globalMeta = global.getItemMeta();
        if (globalMeta != null) {
            globalMeta.setDisplayName((globalOn ? ChatColor.GREEN : ChatColor.GRAY) + "Talks in Global");
            globalMeta.setLore(Arrays.asList(
                globalOn ? ChatColor.GREEN + "✔ Enabled" : ChatColor.GRAY + "✘ Disabled",
                ChatColor.GRAY + "On: her replies to global chat go to",
                ChatColor.GRAY + "everyone on that channel (she stays quiet",
                ChatColor.GRAY + "there unless spoken to).",
                ChatColor.GRAY + "Off: she still answers people standing",
                ChatColor.GRAY + "near her, in Local.",
                ChatColor.YELLOW + "Click to toggle"
            ));
            global.setItemMeta(globalMeta);
        }
        if (globalOn) glow(global);
        menu.setItem(16, global);

        menu.setItem(17, roomButton(plugin, data, player));

        boolean handOn = data.isHandWork();
        ItemStack hand = new ItemStack(Material.SHEARS);
        ItemMeta handMeta = hand.getItemMeta();
        if (handMeta != null) {
            handMeta.setDisplayName((handOn ? ChatColor.GREEN : ChatColor.GRAY) + "Work by Hand");
            handMeta.setLore(Arrays.asList(
                handOn ? ChatColor.GREEN + "✔ Enabled" : ChatColor.GRAY + "✘ Disabled",
                ChatColor.GRAY + "At home she picks ripe crops and",
                ChatColor.GRAY + "replants them: wheat, carrots, potatoes,",
                ChatColor.GRAY + "beetroot, nether wart, sweet berries,",
                ChatColor.GRAY + "cocoa. She breaks melons and pumpkins",
                ChatColor.GRAY + "beside a stem and cuts cane, bamboo",
                ChatColor.GRAY + "and cactus above the bottom piece.",
                ChatColor.GRAY + "She also takes honey from full hives",
                ChatColor.GRAY + "(needs empty bottles) and shears",
                ChatColor.GRAY + "sheep (needs shears).",
                ChatColor.YELLOW + "Click to toggle"
            ));
            hand.setItemMeta(handMeta);
        }
        if (handOn) glow(hand);
        menu.setItem(24, hand);

        boolean seekOn = data.isSeekEnabled();
        ItemStack seek = new ItemStack(Material.COMPASS);
        ItemMeta seekMeta = seek.getItemMeta();
        if (seekMeta != null) {
            seekMeta.setDisplayName((seekOn ? ChatColor.GREEN : ChatColor.GRAY) + "Hide and Seek");
            seekMeta.setLore(Arrays.asList(
                seekOn ? ChatColor.GREEN + "✔ Enabled" : ChatColor.GRAY + "✘ Disabled",
                ChatColor.GRAY + "When you log in, the Nanny",
                ChatColor.GRAY + "walks toward your last location.",
                ChatColor.YELLOW + "Click to toggle"
            ));
            seek.setItemMeta(seekMeta);
        }
        if (seekOn) glow(seek);
        menu.setItem(25, seek);

        boolean mineOn = data.isMiningHelp();
        ItemStack mine = new ItemStack(Material.IRON_PICKAXE);
        ItemMeta mineMeta = mine.getItemMeta();
        if (mineMeta != null) {
            mineMeta.setDisplayName((mineOn ? ChatColor.GREEN : ChatColor.GRAY) + "Helps While Mining");
            mineMeta.setLore(Arrays.asList(
                mineOn ? ChatColor.GREEN + "✔ Enabled" : ChatColor.GRAY + "✘ Disabled",
                ChatColor.GRAY + "Carries things for you, places torches in",
                ChatColor.GRAY + "the dark, warns of danger nearby and",
                ChatColor.GRAY + "points out ore she can see.",
                ChatColor.GRAY + "She needs torches in her supplies.",
                ChatColor.YELLOW + "Click to toggle",
                ChatColor.YELLOW + "Right-click to choose which ores"
            ));
            mineMeta.addItemFlags(org.bukkit.inventory.ItemFlag.HIDE_ATTRIBUTES);
            mine.setItemMeta(mineMeta);
        }
        if (mineOn) glow(mine);
        menu.setItem(26, mine);

        com.storynook.nanny.MembershipProvider provider =
                plugin.getNannyManager() != null
                        ? plugin.getNannyManager().getMembershipProvider() : null;
        boolean aiUnlocked = provider != null
                && provider.isUnlocked(player.getUniqueId());

        NannyData.ChatTier currentTier = data.getChatTier();
        ItemStack tier = new ItemStack(aiUnlocked ? Material.WRITABLE_BOOK : Material.BOOK);
        ItemMeta tierMeta = tier.getItemMeta();
        if (tierMeta != null) {
            tierMeta.setDisplayName(ChatColor.AQUA + "Chat Tier");
            List<String> lore = new ArrayList<>();
            lore.add(ChatColor.GRAY + "How the Nanny generates replies:");
            lore.add((currentTier == NannyData.ChatTier.BASIC ? BULLET_ON : BULLET_OFF)
                    + ChatColor.WHITE + "BASIC " + ChatColor.GRAY + "- canned messages");
            lore.add((currentTier == NannyData.ChatTier.AI ? BULLET_ON : BULLET_OFF)
                    + ChatColor.WHITE + "AI    " + ChatColor.GRAY + "- generated by an LLM");
            if (!aiUnlocked && currentTier == NannyData.ChatTier.AI) {
                lore.add(ChatColor.RED + "AI tier requires membership");
                lore.add(ChatColor.GRAY + "(falling back to BASIC responses)");
            } else if (!aiUnlocked) {
                lore.add(ChatColor.RED + "AI tier requires membership");
            } else {
                lore.add(ChatColor.YELLOW + "Click to cycle");
            }
            tierMeta.setLore(lore);
            tier.setItemMeta(tierMeta);
        }
        if (currentTier == NannyData.ChatTier.AI && aiUnlocked) glow(tier);
        menu.setItem(19, tier);

        // Armor Lock (slot 27)
        boolean armorLockAllowed = com.storynook.nanny.NannyPolicy.allows(data, Capability.ARMOR_LOCK);
        boolean anyLocked = false;
        for (Boolean b : data.getLockedArmor().values()) {
            if (Boolean.TRUE.equals(b)) { anyLocked = true; break; }
        }
        ItemStack armorLockItem = new ItemStack(Material.IRON_BARS);
        ItemMeta alm = armorLockItem.getItemMeta();
        if (alm != null) {
            alm.setDisplayName((anyLocked ? ChatColor.GREEN : ChatColor.GRAY) + "Armor Lock");
            List<String> lore = new ArrayList<>();
            lore.add(anyLocked ? ChatColor.GREEN + "✔ Active on at least one little"
                               : ChatColor.GRAY + "✘ No littles locked");
            lore.add(ChatColor.GRAY + "Littles can't take off pants / diaper");
            lore.add(ChatColor.GRAY + "armor on their own.");
            if (!armorLockAllowed) {
                lore.add(ChatColor.RED + "Requires "
                        + com.storynook.nanny.NannyPolicy.minTier(Capability.ARMOR_LOCK).name()
                        + " mood tier");
            } else {
                lore.add(ChatColor.YELLOW + "Click to toggle on all current littles");
            }
            alm.setLore(lore);
            armorLockItem.setItemMeta(alm);
        }
        if (anyLocked) glow(armorLockItem);
        menu.setItem(27, armorLockItem);

        // Crib Placement (slot 29) — informational, governed by mood tier
        boolean cribAllowed = com.storynook.nanny.NannyPolicy.allows(data, Capability.CRIB_PLACEMENT);
        ItemStack cribItem = new ItemStack(Material.OAK_FENCE);
        ItemMeta cm = cribItem.getItemMeta();
        if (cm != null) {
            cm.setDisplayName((cribAllowed ? ChatColor.GREEN : ChatColor.GRAY) + "Crib Placement");
            List<String> lore = new ArrayList<>();
            lore.add(cribAllowed ? ChatColor.GREEN + "✔ Active"
                                 : ChatColor.GRAY + "✘ Inactive");
            lore.add(ChatColor.GRAY + "Tired littles are walked to the");
            lore.add(ChatColor.GRAY + "nearest 'Crib' armor stand.");
            if (!cribAllowed) {
                lore.add(ChatColor.RED + "Requires "
                        + com.storynook.nanny.NannyPolicy.minTier(Capability.CRIB_PLACEMENT).name()
                        + " mood tier");
            }
            cm.setLore(lore);
            cribItem.setItemMeta(cm);
        }
        if (cribAllowed) glow(cribItem);
        menu.setItem(29, cribItem);

        // Bedtime (slot 30) and Naps (slot 32): both need a crib with a whole bed in her home
        boolean bedOn = data.isBedtimeEnabled();
        ItemStack bedItem = new ItemStack(Material.BLUE_BED);
        ItemMeta bedMeta = bedItem.getItemMeta();
        if (bedMeta != null) {
            bedMeta.setDisplayName((bedOn ? ChatColor.GREEN : ChatColor.GRAY) + "Bedtime");
            bedMeta.setLore(Arrays.asList(
                bedOn ? ChatColor.GREEN + "✔ Enabled" : ChatColor.GRAY + "✘ Disabled",
                ChatColor.GRAY + "At night she carries the little to a",
                ChatColor.GRAY + "free crib with a whole bed in her home",
                ChatColor.GRAY + "(32 blocks around the little with no home).",
                ChatColor.GRAY + "Needs a mood that allows crib placement.",
                ChatColor.YELLOW + "Click to toggle"
            ));
            bedItem.setItemMeta(bedMeta);
        }
        if (bedOn) glow(bedItem);
        menu.setItem(30, bedItem);

        boolean napOn = data.isNapsEnabled();
        ItemStack napItem = new ItemStack(Material.WHITE_BED);
        ItemMeta napMeta = napItem.getItemMeta();
        if (napMeta != null) {
            napMeta.setDisplayName((napOn ? ChatColor.GREEN : ChatColor.GRAY) + "Naps");
            napMeta.setLore(Arrays.asList(
                napOn ? ChatColor.GREEN + "✔ Enabled" : ChatColor.GRAY + "✘ Disabled",
                ChatColor.GRAY + "When the little says they are tired she",
                ChatColor.GRAY + "carries them to a crib for a nap, day or night.",
                ChatColor.GRAY + "Needs a mood that allows crib placement.",
                ChatColor.YELLOW + "Click to toggle"
            ));
            napItem.setItemMeta(napMeta);
        }
        if (napOn) glow(napItem);
        menu.setItem(32, napItem);

        // Block Other Caregivers (slot 31)
        boolean blockOn = data.isBlockOtherCaregivers();
        NannyData.MoodTier tierMin = com.storynook.nanny.NannyPolicy.minTier(Capability.BLOCK_CAREGIVERS);
        boolean blockTierMet = data.getMoodTier().ordinal() >= tierMin.ordinal()
                || data.getMoodTier() == NannyData.MoodTier.CUSTOM;
        ItemStack blockItem = new ItemStack(Material.BARRIER);
        ItemMeta bm = blockItem.getItemMeta();
        if (bm != null) {
            bm.setDisplayName((blockOn && blockTierMet ? ChatColor.GREEN : ChatColor.GRAY)
                    + "Block Other Caregivers");
            List<String> lore = new ArrayList<>();
            lore.add(blockOn ? ChatColor.GREEN + "✔ Enabled"
                             : ChatColor.GRAY + "✘ Disabled");
            lore.add(ChatColor.GRAY + "Other players' caregiver actions");
            lore.add(ChatColor.GRAY + "are denied on this Nanny's littles.");
            if (!blockTierMet) {
                lore.add(ChatColor.RED + "Requires " + tierMin.name() + " mood tier to take effect");
            } else {
                lore.add(ChatColor.YELLOW + "Click to toggle");
            }
            bm.setLore(lore);
            blockItem.setItemMeta(bm);
        }
        if (blockOn && blockTierMet) glow(blockItem);
        menu.setItem(31, blockItem);

        // Encouragement-flag toggles (spec 2026-05-17)
        boolean accEnc = data.isAccidentEncouragement();
        ItemStack accEncItem = new ItemStack(Material.WHEAT);
        ItemMeta accEncMeta = accEncItem.getItemMeta();
        if (accEncMeta != null) {
            accEncMeta.setDisplayName((accEnc ? ChatColor.GREEN : ChatColor.GRAY) + "Praise Accidents");
            accEncMeta.setLore(Arrays.asList(
                accEnc ? ChatColor.GREEN + "✔ On" : ChatColor.GRAY + "✘ Off",
                ChatColor.GRAY + "On: Nanny praises accidents and",
                ChatColor.GRAY + "bedwetting (pro-diaper tone).",
                ChatColor.GRAY + "Off: she scolds or comforts (default).",
                ChatColor.YELLOW + "Click to toggle"
            ));
            accEncItem.setItemMeta(accEncMeta);
        }
        if (accEnc) glow(accEncItem);
        menu.setItem(33, accEncItem);

        boolean potEnc = data.isPottyEncouragement();
        ItemStack potEncItem = new ItemStack(Material.SUNFLOWER);
        ItemMeta potEncMeta = potEncItem.getItemMeta();
        if (potEncMeta != null) {
            potEncMeta.setDisplayName((potEnc ? ChatColor.GREEN : ChatColor.GRAY) + "Praise Potty Use");
            potEncMeta.setLore(Arrays.asList(
                potEnc ? ChatColor.GREEN + "✔ On" : ChatColor.GRAY + "✘ Off",
                ChatColor.GRAY + "On: Nanny praises successful toilet",
                ChatColor.GRAY + "use (potty-training tone, default).",
                ChatColor.GRAY + "Off: she mocks toilet use and coos",
                ChatColor.GRAY + "about the diaper instead.",
                ChatColor.YELLOW + "Click to toggle"
            ));
            potEncItem.setItemMeta(potEncMeta);
        }
        if (potEnc) glow(potEncItem);
        menu.setItem(35, potEncItem);

        // Potty Threshold (slot 20) — server-wide knob, not per-Nanny, edited
        // by the Nanny owner via chat input. Click routes by display name in
        // handleBehaviorClick's PAPER branch.
        Object pthObj = plugin.getGlobalConfig().getOrDefault("Nanny_Potty_Help_After_Accidents", 3);
        int pthValue = (pthObj instanceof Number) ? ((Number) pthObj).intValue() : 3;
        ItemStack thresholdItem = new ItemStack(Material.PAPER);
        ItemMeta thMeta = thresholdItem.getItemMeta();
        if (thMeta != null) {
            thMeta.setDisplayName(ChatColor.AQUA + "Potty Threshold: " + pthValue);
            List<String> thLore = new ArrayList<>();
            thLore.add(ChatColor.GRAY + "Consecutive involuntary accidents");
            thLore.add(ChatColor.GRAY + "before Potty Escort kicks in.");
            thLore.add(ChatColor.GREEN + "0 = escort on every active warning");
            thLore.add(ChatColor.GRAY + "Default: 3");
            thLore.add(ChatColor.YELLOW + "Click to type a new number in chat");
            thMeta.setLore(thLore);
            thresholdItem.setItemMeta(thMeta);
        }
        menu.setItem(20, thresholdItem);

        // Potty Escort (slot 28)
        boolean pottyEscort = data.isPottyEscort();
        ItemStack pottyEscortItem = new ItemStack(Material.MINECART);
        ItemMeta peMeta = pottyEscortItem.getItemMeta();
        if (peMeta != null) {
            peMeta.setDisplayName((pottyEscort ? ChatColor.GREEN : ChatColor.GRAY) + "Potty Escort");
            List<String> lore = new ArrayList<>();
            lore.add(pottyEscort ? ChatColor.GREEN + "✔ Enabled"
                                 : ChatColor.GRAY + "✘ Disabled");
            lore.add(ChatColor.GRAY + "When a little is about to have an");
            lore.add(ChatColor.GRAY + "accident, your Nanny carries them");
            lore.add(ChatColor.GRAY + "to the nearest toilet.");
            lore.add(ChatColor.GRAY + "Each little must also opt in via");
            lore.add(ChatColor.GRAY + "their own settings (/pottyhelp).");
            lore.add(ChatColor.YELLOW + "Click to toggle");
            peMeta.setLore(lore);
            pottyEscortItem.setItemMeta(peMeta);
        }
        if (pottyEscort) glow(pottyEscortItem);
        menu.setItem(28, pottyEscortItem);

        // Diaper Checks (slot 34)
        boolean checksOn = data.isDiaperChecks();
        ItemStack checksItem = new ItemStack(Material.SPYGLASS);
        ItemMeta checksMeta = checksItem.getItemMeta();
        if (checksMeta != null) {
            checksMeta.setDisplayName((checksOn ? ChatColor.GREEN : ChatColor.GRAY) + "Diaper Checks");
            checksMeta.setLore(Arrays.asList(
                checksOn ? ChatColor.GREEN + "✔ Enabled" : ChatColor.GRAY + "✘ Disabled",
                ChatColor.GRAY + "Every few minutes she walks to a little,",
                ChatColor.GRAY + "checks their diaper like a caregiver does",
                ChatColor.GRAY + "and says what she found. She finds out",
                ChatColor.GRAY + "that a change is due by checking.",
                ChatColor.GRAY + "Off: she just knows, and never checks.",
                ChatColor.YELLOW + "Click to toggle"
            ));
            checksMeta.addItemFlags(org.bukkit.inventory.ItemFlag.HIDE_ATTRIBUTES);
            checksItem.setItemMeta(checksMeta);
        }
        if (checksOn) glow(checksItem);
        menu.setItem(34, checksItem);

        player.openInventory(menu);
    }

    private static ItemStack moodItem(NannyData.MoodTier tier, Material mat, NannyData.MoodTier current) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            boolean selected = tier == current;
            meta.setDisplayName((selected ? ChatColor.GREEN : ChatColor.GRAY) + tier.name());
            List<String> lore = new ArrayList<>();
            lore.add(selected ? ChatColor.GREEN + "▶ Selected" : ChatColor.GRAY + "Click to select");
            for (String line : moodDescription(tier)) {
                lore.add(ChatColor.GRAY + line);
            }
            meta.setLore(lore);
            item.setItemMeta(meta);
        }
        if (tier == current) glow(item);
        return item;
    }

    // ---------- Nanny chat room ----------

    /** The join / leave button for her private chat room; shows why when the room cannot be used. */
    private static ItemStack roomButton(Plugin plugin, NannyData data, Player player) {
        com.storynook.nanny.NannyRoom room = plugin.getNannyRoom();
        boolean available = room != null && room.isAvailable();
        boolean inside = available && room.isIn(data, player);
        ItemStack item = new ItemStack(Material.LECTERN);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            List<String> lore = new ArrayList<>();
            if (!available) {
                meta.setDisplayName(ChatColor.GRAY + "Nanny Chat: Unavailable");
                lore.add(ChatColor.RED + (room == null ? "Unavailable" : room.unavailableText()));
            } else {
                meta.setDisplayName((inside ? ChatColor.GREEN : ChatColor.AQUA)
                        + (inside ? "Nanny Chat: Leave" : "Nanny Chat: Join"));
                lore.add(inside ? ChatColor.GREEN + "✔ You are in the room" : ChatColor.GRAY + "✘ You are not in the room");
                lore.add(ChatColor.GRAY + "A private room for " + data.getName() + " and");
                lore.add(ChatColor.GRAY + "the people who belong to her. Nobody");
                lore.add(ChatColor.GRAY + "else hears it. You can still switch");
                lore.add(ChatColor.GRAY + "back to Local or Global any time.");
                lore.add(ChatColor.YELLOW + (inside ? "Click to leave" : "Click to join"));
            }
            meta.setLore(lore);
            item.setItemMeta(meta);
        }
        if (inside) glow(item);
        return item;
    }

    /** Joins or leaves her room for this player and says what happened. */
    private static void toggleRoom(Player player, Plugin plugin, NannyData data) {
        com.storynook.nanny.NannyRoom room = plugin.getNannyRoom();
        if (room == null || !room.isAvailable()) {
            player.sendMessage(ChatColor.RED + (room == null ? "The Nanny chat room is unavailable."
                    : room.unavailableText()));
            return;
        }
        if (room.isIn(data, player)) {
            room.leave(player);
            player.sendMessage(ChatColor.YELLOW + "You left the Nanny chat room.");
        } else if (!room.join(data, player)) {
            player.sendMessage(ChatColor.RED + "You could not join the Nanny chat room (the chat plugin refused).");
        }
    }

    /** A little's way to her chat room: a one-button menu (the full Nanny menu is for her owner only). */
    public static void openRoom(Player player, Plugin plugin, NannyData data) {
        if (player == null || data == null) return;
        roomMenuNanny.put(player.getUniqueId(), data.getNannyUUID());
        Inventory menu = Bukkit.createInventory(player, 9 * 3, TITLE_ROOM);
        ItemStack info = new ItemStack(Material.PAPER);
        ItemMeta im = info.getItemMeta();
        if (im != null) {
            im.setDisplayName(ChatColor.AQUA + data.getName());
            im.setLore(Arrays.asList(
                ChatColor.GRAY + "Her private chat room: only she and",
                ChatColor.GRAY + "the people who belong to her hear it."));
            info.setItemMeta(im);
        }
        menu.setItem(11, info);
        menu.setItem(13, roomButton(plugin, data, player));
        player.openInventory(menu);
    }

    private void handleRoomClick(InventoryClickEvent event) {
        event.setCancelled(true);
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getItemMeta() == null || !(event.getWhoClicked() instanceof Player)) return;
        Player player = (Player) event.getWhoClicked();
        String name = ChatColor.stripColor(clicked.getItemMeta().getDisplayName());
        if (name == null || !name.startsWith("Nanny Chat")) return;
        NannyManager mgr = plugin.getNannyManager();
        UUID nannyId = roomMenuNanny.get(player.getUniqueId());
        NannyData data = mgr == null || nannyId == null ? null : mgr.getAllNannies().get(nannyId);
        boolean member = data != null && (player.getUniqueId().equals(data.getOwnerUUID())
                || data.getLittles().contains(player.getUniqueId()));
        if (!member) {
            player.closeInventory();
            return;
        }
        toggleRoom(player, plugin, data);
        openRoom(player, plugin, data);
    }

    // ---------- Tab header items ----------

    private static void placeTabs(Inventory menu, String activeTab) {
        ItemStack general  = tabItem(Material.BOOK,        "General",  activeTab.equals("general"));
        ItemStack littles    = tabItem(Material.PLAYER_HEAD, "Littles",    activeTab.equals("littles"));
        ItemStack beh      = tabItem(Material.CLOCK,       "Behavior", activeTab.equals("behavior"));
        ItemStack supplies = tabItem(Material.CHEST,       "Supplies", activeTab.equals("supplies"));
        ItemStack adv      = tabItem(Material.NETHER_STAR, "Advanced", activeTab.equals("advanced"));
        menu.setItem(0, general);
        menu.setItem(1, littles);
        menu.setItem(2, beh);
        menu.setItem(3, supplies);
        menu.setItem(4, adv);
    }

    // ---------- Supplies tab ----------

    public static void openSupplies(Player player, Plugin plugin) {
        Inventory menu = Bukkit.createInventory(player, 9 * 6, TITLE_SUPPLIES);
        NannyData data = getOwnedNanny(player, plugin);
        placeTabs(menu, "supplies");

        if (data == null) {
            ItemStack none = new ItemStack(Material.BARRIER);
            ItemMeta nm = none.getItemMeta();
            if (nm != null) {
                nm.setDisplayName(ChatColor.RED + "No Nanny");
                none.setItemMeta(nm);
            }
            menu.setItem(13, none);
            player.openInventory(menu);
            return;
        }

        menu.setItem(9, suppliesChestModeItem(data));
        menu.setItem(11, suppliesCraftingModeItem(data));
        menu.setItem(13, suppliesThresholdItem("Change Threshold", data.getChangeThreshold(),
                ChatColor.GRAY + "Diaper % at which Nanny acts"));
        menu.setItem(15, suppliesThresholdItem("Feed Threshold", data.getFeedThreshold(),
                ChatColor.GRAY + "Hunger level (0-20) below which to feed"));
        menu.setItem(17, suppliesThresholdItem("Hydration Threshold", data.getHydrationThreshold(),
                ChatColor.GRAY + "Hydration (0-100) below which to hydrate"));

        ItemStack[] inv = data.getPersonalInventory();
        if (inv != null) {
            for (int i = 0; i < 18 && i < inv.length; i++) {
                menu.setItem(18 + i, inv[i]);
            }
        }

        // Divider row (36-44) above the work bag row (45-53).
        ItemStack divider = new ItemStack(Material.LIGHT_GRAY_STAINED_GLASS_PANE);
        ItemMeta dm = divider.getItemMeta();
        if (dm != null) {
            dm.setDisplayName(ChatColor.GRAY + "Work bag");
            dm.setLore(Arrays.asList(
                ChatColor.GRAY + "What she carries for jobs:",
                ChatColor.GRAY + "furnace orders, harvests, things you hand her.",
                ChatColor.GRAY + "Click an item below to take it.",
                ChatColor.GRAY + "Click with an item on your cursor to give it to her."));
            divider.setItemMeta(dm);
        }
        for (int slot = SupplySlots.DIVIDER_FIRST; slot < SupplySlots.BAG_FIRST; slot++) {
            menu.setItem(slot, divider.clone());
        }
        refreshBagRow(menu, data);
        player.openInventory(menu);
        // After openInventory: opening closes a previous Supplies view first, which uses (and removes)
        // the old snapshot. Slots 18-35 are only ever filled here.
        ItemStack[] shown = new ItemStack[18];
        if (inv != null) {
            for (int i = 0; i < 18 && i < inv.length; i++) {
                shown[i] = inv[i] == null ? null : inv[i].clone();
            }
        }
        suppliesSnapshots.put(player.getUniqueId(), shown);
    }

    /** Sets slots 45-53 of the open menu from a copy of her real work bag. */
    private static void refreshBagRow(Inventory top, NannyData data) {
        ItemStack[] bag = data.getWorkBag();
        for (int i = 0; i < 9; i++) {
            ItemStack s = (bag != null && i < bag.length) ? bag[i] : null;
            top.setItem(SupplySlots.BAG_FIRST + i,
                    (s == null || s.getType() == Material.AIR) ? null : s.clone());
        }
    }

    /**
     * A click on the divider or bag row of the Supplies tab. The click is always cancelled; the
     * bag is never copied and saved later: every action reads and changes her real bag right now.
     */
    private void handleBagRowClick(InventoryClickEvent event, Player player) {
        event.setCancelled(true);
        int raw = event.getRawSlot();
        if (!SupplySlots.isBagSlot(raw)) return; // divider: nothing happens

        ClickType click = event.getClick();
        if (click != ClickType.LEFT && click != ClickType.RIGHT
                && click != ClickType.SHIFT_LEFT && click != ClickType.SHIFT_RIGHT) {
            return; // number keys, drops, middle click, off-hand swap: ignored
        }

        NannyManager mgr = plugin.getNannyManager();
        if (mgr == null) return;
        NannyData data = mgr.getNannyForOwner(player.getUniqueId());
        if (data == null) return;
        Inventory top = event.getView().getTopInventory();

        ItemStack cursor = event.getCursor();
        boolean cursorEmpty = cursor == null || cursor.getType() == Material.AIR;

        if (cursorEmpty) {
            int idx = raw - SupplySlots.BAG_FIRST;
            ItemStack[] bag = data.getWorkBag();
            ItemStack real = bag[idx];
            if (real != null && real.getType() != Material.AIR) {
                bag[idx] = null;
                data.markDirty();
                Map<Integer, ItemStack> rest = player.getInventory().addItem(real);
                for (ItemStack r : rest.values()) {
                    player.getWorld().dropItemNaturally(player.getLocation(), r);
                }
            }
        } else {
            com.storynook.nanny.house.HouseWork hw = mgr.getHouseWork();
            int put = hw == null ? 0 : hw.addToBag(data, cursor);
            if (put <= 0) {
                player.sendMessage(ChatColor.RED + "Her bag is full.");
            } else if (put >= cursor.getAmount()) {
                player.setItemOnCursor(null);
            } else {
                ItemStack remainder = cursor.clone();
                remainder.setAmount(cursor.getAmount() - put);
                player.setItemOnCursor(remainder);
            }
        }
        refreshBagRow(top, data);
    }

    public static void openAdvanced(Player player, Plugin plugin) {
        Inventory menu = Bukkit.createInventory(player, 9 * 4, TITLE_ADVANCED);
        NannyData data = getOwnedNanny(player, plugin);
        placeTabs(menu, "advanced");

        if (data == null) {
            ItemStack none = new ItemStack(Material.BARRIER);
            ItemMeta nm = none.getItemMeta();
            if (nm != null) { nm.setDisplayName(ChatColor.RED + "No Nanny"); none.setItemMeta(nm); }
            menu.setItem(13, none);
            player.openInventory(menu);
            return;
        }

        if (data.getMoodTier() != NannyData.MoodTier.CUSTOM) {
            ItemStack info = new ItemStack(Material.PAPER);
            ItemMeta im = info.getItemMeta();
            if (im != null) {
                im.setDisplayName(ChatColor.YELLOW + "CUSTOM tier required");
                im.setLore(Arrays.asList(
                    ChatColor.GRAY + "Switch mood tier to CUSTOM in the Behavior tab",
                    ChatColor.GRAY + "to enable per-capability toggles."));
                info.setItemMeta(im);
            }
            menu.setItem(13, info);
            player.openInventory(menu);
            return;
        }

        // Custom Tone cycler — slot 13 (centered, above the capability rows)
        ItemStack toneItem = new ItemStack(Material.BOOK);
        ItemMeta tm = toneItem.getItemMeta();
        if (tm != null) {
            tm.setDisplayName(ChatColor.AQUA + "Custom Tone");
            java.util.List<String> tlore = new java.util.ArrayList<>();
            tlore.add(ChatColor.GRAY + "Voice tier for this CUSTOM Nanny.");
            tlore.add(ChatColor.GRAY + "Current: " + ChatColor.WHITE + data.getCustomTone().name());
            tlore.add(ChatColor.YELLOW + "Click to cycle SWEET → CARING → STRICT → WARDEN");
            tm.setLore(tlore);
            toneItem.setItemMeta(tm);
        }
        menu.setItem(13, toneItem);

        Capability[] caps = {
            Capability.POTTY_REMINDERS,
            Capability.ARMOR_LOCK,
            Capability.CRIB_PLACEMENT,
            Capability.BLOCK_CAREGIVERS,
            Capability.FORCE_FEED_LAXATIVE,
            Capability.FORCE_FEED_DIURETIC,
            Capability.BINDING_LEGGINGS,
            Capability.LOCKING_PANTS,
            Capability.LEASH_WARD,
            Capability.HYPNOSIS_USE,
            Capability.ROOM_LOCKDOWN,
            Capability.EVIL_CRAFTING,
            Capability.DIAPER_PUNISHMENT,
            Capability.TRAP_USE
        };

        int slot = 9;
        for (Capability cap : caps) {
            boolean on = Boolean.TRUE.equals(data.getCustomSettings().get(cap.name()));
            ItemStack item = new ItemStack(on ? Material.LIME_DYE : Material.GRAY_DYE);
            ItemMeta m = item.getItemMeta();
            if (m != null) {
                String[] info = capInfo(cap);
                m.setDisplayName((on ? ChatColor.GREEN : ChatColor.GRAY) + info[0]);
                List<String> lore = new ArrayList<>();
                lore.add(on ? ChatColor.GREEN + "✔ Enabled" : ChatColor.GRAY + "✘ Disabled");
                for (int i = 1; i < info.length; i++) {
                    lore.add(ChatColor.GRAY + info[i]);
                }
                lore.add(ChatColor.YELLOW + "Click to toggle");
                m.setLore(lore);
                item.setItemMeta(m);
            }
            tagCapability(item, cap, plugin);
            if (on) glow(item);
            menu.setItem(slot, item);
            slot++;
            if (slot == 13) slot = 14;
            if (slot == 18) slot = 19;
        }
        player.openInventory(menu);
    }

    private static ItemStack suppliesChestModeItem(NannyData data) {
        NannyData.ChestMode mode = data.getChestMode();
        ItemStack item = new ItemStack(Material.CHEST);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(ChatColor.AQUA + "Chest Mode");
            List<String> lore = new ArrayList<>();
            lore.add(ChatColor.GRAY + "Where the Nanny pulls supplies from:");
            lore.add((mode == NannyData.ChestMode.INVENTORY_ONLY ? BULLET_ON : BULLET_OFF)
                    + ChatColor.WHITE + "INVENTORY_ONLY " + ChatColor.GRAY + "- only the Nanny's own bag");
            lore.add((mode == NannyData.ChestMode.SELECTED ? BULLET_ON : BULLET_OFF)
                    + ChatColor.WHITE + "SELECTED " + ChatColor.GRAY + "- bag + chests you've tagged");
            lore.add((mode == NannyData.ChestMode.ALL ? BULLET_ON : BULLET_OFF)
                    + ChatColor.WHITE + "ALL " + ChatColor.GRAY + "- bag + every nearby chest");
            lore.add(ChatColor.YELLOW + "Click to cycle");
            meta.setLore(lore);
            item.setItemMeta(meta);
        }
        glow(item);
        return item;
    }

    private static ItemStack suppliesCraftingModeItem(NannyData data) {
        NannyData.CraftingMode mode = data.getCraftingMode();
        ItemStack item = new ItemStack(Material.CRAFTING_TABLE);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(ChatColor.AQUA + "Crafting Mode");
            List<String> lore = new ArrayList<>();
            lore.add(ChatColor.GRAY + "What recipes the Nanny may craft:");
            lore.add((mode == NannyData.CraftingMode.NONE ? BULLET_ON : BULLET_OFF)
                    + ChatColor.WHITE + "NONE  " + ChatColor.GRAY + "- doesn't craft anything");
            lore.add((mode == NannyData.CraftingMode.BASIC ? BULLET_ON : BULLET_OFF)
                    + ChatColor.WHITE + "BASIC " + ChatColor.GRAY + "- core recipes only");
            lore.add((mode == NannyData.CraftingMode.ALL ? BULLET_ON : BULLET_OFF)
                    + ChatColor.WHITE + "ALL   " + ChatColor.GRAY + "- core + extended recipes");
            lore.add((mode == NannyData.CraftingMode.EVIL ? BULLET_ON : BULLET_OFF)
                    + ChatColor.WHITE + "EVIL  " + ChatColor.GRAY + "- includes cursed recipes");
            lore.add(ChatColor.YELLOW + "Click to cycle");
            meta.setLore(lore);
            item.setItemMeta(meta);
        }
        glow(item);
        return item;
    }

    private static ItemStack suppliesThresholdItem(String name, int value, String desc) {
        ItemStack item = new ItemStack(Material.PAPER);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(ChatColor.AQUA + name);
            meta.setLore(Arrays.asList(
                "Current: " + ChatColor.YELLOW + value,
                desc,
                ChatColor.YELLOW + "Click to set"
            ));
            item.setItemMeta(meta);
        }
        return item;
    }

    private static ItemStack tabItem(Material mat, String label, boolean active) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName((active ? ChatColor.GREEN : ChatColor.GRAY) + "Tab: " + label);
            if (active) {
                meta.setLore(Arrays.asList(ChatColor.GREEN + "▶ Currently viewing"));
            }
            item.setItemMeta(meta);
        }
        if (active) glow(item);
        return item;
    }

    // ---------- Click handler ----------

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        String title = event.getView().getTitle();
        if (!title.equals(TITLE_GENERAL) && !title.equals(TITLE_LITTLES)
                && !title.equals(TITLE_BEHAVIOR) && !title.equals(TITLE_SUPPLIES)
                && !title.equals(TITLE_ADVANCED) && !title.equals(TITLE_ORES)
                && !title.equals(TITLE_ROOM)) {
            return;
        }
        if (title.equals(TITLE_ROOM)) {
            handleRoomClick(event);
            return;
        }

        // Personal-inventory editor slots (18-35) and player's own inventory (54+) on the Supplies tab —
        // allow item movement. Slots 0-17 (tabs, mode buttons, threshold papers) stay click-locked.
        if (title.equals(TITLE_SUPPLIES)) {
            // Divider and work bag rows (36-53): never let the game place anything there.
            int rawClicked = event.getRawSlot();
            if (rawClicked >= SupplySlots.DIVIDER_FIRST && rawClicked <= SupplySlots.BAG_LAST) {
                handleBagRowClick(event, (Player) event.getWhoClicked());
                return;
            }

            // Double-click collect would sweep the tab/button items onto the cursor.
            if (event.getAction() == InventoryAction.COLLECT_TO_CURSOR) {
                event.setCancelled(true);
                return;
            }

            // Shift-click / MOVE_TO_OTHER_INVENTORY must be redirected into the supply slots:
            // vanilla would drop the stack into a decoration slot (5, 6, 7, 8, 10, 12, 14, 16),
            // which is discarded when the menu closes.
            if (event.isShiftClick() || event.getAction() == InventoryAction.MOVE_TO_OTHER_INVENTORY) {
                event.setCancelled(true);
                Player clicker = (Player) event.getWhoClicked();
                ItemStack current = event.getCurrentItem();
                if (current == null || current.getType() == Material.AIR) return;

                if (SupplySlots.isPlayerSlot(event.getRawSlot())) {
                    // from the player's own inventory into the Nanny's supplies
                    int left = SupplySlots.moveInto(event.getView().getTopInventory(), current);
                    if (left <= 0) {
                        event.setCurrentItem(null);
                    } else {
                        ItemStack remainder = current.clone();
                        remainder.setAmount(left);
                        event.setCurrentItem(remainder);
                    }
                } else if (SupplySlots.isSupplySlot(event.getRawSlot())) {
                    // out of the Nanny's supplies into the player's own inventory
                    Map<Integer, ItemStack> rest = clicker.getInventory().addItem(current.clone());
                    if (rest.isEmpty()) {
                        event.setCurrentItem(null);
                    } else {
                        event.setCurrentItem(rest.values().iterator().next());
                    }
                }
                return;
            }

            // Number-key and off-hand swaps would move menu chrome items into the hotbar.
            if ((event.getClick() == ClickType.NUMBER_KEY || event.getClick() == ClickType.SWAP_OFFHAND)
                    && SupplySlots.isMenuSlot(event.getRawSlot())) {
                event.setCancelled(true);
                return;
            }

            if (event.getRawSlot() >= 18) {
                return;
            }
        }

        event.setCancelled(true);

        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getItemMeta() == null) return;

        Player player = (Player) event.getWhoClicked();
        ItemMeta meta = clicked.getItemMeta();
        String displayName = meta.hasDisplayName() ? ChatColor.stripColor(meta.getDisplayName()) : "";

        // Tab navigation (works from any tab)
        if (displayName.equals("Tab: General"))  { openGeneral(player, plugin); return; }
        if (displayName.equals("Tab: Littles"))    { openLittles(player, plugin, 0); return; }
        if (displayName.equals("Tab: Behavior")) { openBehavior(player, plugin); return; }
        if (displayName.equals("Tab: Supplies")) { openSupplies(player, plugin); return; }
        if (displayName.equals("Tab: Advanced")) { openAdvanced(player, plugin); return; }

        NannyManager mgr = plugin.getNannyManager();
        if (mgr == null) return;
        NannyData data = mgr.getNannyForOwner(player.getUniqueId());
        if (data == null) return;
        UUID nannyUUID = data.getNannyUUID();

        if (title.equals(TITLE_GENERAL)) {
            handleGeneralClick(event, player, data, nannyUUID, mgr, displayName);
        } else if (title.equals(TITLE_LITTLES)) {
            handleLittlesClick(event, player, data, nannyUUID, mgr, clicked, displayName);
        } else if (title.equals(TITLE_BEHAVIOR)) {
            handleBehaviorClick(event, player, data, nannyUUID, mgr, displayName);
        } else if (title.equals(TITLE_SUPPLIES)) {
            handleSuppliesClick(event, player, data, nannyUUID, mgr);
        } else if (title.equals(TITLE_ADVANCED)) {
            handleAdvancedClick(event, player, data, nannyUUID, mgr);
        } else if (title.equals(TITLE_ORES)) {
            handleOresClick(event, player, data, displayName);
        }
    }

    /** The ores she points out while mining: one item per kind, click to switch it on or off. */
    public static void openOres(Player player, Plugin plugin) {
        NannyManager mgr = plugin.getNannyManager();
        NannyData data = mgr == null ? null : mgr.getNannyForOwner(player.getUniqueId());
        if (data == null) return;
        Inventory menu = Bukkit.createInventory(player, 9 * 3, TITLE_ORES);
        int slot = 0;
        for (String kind : com.storynook.nanny.mining.OrePreference.KINDS) {
            Material mat = Material.matchMaterial(kind);
            if (mat == null) continue;
            boolean on = !data.getOreMuted().contains(kind);
            ItemStack item = new ItemStack(mat);
            ItemMeta meta = item.getItemMeta();
            if (meta != null) {
                String name = com.storynook.nanny.mining.OrePreference.shortName(kind);
                meta.setDisplayName((on ? ChatColor.GREEN : ChatColor.GRAY)
                        + name.substring(0, 1).toUpperCase() + name.substring(1));
                meta.setLore(Arrays.asList(
                    on ? ChatColor.GREEN + "✔ She points this out" : ChatColor.GRAY + "✘ She keeps quiet about this",
                    ChatColor.YELLOW + "Click to toggle"));
                item.setItemMeta(meta);
            }
            if (on) glow(item);
            menu.setItem(slot++, item);
        }
        menu.setItem(18, namedItem(Material.ARROW, ChatColor.YELLOW + "Back",
                ChatColor.GRAY + "Back to Behavior"));
        menu.setItem(25, namedItem(Material.LIME_DYE, ChatColor.GREEN + "Point out everything",
                ChatColor.GRAY + "Switch every ore on"));
        menu.setItem(26, namedItem(Material.GRAY_DYE, ChatColor.GRAY + "Point out nothing",
                ChatColor.GRAY + "Switch every ore off"));
        player.openInventory(menu);
    }

    private static ItemStack namedItem(Material mat, String name, String lore) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            meta.setLore(Arrays.asList(lore));
            item.setItemMeta(meta);
        }
        return item;
    }

    private void handleOresClick(InventoryClickEvent event, Player player, NannyData data, String displayName) {
        Material type = event.getCurrentItem().getType();
        java.util.Set<String> muted = data.getOreMuted();
        if (type == Material.ARROW) {
            openBehavior(player, plugin);
            return;
        } else if (type == Material.LIME_DYE) {
            muted.clear();
        } else if (type == Material.GRAY_DYE) {
            muted.addAll(com.storynook.nanny.mining.OrePreference.KINDS);
        } else if (com.storynook.nanny.mining.OrePreference.KINDS.contains(type.name())) {
            if (!muted.remove(type.name())) muted.add(type.name());
        } else {
            return;
        }
        data.save(plugin.getDataFolder());
        openOres(player, plugin);
    }

    private void handleAdvancedClick(InventoryClickEvent event, Player player, NannyData data,
                                     UUID nannyUUID, NannyManager mgr) {
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null) return;
        Material type = clicked.getType();

        if (type == Material.BOOK) {
            // Custom Tone cycler
            NannyData.MoodTier[] order = {
                NannyData.MoodTier.SWEET,
                NannyData.MoodTier.CARING,
                NannyData.MoodTier.STRICT,
                NannyData.MoodTier.WARDEN
            };
            NannyData.MoodTier current = data.getCustomTone();
            int next = 0;
            for (int i = 0; i < order.length; i++) {
                if (order[i] == current) { next = (i + 1) % order.length; break; }
            }
            data.setCustomTone(order[next]);
            data.save(plugin.getDataFolder());
            player.sendMessage(ChatColor.AQUA + "Custom Tone: " + ChatColor.WHITE + order[next].name());
            openAdvanced(player, plugin);
            return;
        }

        if (type != Material.LIME_DYE && type != Material.GRAY_DYE) return;
        Capability cap = readCapability(clicked, plugin);
        if (cap == null) return;
        Boolean cur = data.getCustomSettings().get(cap.name());
        boolean newVal = !Boolean.TRUE.equals(cur);
        data.getCustomSettings().put(cap.name(), newVal);
        data.save(plugin.getDataFolder());
        String label = capInfo(cap)[0];
        player.sendMessage(label + ": " + (newVal ? ChatColor.GREEN + "On" : ChatColor.RED + "Off"));
        openAdvanced(player, plugin);
    }

    private void handleSuppliesClick(InventoryClickEvent event, Player player, NannyData data,
                                     UUID nannyUUID, NannyManager mgr) {
        Material type = event.getCurrentItem() == null ? Material.AIR : event.getCurrentItem().getType();

        if (type == Material.CHEST) {
            NannyData.ChestMode[] order = NannyData.ChestMode.values();
            int next = (data.getChestMode().ordinal() + 1) % order.length;
            data.setChestMode(order[next]);
            data.save(plugin.getDataFolder());
            openSupplies(player, plugin);
        } else if (type == Material.CRAFTING_TABLE) {
            NannyData.CraftingMode[] order = NannyData.CraftingMode.values();
            int next = (data.getCraftingMode().ordinal() + 1) % order.length;
            data.setCraftingMode(order[next]);
            data.save(plugin.getDataFolder());
            openSupplies(player, plugin);
        } else if (type == Material.PAPER) {
            ItemMeta meta = event.getCurrentItem().getItemMeta();
            String label = meta != null && meta.hasDisplayName() ? ChatColor.stripColor(meta.getDisplayName()) : "";
            String inputType = null;
            if (label.equals("Change Threshold")) inputType = "nannyChangeThreshold";
            else if (label.equals("Feed Threshold")) inputType = "nannyFeedThreshold";
            else if (label.equals("Hydration Threshold")) inputType = "nannyHydrationThreshold";
            if (inputType == null) return;
            plugin.setAwaitingInput(player.getUniqueId(), inputType);
            player.closeInventory();
            player.sendMessage(ChatColor.YELLOW + "Type the new value in chat:");
        }
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        if (!event.getView().getTitle().equals(TITLE_SUPPLIES)) return;
        for (int slot : event.getRawSlots()) {
            if (SupplySlots.isMenuSlot(slot)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent event) {
        if (!event.getView().getTitle().equals(TITLE_SUPPLIES)) return;
        Player player = (Player) event.getPlayer();
        NannyManager mgr = plugin.getNannyManager();
        ItemStack[] shownBefore = suppliesSnapshots.remove(player.getUniqueId());

        // Anything that snuck into a decoration slot (5, 6, 7, 8, 10, 12, 14, 16) or the divider /
        // work bag rows (36-53) is about to be thrown away — hand it back instead of destroying it.
        // The bag row is only a picture of her bag: her real bag is never written from here.
        Inventory top = event.getInventory();
        int[] handBack = new int[8 + 18];
        int[] decoSlots = {5, 6, 7, 8, 10, 12, 14, 16};
        System.arraycopy(decoSlots, 0, handBack, 0, 8);
        for (int i = 0; i < 18; i++) handBack[8 + i] = SupplySlots.DIVIDER_FIRST + i;
        for (int deco : handBack) {
            ItemStack item = top.getItem(deco);
            if (item == null || item.getType() == Material.AIR) continue;
            if (SupplySlots.isDividerSlot(deco) && item.getType() == Material.LIGHT_GRAY_STAINED_GLASS_PANE) {
                continue; // the divider decoration itself
            }
            if (SupplySlots.isBagSlot(deco)) {
                // A bag-row stack is only a picture of her real bag (possibly out of date), so it
                // is never handed back: that could duplicate something she has already used.
                // Nothing can be placed here by a click or drag, so nothing real can be lost.
                top.setItem(deco, null);
                continue;
            }
            top.setItem(deco, null);
            java.util.Map<Integer, ItemStack> leftover = player.getInventory().addItem(item);
            for (ItemStack rest : leftover.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), rest);
            }
        }

        if (mgr == null) return;
        NannyData data = mgr.getNannyForOwner(player.getUniqueId());
        if (data == null) return;

        if (shownBefore == null) return; // no snapshot (e.g. the "No Nanny" view): nothing to write back
        Inventory inv = event.getInventory();
        ItemStack[] live = data.getPersonalInventory();
        if (live == null) {
            live = new ItemStack[18];
            data.setPersonalInventory(live);
        }
        // Only slots the player changed in the GUI are written; the rest stay as she has them now.
        boolean changed = false;
        for (int i = 0; i < 18 && i < live.length; i++) {
            ItemStack now = inv.getItem(18 + i);
            if (!java.util.Objects.equals(now, shownBefore[i])) {
                live[i] = now;
                changed = true;
            }
        }
        if (changed) data.markDirty();
        data.save(plugin.getDataFolder());
    }

    private void handleGeneralClick(InventoryClickEvent event, Player player, NannyData data,
                                    UUID nannyUUID, NannyManager mgr, String displayName) {
        Material type = event.getCurrentItem().getType();

        com.storynook.nanny.home.HomeScanner homeScanner = mgr == null ? null : mgr.getHomeScanner();
        org.bukkit.Location stand = player.getLocation();
        String standWorld = stand.getWorld() == null ? null : stand.getWorld().getName();
        if (type == Material.FILLED_MAP) {
            data.setHomeAuto(!data.isHomeAuto());
            data.save(plugin.getDataFolder());
            player.sendMessage("Home area: " + ChatColor.YELLOW
                    + (data.isHomeAuto() ? "grows by itself" : "fixed radius of " + data.getHomeRadius() + " blocks"));
            openGeneral(player, plugin);
        } else if (type == Material.SPYGLASS) {
            player.closeInventory();
            com.storynook.nanny.home.HomeOutline.show(plugin, player, data, homeScanner);
            player.sendMessage(ChatColor.GREEN + "Showing the edge of her home for 30 seconds.");
        } else if (type == Material.LIME_CONCRETE) {
            boolean changed = homeScanner != null && homeScanner.addCell(data, standWorld,
                    stand.getBlockX(), stand.getBlockZ(), System.currentTimeMillis());
            if (changed) data.save(plugin.getDataFolder());
            player.sendMessage(changed ? ChatColor.GREEN + "This square is now part of her home."
                    : ChatColor.YELLOW + "This square is already part of her home (or you are in another world).");
            openGeneral(player, plugin);
        } else if (type == Material.RED_CONCRETE) {
            boolean changed = homeScanner != null && homeScanner.removeCell(data, standWorld,
                    stand.getBlockX(), stand.getBlockZ());
            if (changed) data.save(plugin.getDataFolder());
            player.sendMessage(changed ? ChatColor.GREEN + "This square is no longer part of her home."
                    : ChatColor.YELLOW + "The squares right round her home point always stay.");
            openGeneral(player, plugin);
        } else if (type == Material.NAME_TAG) {
            plugin.setAwaitingInput(player.getUniqueId(), "nannyName");
            player.closeInventory();
            player.sendMessage(ChatColor.YELLOW + "Type the new Nanny name in chat:");
        } else if (type == Material.PLAYER_HEAD) {
            plugin.setAwaitingInput(player.getUniqueId(), "nannySkinUrl");
            player.closeInventory();
            player.sendMessage(ChatColor.YELLOW + "Type a player name to copy their skin (or 'default' to reset):");
        } else if (type == Material.LEAD || type == Material.STRING) {
            boolean newFollow = !data.isFollowMode();
            data.setFollowMode(newFollow);
            data.save(plugin.getDataFolder());
            mgr.setFollowMode(nannyUUID, newFollow, player);
            player.sendMessage("Follow mode: " + (newFollow ? ChatColor.GREEN + "On" : ChatColor.RED + "Off"));
            openGeneral(player, plugin);
        } else if (type == Material.RED_BED) {
            mgr.setHome(nannyUUID, player.getLocation());
            player.sendMessage(ChatColor.GREEN + "Nanny home set to your location.");
            openGeneral(player, plugin);
        } else if (type == Material.ENDER_PEARL) {
            mgr.summonToPlayer(nannyUUID, player);
            player.sendMessage(ChatColor.GREEN + "Nanny summoned.");
        }
    }

    private void handleLittlesClick(InventoryClickEvent event, Player player, NannyData data,
                                  UUID nannyUUID, NannyManager mgr, ItemStack clicked, String displayName) {
        Material type = clicked.getType();
        int page = littlesPage.getOrDefault(player.getUniqueId(), 0);

        if (type == Material.RED_STAINED_GLASS_PANE) {
            if (page > 0) openLittles(player, plugin, page - 1);
        } else if (type == Material.GREEN_STAINED_GLASS_PANE) {
            openLittles(player, plugin, page + 1);
        } else if (type == Material.PLAYER_HEAD) {
            UUID targetUUID = littleHeadMap.get(displayName);
            if (targetUUID == null) return;
            if (event.getClick().isRightClick()) {
                if (!data.getLittles().contains(targetUUID)) return;
                plugin.setAwaitingInput(player.getUniqueId(), "nannyPetNames:" + targetUUID);
                player.closeInventory();
                player.sendMessage(ChatColor.YELLOW + "Type what the Nanny should call " + displayName
                        + " in chat, up to 5 separated by commas (for example: pup, good girl)."
                        + " Type 'clear' to remove them.");
                return;
            }
            if (data.getLittles().contains(targetUUID)) {
                mgr.removeLittle(nannyUUID, targetUUID);
                player.sendMessage("Removed " + displayName + " as a little.");
            } else {
                mgr.addLittle(nannyUUID, targetUUID);
                player.sendMessage("Added " + displayName + " as a little.");
            }
            openLittles(player, plugin, page);
        }
    }

    private void handleBehaviorClick(InventoryClickEvent event, Player player, NannyData data,
                                     UUID nannyUUID, NannyManager mgr, String displayName) {
        Material type = event.getCurrentItem().getType();

        // Where she talks, and the chat room button (routed by name: these share materials with nothing else)
        String clickedName = ChatColor.stripColor(displayName);
        if (clickedName != null && clickedName.equals("Talks in Local")) {
            data.setTalksInLocal(!data.isTalksInLocal());
            data.save(plugin.getDataFolder());
            player.sendMessage("Talks in Local: "
                    + (data.isTalksInLocal() ? ChatColor.GREEN + "On" : ChatColor.RED + "Off"));
            openBehavior(player, plugin);
            return;
        }
        if (clickedName != null && clickedName.equals("Talks in Global")) {
            data.setTalksInGlobal(!data.isTalksInGlobal());
            data.save(plugin.getDataFolder());
            player.sendMessage("Talks in Global: "
                    + (data.isTalksInGlobal() ? ChatColor.GREEN + "On" : ChatColor.RED + "Off"));
            openBehavior(player, plugin);
            return;
        }
        if (clickedName != null && clickedName.equals("Diaper Checks")) {
            data.setDiaperChecks(!data.isDiaperChecks());
            data.save(plugin.getDataFolder());
            player.sendMessage("Diaper checks: "
                    + (data.isDiaperChecks() ? ChatColor.GREEN + "On" : ChatColor.RED + "Off"));
            openBehavior(player, plugin);
            return;
        }
        if (clickedName != null && clickedName.startsWith("Nanny Chat")) {
            toggleRoom(player, plugin, data);
            openBehavior(player, plugin);
            return;
        }

        // Mood tier wool clicks
        for (NannyData.MoodTier tier : NannyData.MoodTier.values()) {
            if (displayName.equals(tier.name())) {
                data.setMoodTier(tier);
                com.storynook.nanny.PermissionWiring.clearHerNos(plugin, data, null);   // a new mood starts without her old no's
                data.save(plugin.getDataFolder());
                player.sendMessage("Mood tier: " + ChatColor.YELLOW + tier.name());
                openBehavior(player, plugin);
                return;
            }
        }

        if (type == Material.PAPER) {
            // Multiple PAPER items live in the Behavior tab; route by display name.
            // The threshold knob's label starts with "Potty Threshold" (suffixed
            // with the current value). Everything else falls through to the
            // existing Chat enable/disable toggle.
            String stripped = ChatColor.stripColor(displayName);
            if (stripped != null && stripped.startsWith("Potty Threshold")) {
                plugin.setAwaitingInput(player.getUniqueId(), "nannyPottyThreshold");
                player.closeInventory();
                player.sendMessage(ChatColor.YELLOW
                        + "Type a number 0-99 in chat (0 = escort on every warning):");
                return;
            }
            data.setChatEnabled(!data.isChatEnabled());
            data.save(plugin.getDataFolder());
            player.sendMessage("Chat: " + (data.isChatEnabled() ? ChatColor.GREEN + "Enabled" : ChatColor.RED + "Disabled"));
            openBehavior(player, plugin);
        } else if (type == Material.OAK_SIGN) {
            NannyData.ChatRespondTo[] order = NannyData.ChatRespondTo.values();
            int next = (data.getChatRespondTo().ordinal() + 1) % order.length;
            data.setChatRespondTo(order[next]);
            data.save(plugin.getDataFolder());
            player.sendMessage("Chat scope: " + ChatColor.YELLOW + order[next].name());
            openBehavior(player, plugin);
        } else if (type == Material.HOPPER) {
            data.setTidyChests(!data.isTidyChests());
            data.save(plugin.getDataFolder());
            player.sendMessage("Tidy chests: "
                    + (data.isTidyChests() ? ChatColor.GREEN + "On" : ChatColor.RED + "Off"));
            openBehavior(player, plugin);
        } else if (type == Material.SHEARS) {
            data.setHandWork(!data.isHandWork());
            data.save(plugin.getDataFolder());
            player.sendMessage("Work by hand: "
                    + (data.isHandWork() ? ChatColor.GREEN + "On" : ChatColor.RED + "Off"));
            openBehavior(player, plugin);
        } else if (type == Material.COMPASS) {
            data.setSeekEnabled(!data.isSeekEnabled());
            data.save(plugin.getDataFolder());
            player.sendMessage("Hide and seek: "
                    + (data.isSeekEnabled() ? ChatColor.GREEN + "On" : ChatColor.RED + "Off"));
            openBehavior(player, plugin);
        } else if (type == Material.IRON_PICKAXE && event.getClick().isRightClick()) {
            openOres(player, plugin);
        } else if (type == Material.IRON_PICKAXE) {
            data.setMiningHelp(!data.isMiningHelp());
            data.save(plugin.getDataFolder());
            player.sendMessage("Helps while mining: "
                    + (data.isMiningHelp() ? ChatColor.GREEN + "On" : ChatColor.RED + "Off"));
            openBehavior(player, plugin);
        } else if (type == Material.WRITABLE_BOOK || type == Material.BOOK) {
            ItemMeta meta = event.getCurrentItem().getItemMeta();
            String label = meta != null && meta.hasDisplayName()
                    ? ChatColor.stripColor(meta.getDisplayName()) : "";
            if (!"Chat Tier".equals(label)) return;
            NannyData.ChatTier[] order = NannyData.ChatTier.values();
            int next = (data.getChatTier().ordinal() + 1) % order.length;
            data.setChatTier(order[next]);
            data.save(plugin.getDataFolder());
            player.sendMessage("Chat tier: " + ChatColor.YELLOW + order[next].name());
            openBehavior(player, plugin);
        } else if (type == Material.IRON_BARS) {
            if (!com.storynook.nanny.NannyPolicy.allows(data, com.storynook.nanny.Capability.ARMOR_LOCK)) {
                player.sendMessage(ChatColor.RED + "Armor lock requires a stricter mood tier.");
                return;
            }
            boolean anyLocked = false;
            for (Boolean b : data.getLockedArmor().values()) {
                if (Boolean.TRUE.equals(b)) { anyLocked = true; break; }
            }
            boolean newState = !anyLocked;
            data.getLockedArmor().clear();
            for (UUID little : data.getLittles()) data.getLockedArmor().put(little, newState);
            data.getLockedArmor().put(data.getOwnerUUID(), newState);
            data.save(plugin.getDataFolder());
            player.sendMessage("Armor lock: " + (newState ? ChatColor.GREEN + "On" : ChatColor.RED + "Off"));
            openBehavior(player, plugin);
        } else if (type == Material.OAK_FENCE) {
            openBehavior(player, plugin);
        } else if (type == Material.BLUE_BED) {
            data.setBedtimeEnabled(!data.isBedtimeEnabled());
            data.save(plugin.getDataFolder());
            player.sendMessage("Bedtime: " + (data.isBedtimeEnabled() ? ChatColor.GREEN + "On" : ChatColor.RED + "Off"));
            openBehavior(player, plugin);
        } else if (type == Material.WHITE_BED) {
            data.setNapsEnabled(!data.isNapsEnabled());
            data.save(plugin.getDataFolder());
            player.sendMessage("Naps: " + (data.isNapsEnabled() ? ChatColor.GREEN + "On" : ChatColor.RED + "Off"));
            openBehavior(player, plugin);
        } else if (type == Material.BARRIER) {
            data.setBlockOtherCaregivers(!data.isBlockOtherCaregivers());
            data.save(plugin.getDataFolder());
            player.sendMessage("Block other caregivers: " + (data.isBlockOtherCaregivers()
                    ? ChatColor.GREEN + "On" : ChatColor.RED + "Off"));
            openBehavior(player, plugin);
        } else if (type == Material.WHEAT) {
            data.setAccidentEncouragement(!data.isAccidentEncouragement());
            data.save(plugin.getDataFolder());
            player.sendMessage("Encourage accidents: " + (data.isAccidentEncouragement()
                    ? ChatColor.GREEN + "On" : ChatColor.RED + "Off"));
            openBehavior(player, plugin);
        } else if (type == Material.SUNFLOWER) {
            data.setPottyEncouragement(!data.isPottyEncouragement());
            data.save(plugin.getDataFolder());
            player.sendMessage("Encourage potty use: " + (data.isPottyEncouragement()
                    ? ChatColor.GREEN + "On" : ChatColor.RED + "Off"));
            openBehavior(player, plugin);
        } else if (type == Material.MINECART) {
            data.setPottyEscort(!data.isPottyEscort());
            data.save(plugin.getDataFolder());
            player.sendMessage("Potty escort: " + (data.isPottyEscort()
                    ? ChatColor.GREEN + "On" : ChatColor.RED + "Off"));
            openBehavior(player, plugin);
        }
    }
}
