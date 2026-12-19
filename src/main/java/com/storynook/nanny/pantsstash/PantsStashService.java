package com.storynook.nanny.pantsstash;

import com.storynook.nanny.NannyData;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Session-only per-little leggings stash service. The Nanny calls
 * {@link #stash(Player, NannyData, StashedPants.Reason)} just before seating a little
 * on a toilet whose leggings would otherwise block. After the carry's rise step,
 * {@code restore(...)} (added in a later task) decides what goes back on.
 *
 * <p>One entry per little at a time. Concurrent carries to the same little refuse
 * cleanly via {@link #has(UUID)}.
 */
public final class PantsStashService {

    private final Map<UUID, StashedPants> stashes = new ConcurrentHashMap<>();

    public boolean has(UUID littleId) {
        return littleId != null && stashes.containsKey(littleId);
    }

    /**
     * Stash the little's current leggings (if any). Returns false if the little
     * already has a stash (do not double-stash; the second carry should bail).
     * Removes the leggings from the little via {@code setLeggings(null)} on success.
     */
    public boolean stash(Player little, NannyData nanny, StashedPants.Reason reason) {
        if (little == null || nanny == null || reason == null) return false;
        if (stashes.containsKey(little.getUniqueId())) return false;
        ItemStack current = little.getInventory().getLeggings();
        // Allow stash even when leggings == null — needed by mercy break where
        // the binding diaper might already be missing for some reason.
        StashedPants entry = new StashedPants(
                current == null ? null : current.clone(),
                nanny.getNannyUUID(),
                reason,
                System.currentTimeMillis());
        stashes.put(little.getUniqueId(), entry);
        little.getInventory().setLeggings(null);
        return true;
    }

    /** Peek at the current stash for tests/diagnostics. Null if none. */
    public StashedPants peek(UUID littleId) {
        return littleId == null ? null : stashes.get(littleId);
    }

    /**
     * Drop the stash without applying it — used by cleanup paths where we
     * can't safely restore (little offline, Nanny invalid, server shutdown).
     */
    public void clearWithoutRestore(UUID littleId) {
        if (littleId != null) stashes.remove(littleId);
    }

    /**
     * Restore without the coin-flip-to-punish branch and without the Plugin
     * cascade. Used directly for {@code Reason.MERCY_BREAK} (always restores
     * unchanged) and by tests. The full plugin-aware {@link #restore} is the
     * production entry point for {@code Reason.PANTS_BLOCK}.
     */
    public void restorePlain(Player little) {
        if (little == null) return;
        StashedPants entry = stashes.remove(little.getUniqueId());
        if (entry == null) return;
        if (entry.original() != null) {
            little.getInventory().setLeggings(entry.original());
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
     *       the original pants to Nanny inv → little inv → ground. Else give the
     *       original back.</li>
     * </ul>
     */
    public void restore(Player little, com.storynook.Plugin plugin) {
        if (little == null) return;
        StashedPants entry = stashes.remove(little.getUniqueId());
        if (entry == null) return;

        // Mercy: same item, period.
        if (entry.reason() == StashedPants.Reason.MERCY_BREAK) {
            if (entry.original() != null) little.getInventory().setLeggings(entry.original());
            return;
        }

        // PANTS_BLOCK path. Resolve Nanny data.
        com.storynook.nanny.NannyManager mgr = (plugin != null) ? plugin.getNannyManager() : null;
        com.storynook.nanny.NannyData data = (mgr == null) ? null
                : mgr.getAllNannies().get(entry.nannyUUID());
        if (data == null || plugin == null) {
            // Fallback: just give the pants back.
            if (entry.original() != null) little.getInventory().setLeggings(entry.original());
            return;
        }

        int score = data.getBehaviorScore().getOrDefault(little.getUniqueId(), 0);
        int floor   = ((Number) plugin.getGlobalConfig().getOrDefault("Nanny_Punishment_Coin_Flip_Score_Floor", -40)).intValue();
        int chance  = ((Number) plugin.getGlobalConfig().getOrDefault("Nanny_Punishment_Coin_Flip_Chance", 33)).intValue();
        long cdSec  = ((Number) plugin.getGlobalConfig().getOrDefault("Nanny_Punishment_Coin_Flip_Cooldown_Seconds", 1800)).longValue();
        boolean onCooldown = plugin.isCoinFlipOnCooldown(little.getUniqueId(), cdSec * 1000L);

        boolean swap = CoinFlipPolicy.shouldSwap(score, floor, chance, onCooldown,
                () -> java.util.concurrent.ThreadLocalRandom.current().nextInt(100));

        if (!swap) {
            if (entry.original() != null) little.getInventory().setLeggings(entry.original());
            return;
        }

        // Swap fires — start a real DiaperPunishment, cascade the original pants.
        plugin.recordCoinFlip(little.getUniqueId());
        int minDays = ((Number) plugin.getGlobalConfig().getOrDefault(
                "Nanny_Behavior_Diaper_Punishment_Min_Days", 1)).intValue();
        int maxDays = ((Number) plugin.getGlobalConfig().getOrDefault(
                "Nanny_Behavior_Diaper_Punishment_Max_Days", 3)).intValue();
        int days = (maxDays > minDays)
                ? java.util.concurrent.ThreadLocalRandom.current().nextInt(minDays, maxDays + 1)
                : minDays;
        plugin.getDiaperPunishment().start(data, little, days);
        cascadeOriginalPants(data, little, entry.original());
    }

    /**
     * True iff the little is wearing a binding-cursed leather-leggings diaper that is
     * NOT part of an active diaper-punishment. The punishment check is what keeps
     * this off active punishments (they own their own expire/forgive removal path).
     */
    public static boolean isNonPunishmentBindingDiaper(Player little,
                                                       com.storynook.Plugin plugin) {
        if (little == null || plugin == null) return false;
        ItemStack legs = little.getInventory().getLeggings();
        if (legs == null || legs.getType() != org.bukkit.Material.LEATHER_LEGGINGS) return false;
        // Her binding mark, not the Curse of Binding every worn diaper carries (that would free, and so
        // delete, an ordinary diaper).
        if (!com.storynook.nanny.BindingMark.isMarked(plugin, legs)) return false;
        com.storynook.PlayerStatsManagement.PlayerStats stats = plugin.getPlayerStats(little.getUniqueId());
        return stats != null && !stats.isDiaperPunishment();
    }

    /**
     * Remove a non-punishment binding diaper from the little. The cursed diaper is
     * CONSUMED (taken away — not dropped; it's a cursed item, not the player's
     * pants). Fires the integration event and logs. When {@code announce} is true,
     * speaks the canned "binding_removed" line; the chat-ask channel passes false
     * because the AI already spoke its own reply alongside the &lt;REWARD:unbind&gt; tag.
     *
     * <p>Does NOT stamp the unbind cooldown — the escort channel does that on every roll.
     */
    public void freeFromBinding(Player little, NannyData nanny,
                                com.storynook.Plugin plugin, boolean announce) {
        if (little == null || plugin == null) return;
        // Free: the diaper stays on, only her lock comes off; the remembered order goes too.
        org.bukkit.inventory.ItemStack worn = little.getInventory().getLeggings();
        if (worn != null) {
            com.storynook.nanny.BindingMark.unmark(plugin, worn);
            little.getInventory().setLeggings(worn);
        }
        if (nanny != null) {
            java.util.List<String> act = nanny.getActivePersistentPunishments().get(little.getUniqueId());
            if (act != null) {
                act.remove("BINDING_LEGGINGS");
                if (act.isEmpty()) nanny.getActivePersistentPunishments().remove(little.getUniqueId());
                nanny.markDirty();
            }
        }

        if (plugin.getIntegrationsBus() != null) {
            plugin.getIntegrationsBus().fire(little,
                    com.storynook.Integrations.events.ActionId.BINDING_REMOVED, little,
                    Map.of("source", "nanny"));
        }

        com.storynook.nanny.NannyManager mgr = plugin.getNannyManager();
        if (announce && mgr != null && mgr.getCareEngine() != null) {
            mgr.getCareEngine().speakPostAction(little, "binding_removed");
        }
        if (nanny != null && mgr != null) {
            com.storynook.nanny.NannyEventLog log = mgr.getEventLog(nanny.getNannyUUID());
            if (log != null) {
                log.log(com.storynook.nanny.NannyEventLog.NannyEventType.BINDING_REMOVED,
                        little.getUniqueId(), "");
            }
        }
    }

    /**
     * Long-term storage for original pants displaced by a coin-flip-to-punish.
     * Cascade: Nanny personalInventory → little inventory → ground drop.
     * Each stage uses an existing safe API; no path deletes the item.
     */
    private void cascadeOriginalPants(com.storynook.nanny.NannyData data, Player little, ItemStack pants) {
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
        // Little inv.
        java.util.Map<Integer, ItemStack> leftover = little.getInventory().addItem(pants);
        if (leftover.isEmpty()) return;
        // Ground.
        for (ItemStack drop : leftover.values()) {
            little.getWorld().dropItemNaturally(little.getLocation(), drop);
        }
    }
}
