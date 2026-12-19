package com.storynook.furniture.legacy;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Bed;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import com.storynook.Plugin;
import com.storynook.furniture.CribPdcKeys;
import com.storynook.furniture.CribPlacementService;
import com.storynook.furniture.CribRegistry;
import com.storynook.furniture.CribSpawner;

/**
 * Turns furniture placed by the old plugin (1.2.4) into the current kind, so a world brought
 * over from an old server keeps working. Runs once per chunk's entities as they load (and once
 * over the chunks that are already loaded when the plugin starts); never on a timer.
 *
 * <p>Only the crib needs this. The old diaper pail is the same armor stand ("Pail_" + id,
 * model 628000, data in plugins/Accident-Prone/DiaperPails/) that the current plugin still
 * uses, and the old plugin had no changing table or high chair at all (the 1.2.4 listener was
 * an empty class). The washer is left alone on purpose.
 *
 * <p>The decisions live in {@link LegacyCribRules}; this class only reads the world and acts.
 * Switch: {@code Furniture.Convert_Old_Furniture} (also off when {@code Crib_New_System} is off).
 */
public final class LegacyFurnitureConverter implements Listener {

    private static final String CRIB = "[Crib] ";

    private enum Outcome { NOT_OLD, CONVERTED, REMOVED_STALE, WAITING, BLOCKED, FAILED }

    private final Plugin plugin;
    private final CribRegistry registry;
    private final CribPdcKeys keys;
    /** Spots already reported as blocked, so each is logged once per run. */
    private final Set<String> reportedBlocked = new HashSet<>();

    public LegacyFurnitureConverter(Plugin plugin, CribRegistry registry, CribPdcKeys keys) {
        this.plugin = plugin;
        this.registry = registry;
        this.keys = keys;
    }

    private boolean enabled() {
        Object convert = plugin.getGlobalConfig().get("Convert_Old_Furniture");
        if (convert instanceof Boolean b && !b) return false;
        Object newSystem = plugin.getGlobalConfig().get("Crib_New_System");
        return !(newSystem instanceof Boolean b2 && !b2);
    }

    /** Cheap pre-filter: only stands named exactly "Crib" are looked at any further. */
    private static boolean looksOld(Entity e) {
        if (!(e instanceof ArmorStand as)) return false;
        String name = as.getCustomName();
        // Cheap first filter only; convert() checks the crib model on the head before touching it.
        return name == null ? !as.isVisible() : LegacyCribRules.OLD_NAME.equals(name);
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        if (!enabled()) return;
        List<ArmorStand> found = null;
        for (Entity e : event.getEntities()) {
            if (!looksOld(e)) continue;
            if (found == null) found = new ArrayList<>();
            found.add((ArmorStand) e);
        }
        if (found == null) return;
        // Not while the chunk's entities are still being handed over: do the changes one tick later.
        final List<ArmorStand> stands = found;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!enabled()) return;
            for (ArmorStand s : stands) convert(s);
        });
    }

    /** Enable-time pass over chunks that are already loaded. Logs one summary line. */
    public void scanLoadedChunks() {
        if (!enabled()) return;
        int chunks = 0, converted = 0, waiting = 0, blocked = 0;
        for (World w : Bukkit.getWorlds()) {
            for (Chunk ch : w.getLoadedChunks()) {
                chunks++;
                for (Entity e : ch.getEntities()) {
                    if (!looksOld(e)) continue;
                    switch (convert((ArmorStand) e)) {
                        case CONVERTED, REMOVED_STALE -> converted++;
                        case WAITING -> waiting++;
                        case BLOCKED, FAILED -> blocked++;
                        default -> { }
                    }
                }
            }
        }
        plugin.getLogger().info(CRIB + "Enable scan of " + chunks + " loaded chunks: converted " + converted
            + " old cribs, " + blocked + " left as they were (no room), " + waiting + " waiting for a player to move.");
    }

    private Outcome convert(ArmorStand stand) {
        if (!stand.isValid() || stand.isDead()) return Outcome.NOT_OLD;
        org.bukkit.inventory.EntityEquipment eq = stand.getEquipment();
        if (eq == null) return Outcome.NOT_OLD;
        ItemStack helmet = eq.getHelmet();
        boolean helmetIsSlime = helmet != null && helmet.getType() == Material.SLIME_BALL;
        Integer model = null;
        if (helmetIsSlime) {
            ItemMeta meta = helmet.getItemMeta();
            if (meta != null && meta.hasCustomModelData()) model = meta.getCustomModelData();
        }
        boolean others = isEmpty(eq.getChestplate()) && isEmpty(eq.getLeggings()) && isEmpty(eq.getBoots())
            && isEmpty(eq.getItemInMainHand()) && isEmpty(eq.getItemInOffHand());
        boolean newMarker = stand.getScoreboardTags().contains(CribPdcKeys.SCOREBOARD_TAG)
            || stand.getPersistentDataContainer().has(keys.id, org.bukkit.persistence.PersistentDataType.STRING);
        if (!LegacyCribRules.isOldCrib(stand.getCustomName(), !stand.isVisible(), helmetIsSlime, model, others, newMarker)) {
            return Outcome.NOT_OLD;
        }
        // Somebody sitting in/on it: not now, the next load will try again.
        if (!stand.getPassengers().isEmpty() || stand.isInsideVehicle()) return Outcome.WAITING;

        Location at = stand.getLocation();
        World world = at.getWorld();
        Block origin = world.getBlockAt(at.getBlockX(), (int) Math.floor(at.getY() + 0.01), at.getBlockZ());
        float yaw = LegacyCribRules.newYawFor(at.getYaw());
        Block foot = origin.getRelative(CribPlacementService.footDx(yaw), 0, CribPlacementService.footDz(yaw));
        Block floor = origin.getRelative(0, -1, 0);
        String where = world.getName() + " " + origin.getX() + " " + origin.getY() + " " + origin.getZ();

        boolean playerIn = false;
        for (Entity near : world.getNearbyEntities(origin.getLocation().add(0.5, 0.5, 0.5), 3.0, 3.0, 3.0,
                en -> en instanceof Player)) {
            Location pl = near.getLocation();
            if (sameCell(pl, origin) || sameCell(pl, foot)) { playerIn = true; break; }
        }
        boolean staleNew = registry.findByFloorBlock(world.getName(), floor.getX(), floor.getY(), floor.getZ()) != null
            || hasCurrentCribNear(stand);

        LegacyCribRules.Verdict v = LegacyCribRules.decide(
            floor.getType().isSolid() && !floor.isLiquid(), cellOf(origin), cellOf(foot), playerIn, staleNew);
        switch (v) {
            case WAIT_PLAYER:
                return Outcome.WAITING;
            case BLOCKED_NO_FLOOR:
            case BLOCKED_FOOTPRINT:
                if (reportedBlocked.add(where)) {
                    plugin.getLogger().info(CRIB + "Old crib at " + where + " left as it was: "
                        + (v == LegacyCribRules.Verdict.BLOCKED_NO_FLOOR ? "nothing solid under it." : "something is in the way."));
                }
                return Outcome.BLOCKED;
            case REMOVE_STALE_STAND:
                stand.remove();
                plugin.getLogger().info(CRIB + "Removed old crib stand at " + where + " (a current crib is already there).");
                return Outcome.REMOVED_STALE;
            default:
                break;
        }

        try {
            CribSpawner.spawn(origin, floor, yaw, LegacyCribRules.variantFor(model),
                CribSpawner.cribItem(model), new UUID(0L, 0L), registry, keys);
        } catch (RuntimeException ex) {
            plugin.getLogger().warning(CRIB + "Could not convert the old crib at " + where + ": " + ex);
            return Outcome.FAILED;
        }
        stand.remove(); // removing a stand drops nothing; its helmet was only the model
        plugin.getLogger().info(CRIB + "Converted old crib at " + where + " (facing " + (int) yaw + ").");
        return Outcome.CONVERTED;
    }

    /** A current crib's hitbox right at this stand's cell, from a half-finished earlier conversion. */
    private boolean hasCurrentCribNear(ArmorStand stand) {
        for (Entity e : stand.getNearbyEntities(0.6, 1.2, 0.6)) {
            if (e instanceof Interaction i && i.getScoreboardTags().contains(CribPdcKeys.SCOREBOARD_TAG)) return true;
        }
        return false;
    }

    private static LegacyCribRules.Cell cellOf(Block b) {
        if (b.getType().isAir()) return LegacyCribRules.Cell.AIR;
        if (b.getBlockData() instanceof Bed) return LegacyCribRules.Cell.BED;
        return LegacyCribRules.Cell.OTHER;
    }

    private static boolean isEmpty(ItemStack i) {
        return i == null || i.getType().isAir();
    }

    private static boolean sameCell(Location loc, Block b) {
        return loc.getBlockX() == b.getX() && loc.getBlockY() == b.getY() && loc.getBlockZ() == b.getZ();
    }
}
