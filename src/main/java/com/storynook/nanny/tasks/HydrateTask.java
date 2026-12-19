package com.storynook.nanny.tasks;

import com.storynook.Plugin;
import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.PlayerStatsManagement.UpdateStats;
import com.storynook.Event_Listeners.FeedingAction;
import com.storynook.nanny.Capability;
import com.storynook.nanny.NannyCareEngine;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import com.storynook.nanny.NannyEventLog;
import com.storynook.nanny.NannyInventoryManager;
import com.storynook.nanny.SupplyPolicy;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Care task: hydrate a thirsty little. Priority 70 + 5 severity bonus when
 * hydration is below 10. Prefers a water bottle (returns the empty glass
 * bottle to the Nanny's inventory for refill); falls back to a melon slice.
 *
 * <p>Extracted from {@code NannyCareEngine.doHydrate}. Test seam mirrors
 * {@link ChangeTask}.
 */
public final class HydrateTask implements NannyTask {

    private final java.util.function.Function<java.util.UUID, PlayerStats> statsLookup;
    private final NannyCareEngine engine;
    @SuppressWarnings("unused")
    private final Plugin plugin;

    public HydrateTask(Plugin plugin, NannyCareEngine engine) {
        this(plugin == null ? uuid -> null : plugin::getPlayerStats, engine, plugin);
    }

    /** Test-only constructor — supply a custom stats resolver. */
    public HydrateTask(java.util.function.Function<java.util.UUID, PlayerStats> statsLookup,
                       NannyCareEngine engine, Plugin plugin) {
        this.statsLookup = statsLookup;
        this.engine = engine;
        this.plugin = plugin;
    }

    @Override
    public String id() {
        return "hydrate";
    }

    @Override
    public Candidate evaluate(NannyEntity nanny, NannyData data, Player little) {
        PlayerStats stats = statsLookup.apply(little.getUniqueId());
        if (stats == null) return null;
        if (stats.getHydration() >= data.getHydrationThreshold()) return null;
        if (data.isOutOf("water")) return null;
        int priority = 70 + (stats.getHydration() < 10 ? 5 : 0);
        return new Candidate(priority, little, little.getLocation(), "hydrate");
    }

    @Override
    public Result act(NannyEntity nanny, NannyData data, Player little) {
        NannyInventoryManager inv = engine.getInventoryManager();
        // Provided supplies (stricter moods): decide before anything is taken from her.
        boolean hasOwn = inv.countAvailable(data, NannyInventoryManager::isWaterBottle) > 0
                || inv.countAvailable(data, NannyInventoryManager::isMelonSlice) > 0;
        SupplyPolicy.Source source = NannyCareEngine.supplySourceOrDefault(
                engine, data, little, hasOwn, Capability.FORCE_FEED_LAXATIVE);
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("nanny_supply", little.getName(),
                    "task", id(), "source", source.name());
        }
        if (source == SupplyPolicy.Source.PROVIDED || source == SupplyPolicy.Source.PROVIDED_HARSH) {
            // Same hydration as the water-bottle path, but nothing is taken from her
            // inventory and no empty bottle goes back into it.
            PlayerStats littleStats = statsLookup.apply(little.getUniqueId());
            if (littleStats != null) {
                littleStats.increaseHydration(30);
                UpdateStats.HydrationSpike.put(little.getUniqueId(), 10);
            }
            boolean harsh = source == SupplyPolicy.Source.PROVIDED_HARSH;
            if (harsh) {
                ItemStack lax = engine.conjureLaxative();
                if (lax != null) engine.giveLaxative(data, little, lax, com.storynook.nanny.LaxRecord.Why.PUNISHMENT);
            }
            nanny.faceLocation(little.getEyeLocation());
            NannyEventLog log = engine.getManager().getEventLog(data.getNannyUUID());
            if (log != null) {
                log.log(NannyEventLog.NannyEventType.FED_WARD, little.getUniqueId(),
                        harsh ? "provided_harsh" : "provided");
            }
            engine.speakPostAction(little, "hydrated_ward");
            return Result.DONE;
        }
        // Preferred: water bottle. Consume it, hydrate the little, return the empty
        // glass bottle to her inventory so she can refill at a water source.
        ItemStack waterBottle = inv.takeOne(data, NannyInventoryManager::isWaterBottle);
        if (waterBottle != null) {
            PlayerStats littleStats = statsLookup.apply(little.getUniqueId());
            if (littleStats != null) {
                littleStats.increaseHydration(30);
                UpdateStats.HydrationSpike.put(little.getUniqueId(), 10);
            }
            inv.storeOrDrop(data, new ItemStack(Material.GLASS_BOTTLE, 1), nanny.getLocation());
            nanny.faceLocation(little.getEyeLocation());
            NannyEventLog log = engine.getManager().getEventLog(data.getNannyUUID());
            if (log != null) {
                log.log(NannyEventLog.NannyEventType.FED_WARD, little.getUniqueId(), "water_bottle");
            }
            engine.speakPostAction(little, "hydrated_ward");
            return Result.DONE;
        }

        // Fallback: melon slice (existing behavior)
        ItemStack melon = inv.takeOne(data, NannyInventoryManager::isMelonSlice);
        if (melon == null) {
            engine.warnLowSupplies(data, little, "water");
            return Result.FAIL_RETRY;
        }
        FeedingAction.applyFeed(little, melon); // melon-slice path triggers HydrationSpike
        nanny.faceLocation(little.getEyeLocation());
        NannyEventLog log = engine.getManager().getEventLog(data.getNannyUUID());
        if (log != null) {
            log.log(NannyEventLog.NannyEventType.FED_WARD, little.getUniqueId(), "melon");
        }
        engine.speakPostAction(little, "hydrated_ward");
        return Result.DONE;
    }
}
