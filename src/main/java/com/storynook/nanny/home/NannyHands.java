package com.storynook.nanny.home;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.Powerable;
import org.bukkit.plugin.Plugin;

/**
 * How the Nanny operates things with her hands: flipping a lever and pressing
 * a button. She only ever does what a player would do — a lever is set to a
 * state, a button is pressed and left to spring back on its own.
 */
public final class NannyHands {

    private NannyHands() {
        // Utility class - not instantiable.
    }

    /**
     * Set the lever to {@code on}. False when the block is not a lever, when
     * it is already in that state, or when its data is not powerable; true
     * when it was flipped (with physics, so the contraption moves).
     */
    public static boolean flipLever(Block lever, boolean on) {
        if (lever == null) return false;
        if (lever.getType() != Material.LEVER) return false;
        if (!(lever.getBlockData() instanceof Powerable data)) return false;
        if (data.isPowered() == on) return false;
        data.setPowered(on);
        lever.setBlockData(data, true);
        nudgeSupport(lever);
        return true;
    }

    /**
     * Press the button. False when the block is not a button, when it is
     * already powered, or when its data is not powerable; true when it was
     * pressed. The button springs back after a second (20 ticks), the way a
     * real one does.
     */
    public static boolean pressButton(Plugin plugin, Block button) {
        if (plugin == null || button == null) return false;
        String name = button.getType().name();
        if (name == null || !name.endsWith("_BUTTON")) return false;
        if (!(button.getBlockData() instanceof Powerable data)) return false;
        if (data.isPowered()) return false;
        data.setPowered(true);
        button.setBlockData(data, true);
        nudgeSupport(button);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (button.getType().name().endsWith("_BUTTON")
                    && button.getBlockData() instanceof Powerable back) {
                if (back.isPowered()) {
                    back.setPowered(false);
                    button.setBlockData(back, true);
                    nudgeSupport(button);
                }
            }
        }, 20L);
        return true;
    }

    /**
     * A lever or button powers the block it sits on, and things touching THAT block (a
     * piston right behind it, say) must be told. Changing the switch through the server
     * API only tells the switch's own neighbours, so the block it sits on is taken out
     * and put straight back, which makes the server tell that block's neighbours too.
     * Skipped when that block holds something (a chest, a furnace), so nothing is lost.
     */
    private static void nudgeSupport(Block sw) {
        try {
            org.bukkit.block.BlockFace toSupport;
            org.bukkit.block.data.BlockData bd = sw.getBlockData();
            if (!(bd instanceof org.bukkit.block.data.FaceAttachable fa)) return;
            switch (fa.getAttachedFace()) {
                case FLOOR -> toSupport = org.bukkit.block.BlockFace.DOWN;
                case CEILING -> toSupport = org.bukkit.block.BlockFace.UP;
                default -> {
                    if (!(bd instanceof org.bukkit.block.data.Directional dir)) return;
                    toSupport = dir.getFacing().getOppositeFace();
                }
            }
            Block support = sw.getRelative(toSupport);
            org.bukkit.block.BlockState before = support.getState();
            if (before instanceof org.bukkit.block.TileState) return;
            if (!support.getType().isSolid()) return;
            support.setType(Material.AIR, false);
            before.update(true, true);
        } catch (RuntimeException ignored) {
            // The switch itself is already changed; this is only the extra telling.
        }
    }

    /** True when the block is powerable and currently powered. */
    public static boolean isOn(Block block) {
        if (block == null) return false;
        if (!(block.getBlockData() instanceof Powerable data)) return false;
        return data.isPowered();
    }
}