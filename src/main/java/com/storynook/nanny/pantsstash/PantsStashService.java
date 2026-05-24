package com.storynook.nanny.pantsstash;

import com.storynook.nanny.NannyData;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Session-only per-ward leggings stash service. The Nanny calls
 * {@link #stash(Player, NannyData, StashedPants.Reason)} just before seating a ward
 * on a toilet whose leggings would otherwise block. After the carry's rise step,
 * {@code restore(...)} (added in a later task) decides what goes back on.
 *
 * <p>One entry per ward at a time. Concurrent carries to the same ward refuse
 * cleanly via {@link #has(UUID)}.
 */
public final class PantsStashService {

    private final Map<UUID, StashedPants> stashes = new ConcurrentHashMap<>();

    public boolean has(UUID wardId) {
        return wardId != null && stashes.containsKey(wardId);
    }

    /**
     * Stash the ward's current leggings (if any). Returns false if the ward
     * already has a stash (do not double-stash; the second carry should bail).
     * Removes the leggings from the ward via {@code setLeggings(null)} on success.
     */
    public boolean stash(Player ward, NannyData nanny, StashedPants.Reason reason) {
        if (ward == null || nanny == null || reason == null) return false;
        if (stashes.containsKey(ward.getUniqueId())) return false;
        ItemStack current = ward.getInventory().getLeggings();
        // Allow stash even when leggings == null — needed by mercy break where
        // the binding diaper might already be missing for some reason.
        StashedPants entry = new StashedPants(
                current == null ? null : current.clone(),
                nanny.getNannyUUID(),
                reason,
                System.currentTimeMillis());
        stashes.put(ward.getUniqueId(), entry);
        ward.getInventory().setLeggings(null);
        return true;
    }

    /** Peek at the current stash for tests/diagnostics. Null if none. */
    public StashedPants peek(UUID wardId) {
        return wardId == null ? null : stashes.get(wardId);
    }

    /**
     * Drop the stash without applying it — used by cleanup paths where we
     * can't safely restore (ward offline, Nanny invalid, server shutdown).
     */
    public void clearWithoutRestore(UUID wardId) {
        if (wardId != null) stashes.remove(wardId);
    }

    /**
     * Restore without the coin-flip-to-punish branch and without the Plugin
     * cascade. Used directly for {@code Reason.MERCY_BREAK} (always restores
     * unchanged) and by tests. The full plugin-aware {@link #restore} is the
     * production entry point for {@code Reason.PANTS_BLOCK}.
     */
    public void restorePlain(Player ward) {
        if (ward == null) return;
        StashedPants entry = stashes.remove(ward.getUniqueId());
        if (entry == null) return;
        if (entry.original() != null) {
            ward.getInventory().setLeggings(entry.original());
        }
    }

    /**
     * Full restore decision tree. Production entry point for PANTS_BLOCK; for
     * MERCY_BREAK it short-circuits to a plain restore (same item).
     *
     * <ul>
     *   <li>MERCY_BREAK → restore the same binding diaper unchanged.</li>
     *   <li>PANTS_BLOCK → consult {@link CoinFlipPolicy}. If it lands, call
     *       {@code DiaperPunishment.start} for a random Min..Max days and cascade
     *       the original pants to Nanny inv → ward inv → ground. Else give the
     *       original back.</li>
     * </ul>
     */
    public void restore(Player ward, com.storynook.Plugin plugin) {
        if (ward == null) return;
        StashedPants entry = stashes.remove(ward.getUniqueId());
        if (entry == null) return;

        // Mercy: same item, period.
        if (entry.reason() == StashedPants.Reason.MERCY_BREAK) {
            if (entry.original() != null) ward.getInventory().setLeggings(entry.original());
            return;
        }

        // PANTS_BLOCK path. Resolve Nanny data.
        com.storynook.nanny.NannyManager mgr = (plugin != null) ? plugin.getNannyManager() : null;
        com.storynook.nanny.NannyData data = (mgr == null) ? null
                : mgr.getAllNannies().get(entry.nannyUUID());
        if (data == null || plugin == null) {
            // Fallback: just give the pants back.
            if (entry.original() != null) ward.getInventory().setLeggings(entry.original());
            return;
        }

        int score = data.getBehaviorScore().getOrDefault(ward.getUniqueId(), 0);
        int floor   = ((Number) plugin.getGlobalConfig().getOrDefault("Nanny_Punishment_Coin_Flip_Score_Floor", -40)).intValue();
        int chance  = ((Number) plugin.getGlobalConfig().getOrDefault("Nanny_Punishment_Coin_Flip_Chance", 33)).intValue();
        long cdSec  = ((Number) plugin.getGlobalConfig().getOrDefault("Nanny_Punishment_Coin_Flip_Cooldown_Seconds", 1800)).longValue();
        boolean onCooldown = plugin.isCoinFlipOnCooldown(ward.getUniqueId(), cdSec * 1000L);

        boolean swap = CoinFlipPolicy.shouldSwap(score, floor, chance, onCooldown,
                () -> java.util.concurrent.ThreadLocalRandom.current().nextInt(100));

        if (!swap) {
            if (entry.original() != null) ward.getInventory().setLeggings(entry.original());
            return;
        }

        // Swap fires — start a real DiaperPunishment, cascade the original pants.
        plugin.recordCoinFlip(ward.getUniqueId());
        int minDays = ((Number) plugin.getGlobalConfig().getOrDefault(
                "Nanny_Behavior_Diaper_Punishment_Min_Days", 1)).intValue();
        int maxDays = ((Number) plugin.getGlobalConfig().getOrDefault(
                "Nanny_Behavior_Diaper_Punishment_Max_Days", 3)).intValue();
        int days = (maxDays > minDays)
                ? java.util.concurrent.ThreadLocalRandom.current().nextInt(minDays, maxDays + 1)
                : minDays;
        plugin.getDiaperPunishment().start(data, ward, days);
        cascadeOriginalPants(data, ward, entry.original());
    }

    /**
     * True iff the ward is wearing a binding-cursed leather-leggings diaper that is
     * NOT part of an active diaper-punishment. The punishment check is what keeps
     * this off active punishments (they own their own expire/forgive removal path).
     */
    public static boolean isNonPunishmentBindingDiaper(Player ward,
                                                       com.storynook.Plugin plugin) {
        if (ward == null || plugin == null) return false;
        ItemStack legs = ward.getInventory().getLeggings();
        if (legs == null || legs.getType() != org.bukkit.Material.LEATHER_LEGGINGS) return false;
        if (legs.getItemMeta() == null
                || !legs.getItemMeta().hasEnchant(org.bukkit.enchantments.Enchantment.BINDING_CURSE)) {
            return false;
        }
        com.storynook.PlayerStatsManagement.PlayerStats stats = plugin.getPlayerStats(ward.getUniqueId());
        return stats != null && !stats.isDiaperPunishment();
    }

    /**
     * Remove a non-punishment binding diaper from the ward. The cursed diaper is
     * CONSUMED (taken away — not dropped; it's a cursed item, not the player's
     * pants). Fires the integration event and logs. When {@code announce} is true,
     * speaks the canned "binding_removed" line; the chat-ask channel passes false
     * because the AI already spoke its own reply alongside the &lt;REWARD:unbind&gt; tag.
     *
     * <p>Does NOT stamp the unbind cooldown — the escort channel does that on every roll.
     */
    public void freeFromBinding(Player ward, NannyData nanny,
                                com.storynook.Plugin plugin, boolean announce) {
        if (ward == null || plugin == null) return;
        ward.getInventory().setLeggings(null);

        if (plugin.getIntegrationsBus() != null) {
            plugin.getIntegrationsBus().fire(ward,
                    com.storynook.Integrations.events.ActionId.BINDING_REMOVED, ward,
                    Map.of("source", "nanny"));
        }

        com.storynook.nanny.NannyManager mgr = plugin.getNannyManager();
        if (announce && mgr != null && mgr.getCareEngine() != null) {
            mgr.getCareEngine().speakPostAction(ward, "binding_removed");
        }
        if (nanny != null && mgr != null) {
            com.storynook.nanny.NannyEventLog log = mgr.getEventLog(nanny.getNannyUUID());
            if (log != null) {
                log.log(com.storynook.nanny.NannyEventLog.NannyEventType.BINDING_REMOVED,
                        ward.getUniqueId(), "");
            }
        }
    }

    /**
     * Long-term storage for original pants displaced by a coin-flip-to-punish.
     * Cascade: Nanny personalInventory → ward inventory → ground drop.
     * Each stage uses an existing safe API; no path deletes the item.
     */
    private void cascadeOriginalPants(com.storynook.nanny.NannyData data, Player ward, ItemStack pants) {
        if (pants == null) return;
        // Try Nanny inv first.
        org.bukkit.inventory.ItemStack[] inv = data.getPersonalInventory();
        if (inv != null) {
            for (int i = 0; i < inv.length; i++) {
                if (inv[i] == null || inv[i].getType() == org.bukkit.Material.AIR) {
                    inv[i] = pants;
                    return;
                }
            }
        }
        // Ward inv.
        java.util.Map<Integer, ItemStack> leftover = ward.getInventory().addItem(pants);
        if (leftover.isEmpty()) return;
        // Ground.
        for (ItemStack drop : leftover.values()) {
            ward.getWorld().dropItemNaturally(ward.getLocation(), drop);
        }
    }
}
