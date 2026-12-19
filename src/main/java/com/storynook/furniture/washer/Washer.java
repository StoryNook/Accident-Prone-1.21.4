package com.storynook.furniture.washer;

import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Interaction;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

/**
 * One placed washing machine: the barrier cell {@code (x, y, z)}, the yaw it was placed with (the
 * direction the placer looked; its front faces back at them), the display entity and the owner (null
 * for a converted old washer, whose placer was never recorded).
 */
public record Washer(
        UUID id,
        String worldName,
        int x, int y, int z,
        float yaw,
        UUID displayUuid,
        UUID interactionUuid,
        UUID ownerUuid
) {

    public World world() {
        return Bukkit.getWorld(worldName);
    }

    public Washer withDisplay(UUID newDisplay) {
        return new Washer(id, worldName, x, y, z, yaw, newDisplay, interactionUuid, ownerUuid);
    }

    public void writeToPdc(Interaction interaction, WasherPdcKeys keys) {
        PersistentDataContainer pdc = interaction.getPersistentDataContainer();
        pdc.set(keys.id, PersistentDataType.STRING, id.toString());
        pdc.set(keys.yaw, PersistentDataType.FLOAT, yaw);
        pdc.set(keys.anchorX, PersistentDataType.INTEGER, x);
        pdc.set(keys.anchorY, PersistentDataType.INTEGER, y);
        pdc.set(keys.anchorZ, PersistentDataType.INTEGER, z);
        if (displayUuid != null) pdc.set(keys.displayUuid, PersistentDataType.STRING, displayUuid.toString());
        if (ownerUuid != null) pdc.set(keys.ownerUuid, PersistentDataType.STRING, ownerUuid.toString());
    }

    /** Null when the entity carries no (readable) washer data. */
    public static Washer fromPdc(Interaction interaction, WasherPdcKeys keys) {
        PersistentDataContainer pdc = interaction.getPersistentDataContainer();
        if (!pdc.has(keys.id, PersistentDataType.STRING)) return null;
        try {
            UUID id = UUID.fromString(pdc.get(keys.id, PersistentDataType.STRING));
            float yaw = pdc.getOrDefault(keys.yaw, PersistentDataType.FLOAT, 0f);
            int ax = pdc.getOrDefault(keys.anchorX, PersistentDataType.INTEGER, 0);
            int ay = pdc.getOrDefault(keys.anchorY, PersistentDataType.INTEGER, 0);
            int az = pdc.getOrDefault(keys.anchorZ, PersistentDataType.INTEGER, 0);
            String disp = pdc.get(keys.displayUuid, PersistentDataType.STRING);
            String own = pdc.get(keys.ownerUuid, PersistentDataType.STRING);
            return new Washer(id, interaction.getWorld().getName(), ax, ay, az, yaw,
                    disp == null ? null : UUID.fromString(disp), interaction.getUniqueId(),
                    own == null ? null : UUID.fromString(own));
        } catch (RuntimeException e) {
            return null;
        }
    }
}
