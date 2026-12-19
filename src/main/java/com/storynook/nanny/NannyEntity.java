package com.storynook.nanny;

import org.bukkit.Location;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import com.storynook.Plugin;

import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.event.DespawnReason;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.trait.LookClose;
import net.citizensnpcs.trait.SkinTrait;

/**
 * Wraps a Citizens2 NPC for a single Nanny instance.
 *
 * <p>All Citizens2 API calls are guarded by {@code plugin.citizensEnabled}.
 * When Citizens2 is absent every method silently no-ops so the plugin
 * never crashes on servers that do not have Citizens2 installed.
 */
public class NannyEntity {

    private final NannyData data;
    private final Plugin plugin;
    /** Null when Citizens2 is absent or the NPC has not been created yet. */
    private NPC npc;
    /** True while she is lying down in a bed (Citizens' SleepTrait). */
    private volatile boolean lyingDown = false;

    // -------------------------------------------------------------------------
    // Constructor
    // -------------------------------------------------------------------------

    /**
     * Stores references. Does NOT spawn the NPC.
     *
     * @param data   persistent nanny data (provides name, skin, NPC id, etc.)
     * @param plugin plugin instance used for the citizensEnabled guard
     */
    public NannyEntity(NannyData data, Plugin plugin) {
        this.data = data;
        this.plugin = plugin;
    }

    // -------------------------------------------------------------------------
    // Public methods
    // -------------------------------------------------------------------------

    /**
     * Spawns the Citizens2 NPC at the given location.
     *
     * <p>If an NPC id is already stored in {@code data}, the existing NPC is
     * looked up and re-spawned. Otherwise a new NPC is created, the skin is
     * applied, the NPC is spawned, and the new id is stored back into
     * {@code data}.
     *
     * @param location the world location at which to spawn the NPC
     * @return {@code true} on success; {@code false} when Citizens2 is absent
     *         or an exception is thrown
     */
    public boolean spawn(Location location) {
        if (!plugin.citizensEnabled) {
            return false;
        }
        try {
            // Re-use an existing NPC if we already have an id for one.
            if (data.getCitizensNpcId() != -1) {
                NPC existing = CitizensAPI.getNPCRegistry().getById(data.getCitizensNpcId());
                if (existing != null) {
                    npc = existing;
                    enableLookClose(npc);
                    if (!npc.isSpawned()) {
                        npc.spawn(location);
                    }
                    return true;
                }
            }

            // Create a brand-new NPC.
            npc = CitizensAPI.getNPCRegistry().createNPC(EntityType.PLAYER, data.getName());

            // Apply skin if one has been set.
            if (SelfName.isPlayerName(data.getSkinUrl())) {
                applySkin(data.getSkinUrl());
            }

            enableLookClose(npc);
            npc.spawn(location);
            if (data.getCitizensNpcId() != npc.getId()) {
                data.setCitizensNpcId(npc.getId());
                data.markDirty();
            }
            return true;
        } catch (Exception e) {
            plugin.getLogger().warning(
                    "[NannyEntity] Failed to spawn NPC for nanny '"
                            + data.getName() + "': " + e.getMessage());
            return false;
        }
    }

    /**
     * Despawns the NPC with a PLUGIN reason and clears the local reference.
     * Silently no-ops when the NPC is absent or not currently spawned.
     */
    public void despawn() {
        if (npc != null && npc.isSpawned()) {
            try {
                org.bukkit.entity.Entity body = npc.getEntity();
                if (body != null) com.storynook.nanny.tasks.carry.HipSeat.removeByCarrier(body.getUniqueId());
            } catch (RuntimeException e) {
                // the carry seat has its own clean-up timer
            }
            npc.despawn(DespawnReason.PLUGIN);
            npc = null;
        }
    }

    /**
     * Removes the Citizens NPC for good (only used when the Nanny is deleted):
     * despawns it, looks it up by the saved id and destroys it. Never throws.
     */
    public void destroyNpc() {
        despawn();
        if (!plugin.citizensEnabled) return;
        try {
            int id = data.getCitizensNpcId();
            NPC target = npc;
            if (target == null && id != -1) {
                target = CitizensAPI.getNPCRegistry().getById(id);
            }
            if (target != null) target.destroy();
            npc = null;
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().warning("[NannyEntity] Failed to destroy NPC for nanny '"
                    + data.getName() + "': " + e);
        }
    }

    /**
     * Enables or disables follow mode for the NPC.
     *
     * @param follow {@code true} to make the NPC follow {@code little};
     *               {@code false} to cancel navigation
     * @param little   the player to follow (ignored when {@code follow} is false)
     */
    public void setFollowMode(boolean follow, Player little) {
        if (!plugin.citizensEnabled || npc == null || !npc.isSpawned()) {
            return;
        }
        if (follow && little != null) {
            npc.getNavigator().setTarget(little, false);
        } else if (!follow) {
            npc.getNavigator().cancelNavigation();
        }
    }

    /**
     * Updates the skin displayed by the NPC.
     *
     * @param skinName skin name (Mojang account name) or identifier to apply
     */
    public void updateSkin(String skinName) {
        if (!plugin.citizensEnabled || npc == null) {
            return;
        }
        applySkin(skinName);
    }

    /**
     * Updates the display name of the NPC.
     *
     * @param name new name to show above the NPC's head
     */
    public void updateName(String name) {
        if (!plugin.citizensEnabled || npc == null) {
            return;
        }
        npc.setName(name);
    }

    /**
     * Enables Citizens' built-in LookClose trait so the Nanny turns her head
     * toward nearby players. Range matches Citizens defaults.
     */
    private void enableLookClose(NPC npc) {
        try {
            LookClose lc = npc.getOrAddTrait(LookClose.class);
            lc.lookClose(true);
            lc.setRange(8);
        } catch (Throwable ignored) {
            // Trait API can vary across Citizens versions — best effort.
        }
    }

    /**
     * Toggle the LookClose trait at runtime. Disabled during a carry so the
     * Nanny doesn't crane her head up to stare at the little riding on her
     * shoulders (the mounted little is the nearest player, so LookClose would
     * otherwise lock onto them). Re-enabled when the carry ends.
     */
    public void setLookClose(boolean enabled) {
        if (plugin == null || !plugin.citizensEnabled || npc == null) return;
        try {
            LookClose lc = npc.getOrAddTrait(LookClose.class);
            lc.lookClose(enabled);
        } catch (Throwable ignored) {
            // Trait API varies across Citizens versions — best effort.
        }
    }

    /**
     * Snaps the NPC's head/body to face the given location. Used for polish
     * around care actions (e.g. face the little you just changed).
     */
    public void faceLocation(Location target) {
        if (!plugin.citizensEnabled || npc == null || !npc.isSpawned() || target == null) return;
        try {
            npc.faceLocation(target);
        } catch (Throwable ignored) {
            // No-op if Citizens API doesn't expose faceLocation in this build.
        }
    }

    /**
     * Lays the NPC down in the given bed using Citizens' SleepTrait.
     *
     * <p>Best effort: a Citizens build without the trait simply does nothing
     * and this returns {@code false}.
     *
     * @param bed the bed block to lie in
     * @return {@code true} when she is now lying down
     */
    /** The bed she is lying in, so it can be left free when she gets up. */
    private Location lyingIn;

    public boolean lieDown(Location bed) {
        if (!plugin.citizensEnabled || npc == null || !npc.isSpawned() || bed == null) {
            return false;
        }
        try {
            npc.getOrAddTrait(net.citizensnpcs.trait.SleepTrait.class).setSleeping(bed);
            lyingDown = true;
            lyingIn = bed.clone();
            return true;
        } catch (Throwable ignored) {
            // Trait API varies across Citizens versions — best effort.
            return false;
        }
    }

    /**
     * Wakes the NPC up (SleepTrait with a null location) when she was lying
     * down. Does nothing when she was not.
     */
    public void wakeUp() {
        if (!lyingDown) return;
        lyingDown = false;
        if (!plugin.citizensEnabled || npc == null || !npc.isSpawned()) {
            return;
        }
        try {
            npc.getOrAddTrait(net.citizensnpcs.trait.SleepTrait.class).setSleeping(null);
            // Her lying down marked the bed occupied; leave it free for whoever sleeps there next.
            final org.bukkit.Location was = lyingIn;
            lyingIn = null;
            if (was != null) {
                org.bukkit.Bukkit.getScheduler().runTaskLater(plugin,
                        () -> com.storynook.furniture.BedState.freeIfEmpty(was), 2L);
            }
        } catch (Throwable ignored) {
            // Trait API varies across Citizens versions — best effort.
        }
    }

    /**
     * Returns {@code true} while she is lying down in a bed.
     */
    public boolean isLyingDown() {
        return lyingDown;
    }

    /**
     * Teleports the NPC to the given location.
     *
     * @param location destination location
     */
    public void teleportTo(Location location) {
        if (!plugin.citizensEnabled || npc == null || !npc.isSpawned()) {
            return;
        }
        npc.teleport(location, TeleportCause.PLUGIN);
    }

    // -------------------------------------------------------------------------
    // Accessors
    // -------------------------------------------------------------------------

    /**
     * Returns {@code true} if the NPC exists and is currently spawned.
     */
    public boolean isSpawned() {
        return npc != null && npc.isSpawned();
    }

    /**
     * Returns the underlying Bukkit {@link org.bukkit.entity.Entity} for the
     * NPC, or {@code null} if the NPC does not exist or is not spawned.
     */
    public org.bukkit.entity.Entity getNpcEntity() {
        return (npc != null && npc.isSpawned()) ? npc.getEntity() : null;
    }

    /**
     * Returns the current world location of the spawned NPC, or {@code null}
     * if the NPC does not exist or is not spawned.
     */
    public Location getLocation() {
        if (npc == null || !npc.isSpawned()) return null;
        return npc.getEntity().getLocation();
    }

    /**
     * Returns the underlying Citizens2 {@link NPC}, or {@code null} if not yet
     * created. Used by {@link NannyNavigator} to access the Navigator API.
     */
    public NPC getNpc() {
        return npc;
    }

    /**
     * Returns the persistent data object for this nanny.
     */
    public NannyData getData() {
        return data;
    }

    /** A named skin from skins.yml when there is one; otherwise the skin of the player with that name. */
    private void applySkin(String skinName) {
        if (npc == null || skinName == null || skinName.isEmpty()) return;
        String[] named = com.storynook.debug.OfflineSkins.named(plugin, skinName);
        SkinTrait trait = npc.getOrAddTrait(SkinTrait.class);
        if (named != null) trait.setSkinPersistent(skinName, named[1], named[0]);
        else trait.setSkinName(skinName);
    }
}
