package com.storynook.furniture.washer;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.BoundingBox;

import com.storynook.Plugin;

/**
 * World events for the new washer: placing it from the item, opening it, breaking it (left click,
 * block break, explosion) and re-registering washers as their chunks load. The wash itself runs in
 * {@link WasherManager}; building and taking down in {@link WasherSpawner}.
 */
public final class WasherListener implements Listener {

    private final Plugin plugin;
    private final WasherManager manager;
    private final WasherSpawner spawner;
    private final WasherPdcKeys keys;
    /** True while this class fires its own look-alike events for protection plugins, so it ignores them. */
    private boolean firingFake;

    public WasherListener(Plugin plugin, WasherManager manager, WasherSpawner spawner, WasherPdcKeys keys) {
        this.plugin = plugin;
        this.manager = manager;
        this.spawner = spawner;
        this.keys = keys;
    }

    private WasherRegistry registry() {
        return manager.registry();
    }

    // ------------------------------------------------------------------ placing

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onRightClickPlace(PlayerInteractEvent event) {
        if (firingFake || com.storynook.nanny.Protection.asking()) return;
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack item = event.getItem();
        if (!WasherItem.isWasherItem(item)) return;
        Block clicked = event.getClickedBlock();
        if (clicked == null) return;
        Player player = event.getPlayer();
        // A chest, door or the like keeps its own right click unless the player is sneaking.
        if (clicked.getType().isInteractable() && !player.isSneaking()) return;

        Block cell = WasherRules.isReplaceable(clicked.getType().name()) ? clicked : clicked.getRelative(event.getBlockFace());
        World world = cell.getWorld();
        boolean inHeight = cell.getY() >= world.getMinHeight() && cell.getY() < world.getMaxHeight();
        BoundingBox box = BoundingBox.of(cell);
        boolean entityInWay = !world.getNearbyEntities(box, e -> e instanceof LivingEntity).isEmpty();
        WasherRules.Placement verdict = WasherRules.placement(inHeight,
                WasherRules.isReplaceable(cell.getType().name()), entityInWay);
        if (verdict != WasherRules.Placement.OK) {
            event.setCancelled(true);
            return;   // silent, as the changing table
        }

        // Protection plugins get to say no, through the event they already listen to.
        firingFake = true;
        try {
            BlockPlaceEvent fake = new BlockPlaceEvent(cell, cell.getState(), clicked, item, player, true, EquipmentSlot.HAND);
            Bukkit.getPluginManager().callEvent(fake);
            if (fake.isCancelled() || !fake.canBuild()) {
                event.setCancelled(true);
                return;
            }
        } finally {
            firingFake = false;
        }

        float yaw = WasherRules.snapYaw(player.getLocation().getYaw());
        try {
            spawner.spawn(cell, yaw, player.getUniqueId(), null);
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("[Washer] Could not place a washer at " + world.getName() + " " + cell.getX()
                    + " " + cell.getY() + " " + cell.getZ() + ": " + ex);
            event.setCancelled(true);
            return;
        }
        if (player.getGameMode() != GameMode.CREATIVE) {
            if (item.getAmount() <= 1) player.getInventory().setItemInMainHand(null);
            else item.setAmount(item.getAmount() - 1);
        }
        world.playSound(cell.getLocation().add(0.5, 0.5, 0.5), Sound.BLOCK_STONE_PLACE, SoundCategory.BLOCKS, 1f, 0.8f);
        noteBlockChanged(cell);
        event.setCancelled(true);
    }

    // ------------------------------------------------------------------ opening

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractAtEntityEvent event) {
        if (firingFake || com.storynook.nanny.Protection.asking()) return;
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (!(event.getRightClicked() instanceof Interaction ix) || !isWasherEntity(ix)) return;
        Washer w = lookup(ix);
        event.setCancelled(true);
        if (w == null) return;
        Player player = event.getPlayer();
        Block cell = manager.blockOf(w);
        if (cell != null) {
            firingFake = true;
            try {
                PlayerInteractEvent fake = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK,
                        player.getInventory().getItemInMainHand(), cell, BlockFace.UP, EquipmentSlot.HAND);
                Bukkit.getPluginManager().callEvent(fake);
                if (fake.useInteractedBlock() == org.bukkit.event.Event.Result.DENY) return;
            } finally {
                firingFake = false;
            }
        }
        manager.open(player, w);
    }

    // ------------------------------------------------------------------ breaking

    /** Left click on the click box: the table's way too, since the box catches the click before the barrier does. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent event) {
        if (com.storynook.nanny.Protection.asking()) return;
        if (!(event.getDamager() instanceof Player player)) return;
        if (!(event.getEntity() instanceof Interaction ix) || !isWasherEntity(ix)) return;
        event.setCancelled(true);
        Washer w = lookup(ix);
        if (w == null) return;
        breakWithProtection(w, player);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLeftClickBarrier(PlayerInteractEvent event) {
        if (firingFake || com.storynook.nanny.Protection.asking()) return;
        if (event.getAction() != Action.LEFT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) return;
        Block clicked = event.getClickedBlock();
        if (clicked == null || clicked.getType() != Material.BARRIER) return;
        Washer w = registry().findByBlock(clicked.getWorld().getName(), clicked.getX(), clicked.getY(), clicked.getZ());
        if (w == null) return;
        event.setCancelled(true);
        breakWithProtection(w, event.getPlayer());
    }

    private void breakWithProtection(Washer w, Player player) {
        Block cell = manager.blockOf(w);
        if (cell == null) return;
        firingFake = true;
        try {
            BlockBreakEvent fake = new BlockBreakEvent(cell, player);
            Bukkit.getPluginManager().callEvent(fake);
            if (fake.isCancelled()) return;   // silent
        } finally {
            firingFake = false;
        }
        spawner.teardown(w);
        noteBlockChanged(cell);
    }

    /** A barrier broken any other way (creative break, a plugin): same teardown. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBarrierBreak(BlockBreakEvent event) {
        if (com.storynook.nanny.Protection.asking()) return;
        Block b = event.getBlock();
        if (b.getType() != Material.BARRIER) return;
        Washer w = registry().findByBlock(b.getWorld().getName(), b.getX(), b.getY(), b.getZ());
        if (w != null) spawner.teardown(w);
    }

    @EventHandler
    public void onEntityExplode(EntityExplodeEvent event) {
        for (Block b : event.blockList()) tearDownIfWasher(b);
    }

    @EventHandler
    public void onBlockExplode(BlockExplodeEvent event) {
        for (Block b : event.blockList()) tearDownIfWasher(b);
    }

    private void tearDownIfWasher(Block b) {
        if (b == null || b.getType() != Material.BARRIER) return;
        Washer w = registry().findByBlock(b.getWorld().getName(), b.getX(), b.getY(), b.getZ());
        if (w != null) spawner.teardown(w);
    }

    // ------------------------------------------------------------------ chunks

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        adopt(event.getEntities());
    }

    /** Register the washers among {@code entities} (a chunk's entities just loaded, or the enable-time scan). */
    public void adopt(Collection<? extends Entity> entities) {
        adopt(entities, true);
    }

    private void adopt(Collection<? extends Entity> entities, boolean checkDisplays) {
        for (Entity e : entities) {
            if (!(e instanceof Interaction ix) || !isWasherEntity(ix)) continue;
            Washer w = Washer.fromPdc(ix, keys);
            if (w == null) {
                plugin.getLogger().warning("[Washer] Orphan washer click box at " + ix.getLocation() + " (no readable data); left alone.");
                continue;
            }
            if (registry().findById(w.id()) != null) continue;
            World world = ix.getWorld();
            Block cell = world.getBlockAt(w.x(), w.y(), w.z());
            boolean blocksLoaded = world.isChunkLoaded(w.x() >> 4, w.z() >> 4);
            if (blocksLoaded && cell.getType() != Material.BARRIER) {
                if (WasherRules.isReplaceable(cell.getType().name())) {
                    // Something took the barrier away without a trace: put it back, nothing is lost.
                    cell.setType(Material.BARRIER, false);
                    plugin.getLogger().warning("[Washer] Washer " + w.id() + " had lost its barrier at " + world.getName()
                            + " " + w.x() + " " + w.y() + " " + w.z() + "; put it back.");
                } else {
                    plugin.getLogger().warning("[Washer] Washer " + w.id() + " at " + world.getName() + " " + w.x() + " "
                            + w.y() + " " + w.z() + " is now inside another block; taking it down and dropping its contents.");
                    manager.adoptLoaded(w);
                    spawner.teardown(w);
                    continue;
                }
            }
            // The model: if this chunk's entities hold no display with the saved id, make a new one.
            boolean hasDisplay = !checkDisplays;
            if (checkDisplays && w.displayUuid() != null) {
                for (Entity other : entities) {
                    if (other instanceof ItemDisplay && other.getUniqueId().equals(w.displayUuid())) {
                        spawner.refreshDisplay((ItemDisplay) other, w.yaw());
                        hasDisplay = true;
                        break;
                    }
                }
            }
            if (!hasDisplay) {
                UUID fresh = spawner.respawnDisplay(w);
                if (fresh != null) {
                    w = w.withDisplay(fresh);
                    w.writeToPdc(ix, keys);
                    plugin.getLogger().info("[Washer] Re-created the missing model of washer " + w.id() + ".");
                }
            }
            manager.adoptLoaded(w);
        }
    }

    @EventHandler
    public void onChunkUnload(ChunkUnloadEvent event) {
        manager.unloadChunk(event.getWorld().getName(), event.getChunk().getX(), event.getChunk().getZ());
    }

    // ------------------------------------------------------------------ helpers

    private static boolean isWasherEntity(Entity e) {
        return e.getScoreboardTags().contains(WasherPdcKeys.SCOREBOARD_TAG);
    }

    private Washer lookup(Interaction ix) {
        Washer w = Washer.fromPdc(ix, keys);
        if (w == null) return null;
        Washer known = registry().findById(w.id());
        if (known != null) return known;
        adopt(List.of(ix), false);
        return registry().findById(w.id());
    }

    /** Tell the Nannies' home maps that a washer appeared or vanished here. */
    public void noteBlockChanged(Block cell) {
        try {
            var nannies = plugin.getNannyManager();
            if (nannies != null && nannies.getHomeScanner() != null) {
                nannies.getHomeScanner().onBlockChanged(nannies.getAllNannies().values(), cell);
            }
        } catch (RuntimeException ignored) {
            // the Nanny map must never get in the way of a player's action
        }
    }
}
