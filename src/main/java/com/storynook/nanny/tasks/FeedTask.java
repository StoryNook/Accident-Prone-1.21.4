package com.storynook.nanny.tasks;

import com.storynook.Plugin;
import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.Event_Listeners.FeedingAction;
import com.storynook.nanny.Capability;
import com.storynook.nanny.NannyCareEngine;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import com.storynook.nanny.NannyEventLog;
import com.storynook.nanny.NannyInventoryManager;
import com.storynook.nanny.SupplyPolicy;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Care task: feed a hungry little. Priority 75 + 10 severity bonus when food
 * level is at or below 4 (one heart of hunger left).
 *
 * <p>Extracted from {@code NannyCareEngine.doFeed}. Test seam mirrors
 * {@link ChangeTask}.
 */
public final class FeedTask implements NannyTask {

    private final java.util.function.Function<java.util.UUID, PlayerStats> statsLookup;
    private final NannyCareEngine engine;
    @SuppressWarnings("unused")
    private final Plugin plugin;

    public FeedTask(Plugin plugin, NannyCareEngine engine) {
        this(plugin == null ? uuid -> null : plugin::getPlayerStats, engine, plugin);
    }

    /** Test-only constructor — supply a custom stats resolver. */
    public FeedTask(java.util.function.Function<java.util.UUID, PlayerStats> statsLookup,
                    NannyCareEngine engine, Plugin plugin) {
        this.statsLookup = statsLookup;
        this.engine = engine;
        this.plugin = plugin;
    }

    @Override
    public String id() {
        return "feed";
    }

    @Override
    public Candidate evaluate(NannyEntity nanny, NannyData data, Player little) {
        if (little.getFoodLevel() >= data.getFeedThreshold()) return null;
        if (data.isOutOf("food")) return null;
        int priority = 75 + (little.getFoodLevel() <= 4 ? 10 : 0);
        return new Candidate(priority, little, little.getLocation(), "feed");
    }

    @Override
    public Result act(NannyEntity nanny, NannyData data, Player little) {
        NannyInventoryManager inv = engine.getInventoryManager();
        // Provided supplies (stricter moods): decide before anything is taken from her.
        // Crafting from her own materials counts as own food.
        boolean hasOwn = inv.countAvailable(data, NannyInventoryManager::isAnyFood) > 0;
        ItemStack craftedOwn = null;
        if (!hasOwn) {
            craftedOwn = inv.tryCraftFood(data);
            hasOwn = craftedOwn != null;
        }
        SupplyPolicy.Source source = NannyCareEngine.supplySourceOrDefault(
                engine, data, little, hasOwn, Capability.FORCE_FEED_LAXATIVE);
        if (com.storynook.debug.TestEvents.isEnabled()) {
            com.storynook.debug.TestEvents.event("nanny_supply", little.getName(),
                    "task", id(), "source", source.name());
        }
        if (source == SupplyPolicy.Source.PROVIDED || source == SupplyPolicy.Source.PROVIDED_HARSH) {
            if (craftedOwn != null) {
                // She decided to punish after crafting; keep the crafted food for later.
                inv.addToPersonalInventory(data, craftedOwn);
            }
            boolean harsh = source == SupplyPolicy.Source.PROVIDED_HARSH;
            ItemStack conjured = engine.conjureFood();
            if (conjured != null) FeedingAction.applyFeed(little, conjured);
            if (harsh) {
                ItemStack lax = engine.conjureLaxative();
                if (lax != null) FeedingAction.applyFeed(little, lax);
            }
            nanny.faceLocation(little.getEyeLocation());
            NannyEventLog log = engine.getManager().getEventLog(data.getNannyUUID());
            if (log != null) {
                log.log(NannyEventLog.NannyEventType.FED_WARD, little.getUniqueId(),
                        harsh ? "food=provided_harsh" : "food=provided");
            }
            engine.speakPostAction(little, "fed_ward");
            return Result.DONE;
        }
        ItemStack food = craftedOwn != null ? craftedOwn : inv.takeOne(data, NannyInventoryManager::isAnyFood);
        if (food == null) {
            engine.warnLowSupplies(data, little, "food");
            return Result.FAIL_RETRY;
        }
        FeedingAction.applyFeed(little, food);
        nanny.faceLocation(little.getEyeLocation());
        NannyEventLog log = engine.getManager().getEventLog(data.getNannyUUID());
        if (log != null) {
            log.log(NannyEventLog.NannyEventType.FED_WARD, little.getUniqueId(),
                    "food=" + food.getType().name());
        }
        engine.speakPostAction(little, "fed_ward");
        return Result.DONE;
    }
}
