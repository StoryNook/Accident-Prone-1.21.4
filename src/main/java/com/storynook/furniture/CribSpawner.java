package com.storynook.furniture;

import java.util.UUID;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

/**
 * The one place a new-system crib is built: the ItemDisplay (the visible model),
 * the Interaction (hitbox + saved data) and the registry entry. Placing a crib by
 * hand ({@link CribListener}) and converting an old armor-stand crib
 * ({@code LegacyFurnitureConverter}) both go through {@link #spawn}, so the result
 * is the same either way.
 */
public final class CribSpawner {

    private CribSpawner() {}

    /** The crib item (also what the model on the ItemDisplay is made from) for a model number 627000..627009. */
    public static ItemStack cribItem(int model) {
        ItemStack stack = new ItemStack(org.bukkit.Material.SLIME_BALL, 1);
        org.bukkit.inventory.meta.ItemMeta m = stack.getItemMeta();
        m.setCustomModelData(model);
        m.setDisplayName("Crib");
        stack.setItemMeta(m);
        return stack;
    }

    /**
     * Spawns a crib whose head cell is {@code origin} (the air cell above {@code floor}),
     * turned to {@code yaw} (one of 0/90/180/270, see {@link CribPlacementService#snapYaw}).
     * Registers it and returns it. Does not touch any block or inventory.
     */
    public static Crib spawn(Block origin, Block floor, float yaw, int variant, ItemStack visualItem,
                             UUID owner, CribRegistry registry, CribPdcKeys keys) {
        UUID cribId = UUID.randomUUID();

        // Display entity sits at the BED CENTRE (midpoint of head + foot cells)
        // so the model wraps both cells. The Transformation then adds a small
        // world-space right-shift to compensate for the model's asymmetric
        // Z centre. Interaction sits at displayLoc + that same shift so the
        // hitbox tracks the visible crib's centre of mass.
        int footDx = CribPlacementService.footDx(yaw);
        int footDz = CribPlacementService.footDz(yaw);
        double placeYawRad = Math.toRadians(yaw);
        float visualShiftX = (float) (-0.6 * Math.cos(placeYawRad));
        float visualShiftZ = (float) (-0.6 * Math.sin(placeYawRad));
        Location displayLoc = new Location(origin.getWorld(),
            origin.getX() + 0.5 + footDx * 0.5,
            origin.getY(),
            origin.getZ() + 0.5 + footDz * 0.5);
        // Hitbox stays at the CLICKED head-cell centre (the "spot the player
        // placed it down" — to their left, since the visible model expands
        // to the right via visualShift). 1 block wide and pushed below floor
        // level so it doesn't intercept right-clicks when placing a bed.
        Location interactionLoc = new Location(origin.getWorld(),
            origin.getX() + 0.5,
            origin.getY() - 0.3,
            origin.getZ() + 0.5);

        ItemDisplay display = origin.getWorld().spawn(displayLoc, ItemDisplay.class, d -> {
            ItemStack visual = visualItem.clone();
            visual.setAmount(1);
            d.setItemStack(visual);
            d.setBillboard(Display.Billboard.FIXED);
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            // Crib model native dimensions (from crib_oak.json elements):
            //   X: -0.5 to 17.5 model units = 1.125 blocks (longer = bed length axis)
            //   Y: 0 to 11      model units = 0.6875 blocks
            //   Z: -0.25 to 9   model units = 0.578 blocks  (shorter = bed width axis)
            //
            // ItemDisplay with NONE transform positions the model so that model
            // coordinate (8, 8, 8) renders at the entity origin (empirically
            // confirmed via the highchair tuning — see HighchairListener Y
            // translation note around line 184).
            //
            // Scale 2.1 -> exterior ~2.36 x 1.44 x 1.21 blocks; interior ~1.97 x
            // 0.93 blocks (fits a 2x1 vanilla bed). Uniform scale keeps proportions.
            //
            // Y translation +1.05 = (8/16) * 2.1 -- lifts the model up by 8 model
            // units (the offset from (8,8,8) down to Y=0) so the model bottom
            // (legs) sits on the floor of the air cell. Decrease to embed lower;
            // increase to float higher. Keep in sync with scale.
            //
            // Rotation (180 - yaw) — tuned empirically against the in-game
            // render. Matches the pattern used by ChangingTableListener for
            // the same long-axis-along-the-bed alignment.
            //
            // X/Z translation: 0.6-block shift in the placing player's RIGHT
            // direction (yaw-aware), to compensate for the model's geometric
            // Z-axis centre being offset from the rotation centre. Player's
            // right unit vector is (-cos(yaw), 0, -sin(yaw)) in Minecraft's
            // yaw convention (yaw=0 south, right = west). The interaction
            // hitbox above uses the same vector so the hitbox tracks the
            // visible crib.
            d.setTransformation(new Transformation(
                new Vector3f(visualShiftX, 1.05f, visualShiftZ),
                new AxisAngle4f((float) Math.toRadians(180f - yaw), 0, 1, 0),
                new Vector3f(2.1f, 2.1f, 2.1f),
                new AxisAngle4f(0, 0, 1, 0)
            ));
            d.setInvulnerable(true);
            d.setPersistent(true);
        });

        Interaction interaction = origin.getWorld().spawn(interactionLoc, Interaction.class, i -> {
            i.setInteractionWidth(1.0f);
            i.setInteractionHeight(0.5f);
            i.setResponsive(true);
            i.setInvulnerable(true);
            i.setPersistent(true);
        });

        Crib crib = new Crib(
            cribId,
            origin.getWorld().getName(),
            origin.getX(), origin.getY(), origin.getZ(),
            yaw, variant,
            floor.getX(), floor.getY(), floor.getZ(),
            origin.getX(), origin.getY(), origin.getZ(),
            display.getUniqueId(),
            interaction.getUniqueId(),
            owner
        );
        crib.writeToPdc(interaction, keys);
        registry.register(crib);
        return crib;
    }
}
