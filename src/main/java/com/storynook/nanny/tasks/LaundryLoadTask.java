package com.storynook.nanny.tasks;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Furnace;
import org.bukkit.entity.Player;
import org.bukkit.inventory.FurnaceInventory;
import org.bukkit.inventory.ItemStack;

import com.storynook.Plugin;
import com.storynook.nanny.NannyCareEngine;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import com.storynook.nanny.NannyEventLog;
import com.storynook.nanny.NannyInventoryManager;
import com.storynook.nanny.NannyNavigator;

/**
 * Background task: load one soiled cloth item into an idle washer Furnace and
 * top up coal if the furnace is unlit. Priority 35 (lowest of the at-home
 * background tasks). Sibling of {@link RefillBottleTask} / {@link DepositSoiledTask}.
 *
 * <p>Idle/loadable = smelt slot AND result slot both empty. The vanilla
 * FurnaceRecipe for LEATHER_LEGGINGS / SLIME_BALL drives the actual cook once
 * input + lit fuel are present; {@link com.storynook.Event_Listeners.washer}
 * rewrites the result to the clean item.
 */
public final class LaundryLoadTask implements NannyTask {

    private final Plugin plugin;
    private final NannyCareEngine engine;

    public LaundryLoadTask(Plugin plugin, NannyCareEngine engine) {
        this.plugin = plugin;
        this.engine = engine;
    }

    @Override
    public String id() {
        return "laundry_load";
    }

    /** sqrt(4.0) — matches the {@code distSq > 4.0} adjacency check in act(). */
    @Override
    public double actionRangeBlocks() {
        return 2.0;
    }

    private static boolean isCoal(ItemStack s) {
        return s != null && (s.getType() == Material.COAL || s.getType() == Material.CHARCOAL);
    }

    private static boolean isEmpty(ItemStack s) {
        return s == null || s.getType() == Material.AIR;
    }

    private static boolean isLoadable(Furnace f) {
        FurnaceInventory fi = f.getInventory();
        return isEmpty(fi.getSmelting()) && isEmpty(fi.getResult());
    }

    @Override
    public Candidate evaluate(NannyEntity nanny, NannyData data, Player little) {
        if (nanny == null || engine == null) return null;
        if (!Boolean.TRUE.equals(plugin.getGlobalConfig().get("Diapers"))) return null;

        NannyInventoryManager inv = engine.getInventoryManager();
        if (inv == null) return null;
        if (inv.countAvailable(data, NannyInventoryManager::isWashableSoiled) <= 0) return null;

        Location nannyLoc = nanny.getLocation();
        if (nannyLoc == null || nannyLoc.getWorld() == null) return null;
        if (!nannyLoc.getWorld().equals(little.getWorld())) return null;
        double homeR = data.getHomeRadius();
        if (nannyLoc.distanceSquared(little.getLocation()) > homeR * homeR) return null;

        Location washer = engine.findNearestWasher(nannyLoc, homeR,
                f -> isLoadable(f) && com.storynook.nanny.Protection.mayUse(data, little, f.getBlock()));
        if (washer == null) return null;
        if (washer.distanceSquared(little.getLocation()) > homeR * homeR) return null;

        return new Candidate(35, little, washer, "laundry_load");
    }

    @Override
    public Result act(NannyEntity nanny, NannyData data, Player little) {
        NannyInventoryManager inv = engine.getInventoryManager();
        if (inv == null) return Result.FAIL_RETRY;
        if (inv.countAvailable(data, NannyInventoryManager::isWashableSoiled) <= 0) return Result.DONE;

        Location nannyLoc = nanny.getLocation();
        if (nannyLoc == null || !nannyLoc.getWorld().equals(little.getWorld())) return Result.FAIL_RETRY;
        double homeR = data.getHomeRadius();

        Location washer = engine.findNearestWasher(nannyLoc, homeR,
                f -> isLoadable(f) && com.storynook.nanny.Protection.mayUse(data, little, f.getBlock()));
        if (washer == null) return Result.FAIL_RETRY;

        if (washer.distanceSquared(nannyLoc) > 4.0) {
            NannyNavigator nav = engine.getManager().getNavigator(data.getNannyUUID());
            if (nav == null) return Result.FAIL_RETRY;
            if (!nav.isNavigatingToward(washer, 4.0)) nav.navigateTo(washer);
            return Result.CONTINUE;
        }

        if (!(washer.getBlock().getState() instanceof Furnace furnace)) return Result.FAIL_GIVEUP;
        FurnaceInventory fi = furnace.getInventory();
        if (!isEmpty(fi.getSmelting())) return Result.DONE; // someone else loaded it

        boolean needsCoal = furnace.getBurnTime() <= 0 && isEmpty(fi.getFuel());
        if (needsCoal && inv.countAvailable(data, LaundryLoadTask::isCoal) <= 0) {
            return Result.FAIL_GIVEUP; // don't strand a soiled item in a cold washer
        }

        ItemStack soiled = inv.takeOne(data, NannyInventoryManager::isWashableSoiled);
        if (soiled == null) return Result.DONE;

        if (needsCoal) {
            ItemStack coal = inv.takeOne(data, LaundryLoadTask::isCoal);
            if (coal == null) { // lost the race for coal — put the soiled item back
                inv.storeOrDrop(data, soiled, null);
                return Result.FAIL_GIVEUP;
            }
            fi.setFuel(coal);
        }
        fi.setSmelting(soiled);
        furnace.update();

        NannyEventLog log = engine.getManager().getEventLog(data.getNannyUUID());
        if (log != null) {
            String cmdStr = "?";
            if (soiled.hasItemMeta() && soiled.getItemMeta() != null && soiled.getItemMeta().hasCustomModelData()) {
                cmdStr = String.valueOf(soiled.getItemMeta().getCustomModelData());
            }
            log.log(NannyEventLog.NannyEventType.LAUNDRY_STARTED, little.getUniqueId(), "cmd=" + cmdStr);
        }

        if (data.isAwayFollowing()) {
            NannyNavigator nav = engine.getManager().getNavigator(data.getNannyUUID());
            if (nav != null) nav.setFollowTarget(little);
        }
        return Result.DONE; // one item per pass
    }
}
