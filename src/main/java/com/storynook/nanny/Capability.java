package com.storynook.nanny;

/**
 * Capability keys for the mood-tier action matrix. {@link NannyPolicy}
 * translates a {@code (NannyData, Capability)} pair into a yes/no decision
 * by consulting the Nanny's mood tier (or {@code customSettings} for the
 * CUSTOM tier).
 *
 * <p>Phase 5a wires the first four (potty reminders, armor lock, crib,
 * caregiver block). Phase 5b adds the Warden capabilities.
 */
public enum Capability {
    BASIC_CARE,
    POTTY_REMINDERS,
    ARMOR_LOCK,
    CRIB_PLACEMENT,
    BLOCK_CAREGIVERS,
    FORCE_FEED_LAXATIVE,
    /** A diuretic as a punishment: the bladder counterpart of the laxative (same moods by default). */
    FORCE_FEED_DIURETIC,
    BINDING_LEGGINGS,
    /** The second lock: pants locked on over the locked diaper (no changing, no toilet). */
    LOCKING_PANTS,
    LEASH_WARD,
    HYPNOSIS_USE,
    ROOM_LOCKDOWN,
    EVIL_CRAFTING,
    DIAPER_PUNISHMENT,
    TRAP_USE,
    /** The delayed change as a punishment (she waits extra before changing the little). */
    DELAYED_CHANGE
}
