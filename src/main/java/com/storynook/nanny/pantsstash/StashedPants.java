package com.storynook.nanny.pantsstash;

import java.util.UUID;
import org.bukkit.inventory.ItemStack;

/**
 * One stashed leggings item, recorded when the Nanny removes it for a carry.
 * Session-only — held in {@link PantsStashService}'s map.
 *
 * @param original       what was removed (preserved verbatim; never deleted)
 * @param nannyUUID      which Nanny did the removing (for cascade target lookup)
 * @param reason         PANTS_BLOCK = normal pants; MERCY_BREAK = binding diaper
 * @param stashedAtMillis epoch ms when stashed (for staleness detection)
 */
public record StashedPants(
        ItemStack original,
        UUID nannyUUID,
        Reason reason,
        long stashedAtMillis) {

    public enum Reason { PANTS_BLOCK, MERCY_BREAK }
}
