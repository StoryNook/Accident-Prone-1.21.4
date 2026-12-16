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
 * Background task: retrieve a finished-laundry item from the result slot of a
 * nearby washer Furnace. Priority 60 — treated as a care task alongside
 * {@link ChangeTask}.
 *
 * <p>Only fires when the Diapers global flag is on, the nanny is within the
 * home radius, and a washer within that radius has a washed item in its result
 * slot. Mirrors {@link DepositSoiledTask} for navigation/follow conventions.
 */
public final class LaundryRetrieveTask implements NannyTask {

    private final Plugin plugin;
    private final NannyCareEngine engine;

    public LaundryRetrieveTask(Plugin plugin, NannyCareEngine engine) {
        this.plugin = plugin;
        this.engine = engine;
    }

    @Override
    public String id() {
        return "laundry_retrieve";
    }

    /** sqrt(4.0) — matches the {@code distSq > 4.0} adjacency check in act(). */
    @Override
    public double actionRangeBlocks() {
        return 2.0;
    }

    @Override
    public Candidate evaluate(NannyEntity nanny, NannyData data, Player little) {
        if (nanny == null || engine == null) return null;
        if (!Boolean.TRUE.equals(plugin.getGlobalConfig().get("Diapers"))) return null;

        Location nannyLoc = nanny.getLocation();
        if (nannyLoc == null || nannyLoc.getWorld() == null) return null;
        if (!nannyLoc.getWorld().equals(little.getWorld())) return null;
        double homeR = data.getHomeRadius();
        if (nannyLoc.distanceSquared(little.getLocation()) > homeR * homeR) return null;

        Location washer = engine.findNearestWasher(nannyLoc, homeR,
                f -> NannyInventoryManager.isWashedOutput(f.getInventory().getResult())
                        && com.storynook.nanny.Protection.mayUse(data, little, f.getBlock()));
        if (washer == null) return null;
        if (washer.distanceSquared(little.getLocation()) > homeR * homeR) return null;

        return new Candidate(60, little, washer, "laundry_retrieve");
    }

    @Override
    public Result act(NannyEntity nanny, NannyData data, Player little) {
        Location nannyLoc = nanny.getLocation();
        if (nannyLoc == null || !nannyLoc.getWorld().equals(little.getWorld())) return Result.FAIL_RETRY;
        double homeR = data.getHomeRadius();

        Location washer = engine.findNearestWasher(nannyLoc, homeR,
                f -> NannyInventoryManager.isWashedOutput(f.getInventory().getResult())
                        && com.storynook.nanny.Protection.mayUse(data, little, f.getBlock()));
        if (washer == null) return Result.DONE;

        if (washer.distanceSquared(nannyLoc) > 4.0) {
            NannyNavigator nav = engine.getManager().getNavigator(data.getNannyUUID());
            if (nav == null) return Result.FAIL_RETRY;
            if (!nav.isNavigatingToward(washer, 4.0)) nav.navigateTo(washer);
            return Result.CONTINUE;
        }

        if (!(washer.getBlock().getState() instanceof Furnace furnace)) return Result.FAIL_GIVEUP;
        FurnaceInventory fi = furnace.getInventory();
        ItemStack out = fi.getResult();
        if (!NannyInventoryManager.isWashedOutput(out)) return Result.DONE;

        fi.setResult(new ItemStack(Material.AIR));
        furnace.update();
        NannyInventoryManager inv = engine.getInventoryManager();
        if (inv != null) inv.storeOrDrop(data, out, nanny.getLocation());

        // Log the retrieval via the verified accessor path used by ChangeTask and the engine.
        NannyEventLog log = engine.getManager().getEventLog(data.getNannyUUID());
        if (log != null) {
            String cmdStr = "?";
            if (out.hasItemMeta() && out.getItemMeta() != null && out.getItemMeta().hasCustomModelData()) {
                cmdStr = String.valueOf(out.getItemMeta().getCustomModelData());
            }
            log.log(NannyEventLog.NannyEventType.LAUNDRY_RETRIEVED, little.getUniqueId(),
                    "cmd=" + cmdStr);
        }

        // Re-engage follow so the nanny returns to the little after retrieving laundry.
        if (data.isAwayFollowing()) {
            NannyNavigator nav = engine.getManager().getNavigator(data.getNannyUUID());
            if (nav != null) nav.setFollowTarget(little);
        }
        return Result.DONE;
    }
}
