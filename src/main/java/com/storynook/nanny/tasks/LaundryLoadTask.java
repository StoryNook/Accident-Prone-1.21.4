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
 * Background task: load one soiled cloth item into an idle washer and
 * top up coal if the washer is unlit. A washer is either a current one (barrier + display, run by
 * {@link com.storynook.furniture.washer.WasherManager}) or an old furnace washer that has not been
 * converted yet; both are handled here. Priority 35 (lowest of the at-home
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

    /** The nearest washer (current or old) that is idle and that she may use. */
    private Location findWasher(Location nannyLoc, double homeR, NannyData data, Player little) {
        com.storynook.furniture.washer.WasherManager wm = plugin.getWasherManager();
        return engine.findNearestWasherAny(nannyLoc, homeR,
                w -> wm != null && wm.isLoadable(w) && wm.blockOf(w) != null
                        && com.storynook.nanny.Protection.mayUse(data, little, wm.blockOf(w)),
                f -> isLoadable(f) && com.storynook.nanny.Protection.mayUse(data, little, f.getBlock()));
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
        double homeR = data.getHomeReach();
        if (nannyLoc.distanceSquared(little.getLocation()) > homeR * homeR) return null;

        Location washer = findWasher(nannyLoc, homeR, data, little);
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
        double homeR = data.getHomeReach();

        Location washer = findWasher(nannyLoc, homeR, data, little);
        if (washer == null) return Result.FAIL_RETRY;
        com.storynook.furniture.washer.Washer current = engine.washerAt(washer);

        if (washer.distanceSquared(nannyLoc) > 4.0) {
            NannyNavigator nav = engine.getManager().getNavigator(data.getNannyUUID());
            if (nav == null) return Result.FAIL_RETRY;
            if (current != null) {
                // A current washer is a barrier block: she stands on the spot beside it.
                Location spot = com.storynook.nanny.StandBeside.of(washer);
                if (!nav.isNavigatingToward(spot, 4.0)) {
                    if (spot != washer) nav.navigateToExact(spot);
                    else nav.navigateTo(washer);
                }
            } else if (!nav.isNavigatingToward(washer, 4.0)) {
                nav.navigateTo(washer);
            }
            return Result.CONTINUE;
        }

        Furnace furnace = null;
        FurnaceInventory fi = null;
        boolean needsCoal;
        if (current != null) {
            com.storynook.furniture.washer.WasherManager wm = plugin.getWasherManager();
            if (wm == null || !wm.isLoadable(current)) return Result.DONE; // someone else loaded it
            needsCoal = wm.needsFuel(current);
        } else {
            if (!(washer.getBlock().getState() instanceof Furnace f)) return Result.FAIL_GIVEUP;
            furnace = f;
            fi = furnace.getInventory();
            if (!isEmpty(fi.getSmelting())) return Result.DONE; // someone else loaded it
            needsCoal = furnace.getBurnTime() <= 0 && isEmpty(fi.getFuel());
        }
        if (needsCoal && inv.countAvailable(data, LaundryLoadTask::isCoal) <= 0) {
            return Result.FAIL_GIVEUP; // don't strand a soiled item in a cold washer
        }

        ItemStack soiled = inv.takeOne(data, NannyInventoryManager::isWashableSoiled);
        if (soiled == null) return Result.DONE;

        ItemStack coal = null;
        if (needsCoal) {
            coal = inv.takeOne(data, LaundryLoadTask::isCoal);
            if (coal == null) { // lost the race for coal — put the soiled item back
                inv.storeOrDrop(data, soiled, null);
                return Result.FAIL_GIVEUP;
            }
        }
        if (current != null) {
            if (!plugin.getWasherManager().load(current, soiled, coal)) {
                // Filled in the meantime: give both back.
                inv.storeOrDrop(data, soiled, null);
                if (coal != null) inv.storeOrDrop(data, coal, null);
                return Result.DONE;
            }
        } else {
            if (coal != null) fi.setFuel(coal);
            fi.setSmelting(soiled);
            furnace.update();
        }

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
