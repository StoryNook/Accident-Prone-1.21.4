package com.storynook.furniture.washer;

import org.bukkit.NamespacedKey;
import org.bukkit.plugin.Plugin;

/** PDC keys for washers (own keys, same style as the changing table's). */
public final class WasherPdcKeys {

    /** Tag on the washer's Interaction and ItemDisplay entities. */
    public static final String SCOREBOARD_TAG = "accidentprone.washer";

    public final NamespacedKey id;
    public final NamespacedKey yaw;
    public final NamespacedKey anchorX;
    public final NamespacedKey anchorY;
    public final NamespacedKey anchorZ;
    public final NamespacedKey displayUuid;
    public final NamespacedKey ownerUuid;

    public WasherPdcKeys(Plugin plugin) {
        this.id = new NamespacedKey(plugin, "washer_id");
        this.yaw = new NamespacedKey(plugin, "washer_yaw");
        this.anchorX = new NamespacedKey(plugin, "washer_anchor_x");
        this.anchorY = new NamespacedKey(plugin, "washer_anchor_y");
        this.anchorZ = new NamespacedKey(plugin, "washer_anchor_z");
        this.displayUuid = new NamespacedKey(plugin, "washer_display_uuid");
        this.ownerUuid = new NamespacedKey(plugin, "washer_owner_uuid");
    }
}
