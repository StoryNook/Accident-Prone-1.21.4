package com.storynook.nanny;

import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitTask;

import com.storynook.Plugin;
import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.Integrations.events.ActionId;

/**
 * Diaper-punishment subsystem.
 *
 * <p>Owns the per-little timer (target = absolute world tick), violation counting,
 * cursed-pants escalation, and expiration cleanup. Public API:
 *
 * <ul>
 *   <li>{@link #start(NannyData, Player, int)} — enact a new diaper-punishment on a little.</li>
 *   <li>{@link #isBlocked(Player)} — query for Toilet.canRelieveOnToilet / pee+poop commands.</li>
 *   <li>{@link #recordViolation(Player)} — called by toilet block path.</li>
 *   <li>{@link #tick()} — internal scheduler tick (every 1200 ticks). Checks timer expiration.</li>
 * </ul>
 */
public class DiaperPunishment {

    public static final long TICKS_PER_MC_DAY = 24000L;
    public static final int  CURSED_PANTS_CMD = 626015;
    /** Clean-item model number of the Thick Diaper (items/underwear.ThickDiaper). */
    static final int THICK_DIAPER_CLEAN_CMD = 626001;

    private final Plugin plugin;
    private BukkitTask tickTask;

    public DiaperPunishment(Plugin plugin) {
        this.plugin = plugin;
    }

    public void start(NannyData data, Player little, int requestedDays) {
        if (!Boolean.TRUE.equals(plugin.getGlobalConfig().get("Nanny_Behavior_enabled"))) return;
        PlayerStats stats = plugin.getPlayerStats(little.getUniqueId());
        if (stats == null) return;
        if (stats.isDiaperPunishment()) return; // already punished
        // Locking pants are on: starting would drop them on the floor and free the little from them.
        if (LockWiring.wearsLockingPants(plugin, little)) return;

        int min = configInt("Nanny_Behavior_Diaper_Punishment_Min_Days", 1);
        int max = configInt("Nanny_Behavior_Diaper_Punishment_Max_Days", 30);
        int days = clampDays(requestedDays, min, max);

        World w = little.getWorld();
        long target = w.getFullTime() + daysToTicks(days);

        stats.setDiaperPunishment(true);
        stats.setDiaperPunishmentExpiresAtTick(target);
        int defaultStrikes = configInt("Nanny_Behavior_Diaper_Punishment_Violations_Before_Escalation", 3);
        NannyData.MoodTier tier = data.getMoodTier() == null ? NannyData.MoodTier.STRICT : data.getMoodTier();
        int strikes = MoodLookup.readInt(plugin.getGlobalConfig(), tier, "Escalation_Strikes", defaultStrikes);
        stats.setDiaperPunishmentRemainingViolations(strikes);
        BehaviorScoreboard sb = plugin.getNannyManager().getBehaviorScoreboard();
        if (sb != null) {
            stats.setDiaperPunishmentScoreAtStart(sb.getScore(data, little.getUniqueId()));
        }
        stats.setDiaperPunishmentNannyUUID(data.getNannyUUID());
        stats.setDiaperPunishmentEscalated(false);

        // Force-equip binding-cursed thick diaper. Bypass Changing.applyChange
        // (which synthesizes a stats-typed diaper from the registry and would
        // not equip our specific cursed item). Drop existing leggings on the floor.
        ItemStack dia = buildBindingThickDiaper(little, stats);
        ItemStack existing = little.getInventory().getLeggings();
        // Real leggings go on the floor; a worn diaper is not an item, it is simply replaced.
        if (existing != null && existing.getType() != Material.AIR
                && !com.storynook.items.CustomItemCheck.isDiaper(existing)) {
            little.getWorld().dropItemNaturally(little.getLocation(), existing);
        }
        little.getInventory().setLeggings(dia);
        SelfChangeGuard.exempt(() -> stats.setUnderwearType(3));
        stats.setLayers(4);
        com.storynook.PlayerStatsManagement.SavePlayerStats.savePlayerStats(little);

        plugin.getIntegrationsBus().fire(little, ActionId.DIAPER_PUNISHMENT_STARTED, little,
                java.util.Map.of("days", days, "nanny", data.getNannyUUID().toString()));
        NannyEventLog startLog = plugin.getNannyManager().getEventLog(data.getNannyUUID());
        if (startLog != null) startLog.log(NannyEventLog.NannyEventType.DIAPER_PUNISHMENT_STARTED,
                little.getUniqueId(), "days=" + days);
        plugin.getLogger().info("[DiaperPunishment] started " + days + "d on " + little.getName());
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("punishment_start",
                    com.storynook.debug.TestNames.of(little),
                    "days", String.valueOf(days));
        }
    }

    public boolean isBlocked(Player p) {
        if (p == null) return false;
        PlayerStats stats = plugin.getPlayerStats(p.getUniqueId());
        return stats != null && stats.isDiaperPunishment();
    }

    public void recordViolation(Player little) {
        PlayerStats stats = plugin.getPlayerStats(little.getUniqueId());
        if (stats == null || !stats.isDiaperPunishment()) return;

        int remaining = stats.getDiaperPunishmentRemainingViolations() - 1;
        stats.setDiaperPunishmentRemainingViolations(remaining);

        UUID nid = stats.getDiaperPunishmentNannyUUID();
        NannyData data = null;
        BehaviorScoreboard sb = plugin.getNannyManager().getBehaviorScoreboard();
        if (nid != null) {
            data = plugin.getNannyManager().getAllNannies().get(nid);
            if (data != null && sb != null) {
                sb.record(data, little.getUniqueId(), "diaper_punishment_violated", -10);
            }
        }

        plugin.getIntegrationsBus().fire(little, ActionId.DIAPER_PUNISHMENT_VIOLATED, little,
                java.util.Map.of("remaining", remaining));
        if (data != null) {
            NannyEventLog violLog = plugin.getNannyManager().getEventLog(data.getNannyUUID());
            if (violLog != null) violLog.log(NannyEventLog.NannyEventType.DIAPER_PUNISHMENT_VIOLATED,
                    little.getUniqueId(), "remaining=" + remaining);
        }

        int score = -1;
        if (data != null && sb != null) score = sb.getScore(data, little.getUniqueId());
        int floor = configInt("Nanny_Behavior_Score_Floor", -100);
        if (shouldEscalate(remaining, score, floor)) escalate(little);
        com.storynook.PlayerStatsManagement.SavePlayerStats.savePlayerStats(little);
    }

    private void escalate(Player little) {
        PlayerStats stats = plugin.getPlayerStats(little.getUniqueId());
        if (stats == null || stats.isDiaperPunishmentEscalated()) return;

        // Cursed pants — bypass Changing.applyChange (which would synthesize a
        // stats-typed diaper instead of equipping our specific cursed item).
        // Drop any existing leggings on the floor before force-equipping.
        ItemStack pants = buildCursedPants();
        ItemStack current = little.getInventory().getLeggings();
        if (current != null && current.getType() != Material.AIR) {
            little.getWorld().dropItemNaturally(little.getLocation(), current);
        }
        little.getInventory().setLeggings(pants);
        SelfChangeGuard.exempt(() -> stats.setUnderwearType(0));
        stats.setLayers(0);
        stats.setDiaperPunishmentEscalated(true);

        plugin.getIntegrationsBus().fire(little, ActionId.CURSED_PANTS_EQUIPPED, little,
                java.util.Map.of("reason", "violation_escalation"));
        plugin.getIntegrationsBus().fire(little, ActionId.DIAPER_PUNISHMENT_ESCALATED, little,
                java.util.Map.of());
        UUID escalateNid = stats.getDiaperPunishmentNannyUUID();
        if (escalateNid != null) {
            NannyData escalateData = plugin.getNannyManager().getAllNannies().get(escalateNid);
            if (escalateData != null) {
                NannyEventLog escalateLog = plugin.getNannyManager().getEventLog(escalateData.getNannyUUID());
                if (escalateLog != null) escalateLog.log(NannyEventLog.NannyEventType.DIAPER_PUNISHMENT_ESCALATED,
                        little.getUniqueId(), "");
            }
        }
        plugin.getLogger().info("[DiaperPunishment] ESCALATED to cursed pants for " + little.getName());
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("punishment_escalate",
                    com.storynook.debug.TestNames.of(little));
        }
    }

    /**
     * Nanny-initiated lift of an active diaper-punishment (via AI {@code <REWARD:forgive>}).
     * Same end-state as {@link #expire} but no +10 score credit — being forgiven is
     * leniency, not earned by serving time. Logs a distinct event.
     */
    public void forgive(Player little) {
        PlayerStats stats = plugin.getPlayerStats(little.getUniqueId());
        if (stats == null || !stats.isDiaperPunishment()) return;

        ItemStack leggings = little.getInventory().getLeggings();
        if (isPunishmentLeggings(leggings) && !LockWiring.isLockingPants(plugin, leggings)) {
            little.getInventory().setLeggings(null);
        }

        UUID nid = stats.getDiaperPunishmentNannyUUID();
        stats.setDiaperPunishment(false);
        stats.setDiaperPunishmentExpiresAtTick(0L);
        stats.setDiaperPunishmentRemainingViolations(3);
        stats.setDiaperPunishmentScoreAtStart(0);
        stats.setDiaperPunishmentNannyUUID(null);
        stats.setDiaperPunishmentEscalated(false);

        plugin.getIntegrationsBus().fire(little, ActionId.DIAPER_PUNISHMENT_EXPIRED, little,
                java.util.Map.of("reason", "forgive"));
        if (nid != null) {
            NannyData fd = plugin.getNannyManager().getAllNannies().get(nid);
            if (fd != null) {
                clearActivePersistent(fd, little.getUniqueId(), "DIAPER_PUNISHMENT");
                NannyEventLog flog = plugin.getNannyManager().getEventLog(fd.getNannyUUID());
                if (flog != null) flog.log(NannyEventLog.NannyEventType.DIAPER_PUNISHMENT_EXPIRED,
                        little.getUniqueId(), "forgive");
            }
        }
        plugin.getLogger().info("[DiaperPunishment] forgiven for " + little.getName());
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("punishment_end",
                    com.storynook.debug.TestNames.of(little),
                    "reason", "forgive");
        }
        com.storynook.PlayerStatsManagement.SavePlayerStats.savePlayerStats(little);
    }

    private void expire(Player little) {
        PlayerStats stats = plugin.getPlayerStats(little.getUniqueId());
        if (stats == null || !stats.isDiaperPunishment()) return;

        // Strip cursed pants if equipped (never the Nanny's locking pants: they are her other lock)
        ItemStack leggings = little.getInventory().getLeggings();
        if (isPunishmentLeggings(leggings) && !LockWiring.isLockingPants(plugin, leggings)) {
            little.getInventory().setLeggings(null);
        }

        // Score credit — bypasses sycophancy gate. The little earned this by
        // serving out the full sentence; halving it would feel like the
        // system reneging on the reward.
        UUID nid = stats.getDiaperPunishmentNannyUUID();
        if (nid != null) {
            NannyData data = plugin.getNannyManager().getAllNannies().get(nid);
            BehaviorScoreboard sb = plugin.getNannyManager().getBehaviorScoreboard();
            if (data != null && sb != null) {
                sb.recordRaw(data, little.getUniqueId(), "diaper_punishment_expired", +50);
            }
        }

        stats.setDiaperPunishment(false);
        stats.setDiaperPunishmentExpiresAtTick(0L);
        stats.setDiaperPunishmentRemainingViolations(3);
        stats.setDiaperPunishmentScoreAtStart(0);
        stats.setDiaperPunishmentNannyUUID(null);
        stats.setDiaperPunishmentEscalated(false);

        plugin.getIntegrationsBus().fire(little, ActionId.DIAPER_PUNISHMENT_EXPIRED, little, java.util.Map.of());
        if (nid != null) {
            NannyData expireData = plugin.getNannyManager().getAllNannies().get(nid);
            if (expireData != null) {
                clearActivePersistent(expireData, little.getUniqueId(), "DIAPER_PUNISHMENT");
                NannyEventLog expireLog = plugin.getNannyManager().getEventLog(expireData.getNannyUUID());
                if (expireLog != null) expireLog.log(NannyEventLog.NannyEventType.DIAPER_PUNISHMENT_EXPIRED,
                        little.getUniqueId(), "");
            }
        }
        plugin.getLogger().info("[DiaperPunishment] expired for " + little.getName());
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("punishment_end",
                    com.storynook.debug.TestNames.of(little),
                    "reason", "expire");
        }
        com.storynook.PlayerStatsManagement.SavePlayerStats.savePlayerStats(little);
    }

    /**
     * Removes {@code capName} from the Nanny's per-little persistent-punishment list
     * and persists the YAML. Without this, expire/forgive clears the player stats
     * but leaves the Nanny's memory of the punishment intact — the AI prompt at
     * {@code NannyChatEngine.behaviorSection} keeps telling the model the little is
     * still wearing a binding diaper, and the persistent-slot cap in
     * {@code DisciplineDispatcher.pickAndEnactFromScore} stays full forever.
     */
    private void clearActivePersistent(NannyData data, UUID littleId, String capName) {
        java.util.List<String> active = data.getActivePersistentPunishments().get(littleId);
        if (active == null || !active.contains(capName)) return;
        active.remove(capName);
        if (active.isEmpty()) data.getActivePersistentPunishments().remove(littleId);
        data.markDirty();
    }

    /** Called every 1200 ticks (60s) by the scheduler task. */
    public void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerStats stats = plugin.getPlayerStats(p.getUniqueId());
            if (stats == null || !stats.isDiaperPunishment()) continue;
            if (p.getWorld().getFullTime() >= stats.getDiaperPunishmentExpiresAtTick()) {
                expire(p);
                continue;
            }
            // Mood-driven mercy. If score has risen above the tier's auto-forgive
            // threshold, lift the punishment early. tickAutoForgive may call forgive(),
            // after which isDiaperPunishment() is false and ensurePunishmentGearEquipped
            // would short-circuit anyway, but skip explicitly to make the flow clear.
            if (tickAutoForgive(p, stats)) continue;
            ensurePunishmentGearEquipped(p, stats);
        }
    }

    /**
     * Returns true if auto-forgive fired (caller should skip the gear-equip step).
     */
    private boolean tickAutoForgive(Player little, PlayerStats stats) {
        UUID nid = stats.getDiaperPunishmentNannyUUID();
        if (nid == null) return false;
        NannyData data = plugin.getNannyManager().getAllNannies().get(nid);
        if (data == null) return false;
        NannyData.MoodTier tier = data.getMoodTier() == null ? NannyData.MoodTier.STRICT : data.getMoodTier();
        int threshold = MoodLookup.readInt(plugin.getGlobalConfig(), tier, "Auto_Forgive_Score", 999);
        if (threshold >= 101) return false;   // any value past the +100 ceiling = effectively off
        BehaviorScoreboard sb = plugin.getNannyManager().getBehaviorScoreboard();
        if (sb == null) return false;
        int score = sb.getScore(data, little.getUniqueId());
        if (score < threshold) return false;
        NannyEventLog log = plugin.getNannyManager().getEventLog(data.getNannyUUID());
        if (log != null) log.log(NannyEventLog.NannyEventType.DIAPER_PUNISHMENT_FORGIVEN,
                little.getUniqueId(), "auto:score=" + score);
        forgive(little);
        NannyChatEngine ce = plugin.getNannyManager().getChatEngine();
        if (ce != null) ce.speakIfNearby(little, "punishment_auto_forgiven",
                "punish:autoforgive", 0L, NannyChatEngine.PRI_DISCIPLINE);
        return true;
    }

    /**
     * Re-equip cursed pants or binding diaper if the little isn't currently wearing
     * the appropriate punishment gear. Covers cases where the equip silently
     * failed earlier (e.g., during plugin upgrades) or the player somehow
     * removed it via dispenser, command, or another plugin.
     */
    private void ensurePunishmentGearEquipped(Player little, PlayerStats stats) {
        // Mercy-break suspends enforcement so the Nanny's carry can keep the
        // binding diaper off briefly. The carry's rise step puts it back.
        if (plugin.isMercyBreakActive(little.getUniqueId())) return;
        ItemStack current = little.getInventory().getLeggings();
        boolean wearingCursedPants = isCursedPants(current);
        boolean wearingBindingDiaper = isBindingDiaper(current);

        if (stats.isDiaperPunishmentEscalated()) {
            if (!wearingCursedPants) {
                if (current != null && current.getType() != Material.AIR) {
                    little.getWorld().dropItemNaturally(little.getLocation(), current);
                }
                little.getInventory().setLeggings(buildCursedPants());
                plugin.getLogger().info("[DiaperPunishment] re-equipped cursed pants for " + little.getName());
            }
        } else {
            if (!wearingBindingDiaper) {
                if (current != null && current.getType() != Material.AIR) {
                    little.getWorld().dropItemNaturally(little.getLocation(), current);
                }
                little.getInventory().setLeggings(buildBindingThickDiaper(little, stats));
                plugin.getLogger().info("[DiaperPunishment] re-equipped binding diaper for " + little.getName());
            }
        }
    }

    /** True when the little wears the gear this punishment needs right now (cursed pants once escalated, else the binding diaper). */
    public boolean gearWorn(Player little, PlayerStats stats) {
        if (little == null || stats == null || !stats.isDiaperPunishment()) return true;
        ItemStack current = little.getInventory().getLeggings();
        return stats.isDiaperPunishmentEscalated() ? isCursedPants(current) : isBindingDiaper(current);
    }

    /** The check-up's remedy: put the punishment gear back if it is missing (the same step the minute tick takes). */
    public void reequipGear(Player little) {
        PlayerStats stats = plugin.getPlayerStats(little.getUniqueId());
        if (stats != null && stats.isDiaperPunishment()) ensurePunishmentGearEquipped(little, stats);
    }

    /**
     * Cursed pants progress through CMDs 626015..626018 as wetness/fullness climb
     * (HandleAccident.changeLeggingsModel preserves meta on the swap). The full range is accepted so
     * overflow visuals aren't reset by the tick; the armor=0 modifier is required too (old pants lacked it).
     */
    private static boolean isCursedPants(ItemStack current) {
        if (current != null
                && current.getType() == Material.LEATHER_LEGGINGS
                && current.getItemMeta() != null
                && current.getItemMeta().hasCustomModelData()) {
            int cmd = current.getItemMeta().getCustomModelData();
            boolean cmdInRange = cmd >= CURSED_PANTS_CMD && cmd <= CURSED_PANTS_CMD + 3;
            boolean hasArmorOverride = false;
            try {
                java.util.Collection<org.bukkit.attribute.AttributeModifier> mods =
                        current.getItemMeta().getAttributeModifiers(org.bukkit.attribute.Attribute.ARMOR);
                if (mods != null) {
                    for (org.bukkit.attribute.AttributeModifier am : mods) {
                        if (am.getAmount() == 0.0) { hasArmorOverride = true; break; }
                    }
                }
            } catch (Throwable ignored) {}
            return cmdInRange && hasArmorOverride;
        }
        return false;
    }

    private static boolean isBindingDiaper(ItemStack current) {
        return current != null
                && current.getType() == Material.LEATHER_LEGGINGS
                && current.getItemMeta() != null
                && current.getItemMeta().hasEnchant(Enchantment.BINDING_CURSE);
    }

    public void start() {
        if (tickTask != null) return;
        tickTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1200L, 1200L);
    }

    public void stop() {
        if (tickTask != null) { tickTask.cancel(); tickTask = null; }
    }

    // -------------------------------------------------------------------------
    // Static helpers (pure, unit-testable)
    // -------------------------------------------------------------------------

    public static long daysToTicks(int days) {
        return (long) days * TICKS_PER_MC_DAY;
    }

    public static int clampDays(int requested, int min, int max) {
        return Math.max(min, Math.min(max, requested));
    }

    public static boolean shouldEscalate(int remainingStrikes, int score, int floor) {
        return remainingStrikes <= 0 || score <= floor;
    }

    /**
     * True if {@code stack} is a punishment leggings — either the cursed pants
     * (Unbreakable) or the binding thick diaper (BINDING_CURSE). Used by
     * {@link #expire} and {@link #forgive} to strip whichever variant the little
     * is currently wearing. Plain dyed/enchanted leather leggings that happen
     * to carry BINDING_CURSE from a curse-of-binding chestplate scenario are
     * not removed because we additionally require the CMD to be in the
     * 626xxx range (cursed pants CMD or the binding-thick-diaper CMD 626006).
     */
    // Kept recognising the legacy binding diaper (CMD 626006) on purpose: players may still be
    // wearing it, and expiry/forgive must remove it. The punishment sets the leggings slot and
    // the stats itself (it never goes through Changing.applyChange), so 626006 is self-consistent here.
    static boolean isPunishmentLeggings(ItemStack stack) {
        if (stack == null || stack.getType() != Material.LEATHER_LEGGINGS) return false;
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) return false;
        if (meta.isUnbreakable()) return true;
        if (!meta.hasEnchant(Enchantment.BINDING_CURSE)) return false;
        if (!meta.hasCustomModelData()) return false;
        int cmd = meta.getCustomModelData();
        return cmd == CURSED_PANTS_CMD || cmd == 626006;
    }

    public static ItemStack buildCursedPants() {
        ItemStack pants = new ItemStack(Material.LEATHER_LEGGINGS, 1);
        ItemMeta meta = pants.getItemMeta();
        if (meta == null) return pants;
        meta.setCustomModelData(CURSED_PANTS_CMD);
        // Equippable component pinned to the pants visual (mirrors pants.java).
        try {
            org.bukkit.inventory.meta.components.EquippableComponent equip = meta.getEquippable();
            equip.setSlot(org.bukkit.inventory.EquipmentSlot.LEGS);
            equip.setModel(org.bukkit.NamespacedKey.minecraft("pants"));
            meta.setEquippable(equip);
        } catch (Throwable ignored) { /* older API — best-effort */ }
        meta.addEnchant(Enchantment.BINDING_CURSE, 1, true);
        meta.setUnbreakable(true);
        // Strip armor protection — the punishment item should not be armor.
        org.bukkit.attribute.AttributeModifier armorMod = new org.bukkit.attribute.AttributeModifier(
                java.util.UUID.randomUUID(), "generic.armor", 0,
                org.bukkit.attribute.AttributeModifier.Operation.ADD_NUMBER,
                org.bukkit.inventory.EquipmentSlot.LEGS);
        meta.addAttributeModifier(org.bukkit.attribute.Attribute.ARMOR, armorMod);
        meta.setDisplayName(org.bukkit.ChatColor.DARK_RED + "Cursed Pants");
        meta.setLore(java.util.List.of(
                org.bukkit.ChatColor.GRAY + "Imposed by your Nanny as discipline.",
                org.bukkit.ChatColor.GRAY + "Indestructible. Cannot be removed."));
        pants.setItemMeta(meta);
        return pants;
    }

    /**
     * The punishment diaper is the plugin's ordinary Thick Diaper, worn the ordinary way
     * (same item a change would put on, so it has the real model and soils like any other).
     * What makes it a punishment is the state in PlayerStats, which blocks changes.
     * Falls back to the old hand-built leggings only if the design cannot be resolved.
     */
    private ItemStack buildBindingThickDiaper(Player little, PlayerStats stats) {
        try {
            com.storynook.DesignRegistry.DesignDef def = com.storynook.DesignRegistry.findByCleanCmd(
                    THICK_DIAPER_CLEAN_CMD);
            if (stats != null && def != null) {
                if (stats.getUnderwearType() != def.category) {
                    int resolved = com.storynook.DesignGate.resolveDesignOnEquip(
                            plugin, little, def.category, def.designId, def.giveKey);
                    final int resolvedDesign = resolved;
                    SelfChangeGuard.exempt(() -> stats.applyUnderwear(def.category, resolvedDesign));
                }
                ItemStack worn = com.storynook.Event_Listeners.PantsCrafting.buildWornLeggings(stats);
                if (worn != null) return worn;
            }
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().warning("[DiaperPunishment] could not build the thick diaper, "
                    + "using the plain fallback: " + e);
        }
        return buildLegacyBindingDiaper();
    }

    private ItemStack buildLegacyBindingDiaper() {
        ItemStack diaper = new ItemStack(Material.LEATHER_LEGGINGS, 1);
        ItemMeta meta = diaper.getItemMeta();
        if (meta != null) {
            meta.setCustomModelData(626006); // baseline thick diaper
            meta.addEnchant(Enchantment.BINDING_CURSE, 1, true);
            meta.setDisplayName(org.bukkit.ChatColor.DARK_PURPLE + "Punishment Diaper");
            diaper.setItemMeta(meta);
        }
        return diaper;
    }

    private int configInt(String key, int def) {
        Object v = plugin.getGlobalConfig().get(key);
        return (v instanceof Number) ? ((Number) v).intValue() : def;
    }
}
