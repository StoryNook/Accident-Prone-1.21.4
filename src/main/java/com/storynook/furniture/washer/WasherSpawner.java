package com.storynook.furniture.washer;

import java.io.IOException;
import java.util.UUID;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Display.Billboard;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

/**
 * The single place a washer is built and taken down. Hand placement and the old-washer conversion both
 * call {@link #spawn}; every way of breaking one calls {@link #teardown}.
 */
public final class WasherSpawner {

    private final WasherManager manager;
    private final WasherPdcKeys keys;

    public WasherSpawner(WasherManager manager, WasherPdcKeys keys) {
        this.manager = manager;
        this.keys = keys;
    }

    public WasherPdcKeys keys() {
        return keys;
    }

    /**
     * Build a washer in {@code cell}: a barrier, the model display and the click box. {@code initial}
     * (nullable) is the content and timer to start with; it is written to disk before anything is
     * registered. If anything fails the cell is put back as it was and the exception is rethrown.
     */
    public Washer spawn(Block cell, float yaw, UUID owner, WasherData initial) {
        World world = cell.getWorld();
        BlockData before = cell.getBlockData();
        Entity display = null;
        Entity click = null;
        Washer made = null;
        try {
            cell.setType(Material.BARRIER, false);
            Location base = new Location(world, cell.getX() + 0.5, cell.getY(), cell.getZ() + 0.5);
            ItemDisplay disp = world.spawn(base, ItemDisplay.class, d -> configureDisplay(d, yaw));
            display = disp;
            Interaction ix = world.spawn(base, Interaction.class, i -> {
                i.setInteractionWidth(WasherRules.HITBOX_WIDTH);
                i.setInteractionHeight(WasherRules.HITBOX_HEIGHT);
                i.setResponsive(true);
                i.setPersistent(true);
                i.addScoreboardTag(WasherPdcKeys.SCOREBOARD_TAG);
            });
            click = ix;
            Washer w = new Washer(UUID.randomUUID(), world.getName(), cell.getX(), cell.getY(), cell.getZ(),
                    yaw, disp.getUniqueId(), ix.getUniqueId(), owner);
            w.writeToPdc(ix, keys);
            made = w;
            manager.adopt(w, initial);
            return w;
        } catch (RuntimeException | IOException e) {
            if (made != null) {
                manager.registry().unregister(made.id());
                manager.store().delete(made.id());
            }
            if (display != null) display.remove();
            if (click != null) click.remove();
            cell.setBlockData(before, false);
            if (e instanceof RuntimeException re) throw re;
            throw new IllegalStateException("could not save the washer: " + e.getMessage(), e);
        }
    }

    /** Spawn a fresh display for an existing washer (self-heal) and return its uuid. */
    public UUID respawnDisplay(Washer w) {
        World world = w.world();
        if (world == null) return null;
        Location base = new Location(world, w.x() + 0.5, w.y(), w.z() + 0.5);
        ItemDisplay disp = world.spawn(base, ItemDisplay.class, d -> configureDisplay(d, w.yaw()));
        return disp.getUniqueId();
    }

    /** Re-apply the model's turn and position to a display that already exists (a rule change reaches old washers). */
    public void refreshDisplay(ItemDisplay d, float yaw) {
        configureDisplay(d, yaw);
    }

    private static void configureDisplay(ItemDisplay d, float yaw) {
        d.setItemStack(WasherItem.displayStack());
        d.setBillboard(Billboard.FIXED);
        d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
        float[] t = WasherRules.displayTranslation(yaw);
        float s = WasherRules.DISPLAY_SCALE;
        d.setTransformation(new Transformation(
                new Vector3f(t[0], t[1], t[2]),
                new AxisAngle4f((float) Math.toRadians(WasherRules.displayRotationDegrees(yaw)), 0f, 1f, 0f),
                new Vector3f(s, s, s),
                new AxisAngle4f(0f, 0f, 1f, 0f)));
        d.setPersistent(true);
        d.addScoreboardTag(WasherPdcKeys.SCOREBOARD_TAG);
    }

    /**
     * Take a washer down: drop what is inside and the washer item once, remove its entities, clear the
     * barrier, delete its file and unregister it. Safe to call twice.
     */
    public void teardown(Washer w) {
        if (manager.registry().findById(w.id()) == null) return;
        manager.registry().unregister(w.id());
        manager.dropContentsAndForget(w);
        World world = w.world();
        if (world == null) return;
        Entity disp = org.bukkit.Bukkit.getEntity(w.displayUuid() == null ? new UUID(0, 0) : w.displayUuid());
        if (disp != null) disp.remove();
        Location mid = new Location(world, w.x() + 0.5, w.y() + 0.5, w.z() + 0.5);
        // Both entities stand at the cell's floor centre; a box this small cannot reach a washer above or beside.
        Location floor = new Location(world, w.x() + 0.5, w.y(), w.z() + 0.5);
        for (Entity e : world.getNearbyEntities(floor, 0.3, 0.3, 0.3)) {
            boolean tagged = e.getScoreboardTags().contains(WasherPdcKeys.SCOREBOARD_TAG);
            if (tagged && (e instanceof Interaction || e instanceof ItemDisplay)) e.remove();
        }
        Block b = world.getBlockAt(w.x(), w.y(), w.z());
        if (b.getType() == Material.BARRIER) b.setType(Material.AIR, false);
        world.dropItemNaturally(mid, WasherItem.dropStack());
    }
}
