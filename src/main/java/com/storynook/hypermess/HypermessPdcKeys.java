package com.storynook.hypermess;

import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/**
 * Persistent-Data-Container keys used to tag the seat ArmorStand and the
 * two BlockDisplay entities that compose a hypermess visual. Mirrors the
 * ChangingTablePdcKeys / CribPdcKeys pattern: one Plugin-scoped instance
 * held by HypermessManager, passed into Seat for tagging on spawn and
 * Listener for tag-checks on damage / interact / dismount.
 */
public final class HypermessPdcKeys {
    public final NamespacedKey ownerUuid;
    public final NamespacedKey role;
    public static final PersistentDataType<String, String> STRING = PersistentDataType.STRING;

    public static final String ROLE_SEAT = "seat";
    public static final String ROLE_WAISTBAND = "waistband";
    public static final String ROLE_SAG = "sag";

    public HypermessPdcKeys(Plugin plugin) {
        this.ownerUuid = new NamespacedKey(plugin, "hypermess_owner_uuid");
        this.role = new NamespacedKey(plugin, "hypermess_role");
    }
}
