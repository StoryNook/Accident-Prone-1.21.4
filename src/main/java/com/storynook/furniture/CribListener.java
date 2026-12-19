package com.storynook.furniture;

import java.util.UUID;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import com.storynook.Plugin;

public class CribListener implements Listener {

    private final Plugin plugin;
    private final CribRegistry registry;
    private final CribPdcKeys keys;

    public CribListener(Plugin plugin, CribRegistry registry, CribPdcKeys keys) {
        this.plugin = plugin;
        this.registry = registry;
        this.keys = keys;
    }

    @EventHandler
    public void onPlace(PlayerInteractEvent event) {
        if (com.storynook.nanny.Protection.asking()) return;
        // Kill-switch
        Object killSwitch = plugin.getGlobalConfig().get("Crib_New_System");
        if (killSwitch instanceof Boolean && !((Boolean) killSwitch)) return;

        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getClickedBlock() == null) return;
        if (event.getBlockFace() != BlockFace.UP) return;

        ItemStack inHand = event.getItem();
        if (inHand == null) return;
        if (inHand.getType() != Material.SLIME_BALL) return;
        ItemMeta meta = inHand.getItemMeta();
        if (meta == null || !meta.hasCustomModelData()) return;
        int cmd = meta.getCustomModelData();
        if (cmd < 627000 || cmd > 627009) return;

        Player player = event.getPlayer();
        Block clicked = event.getClickedBlock();
        Block origin = clicked.getRelative(BlockFace.UP);

        float yaw = CribPlacementService.snapYaw(player.getLocation().getYaw());
        int variant = cmd - 627000;

        Block bedFoot = origin.getRelative(yawToFace(yaw));

        boolean baseSolid = clicked.getType().isSolid()
            && !clicked.isLiquid()
            && clicked.getType() != Material.AIR;
        boolean footprintAllAir =
            (origin.getType() == Material.AIR || origin.getType().isAir())
            && (bedFoot.getType() == Material.AIR || bedFoot.getType().isAir());
        Location playerLoc = player.getLocation();
        boolean playerInFootprint = sameCell(playerLoc, origin) || sameCell(playerLoc, bedFoot);

        CribPlacementService.Result result = CribPlacementService.validate(baseSolid, footprintAllAir, playerInFootprint);
        if (result != CribPlacementService.Result.ACCEPT) {
            player.spigot().sendMessage(ChatMessageType.ACTION_BAR,
                new TextComponent(CribPlacementService.message(result)));
            event.setCancelled(true);
            return;
        }

        CribSpawner.spawn(origin, clicked, yaw, variant, inHand, player.getUniqueId(), registry, keys);

        if (player.getGameMode() != org.bukkit.GameMode.CREATIVE) {
            inHand.setAmount(inHand.getAmount() - 1);
        }
        event.setCancelled(true);
    }

    @EventHandler
    public void onLeftClickBlock(PlayerInteractEvent event) {
        if (com.storynook.nanny.Protection.asking()) return;
        Object killSwitch = plugin.getGlobalConfig().get("Crib_New_System");
        if (killSwitch instanceof Boolean && !((Boolean) killSwitch)) return;
        if (event.getAction() != Action.LEFT_CLICK_BLOCK) return;
        if (event.getHand() != EquipmentSlot.HAND) return;
        Block clicked = event.getClickedBlock();
        if (clicked == null) return;

        Crib crib = registry.findByFloorBlock(
            clicked.getWorld().getName(),
            clicked.getX(), clicked.getY(), clicked.getZ()
        );
        if (crib == null) return;

        event.setCancelled(true);
        attemptBreak(event.getPlayer(), crib, clicked.getWorld());
    }

    /** A left-click raycast that hits the crib's Interaction hitbox fires
     *  {@link EntityDamageByEntityEvent} (because Interaction is responsive)
     *  before any block-click event reaches {@link #onLeftClickBlock}. Treat
     *  attacking a tagged Interaction the same as punching the floor. */
    @EventHandler(priority = org.bukkit.event.EventPriority.HIGH, ignoreCancelled = true)
    public void onAttackInteraction(org.bukkit.event.entity.EntityDamageByEntityEvent event) {
        Object killSwitch = plugin.getGlobalConfig().get("Crib_New_System");
        if (killSwitch instanceof Boolean && !((Boolean) killSwitch)) return;
        if (!(event.getDamager() instanceof Player player)) return;
        if (!(event.getEntity() instanceof Interaction interaction)) return;
        if (!interaction.getScoreboardTags().contains(CribPdcKeys.SCOREBOARD_TAG)) return;

        Crib crib = Crib.fromPdc(interaction, keys);
        if (crib == null) { event.setCancelled(true); return; }

        event.setCancelled(true);
        attemptBreak(player, crib, interaction.getWorld());
    }

    /** Shared break path: "bed first" message when the bed is still present,
     *  otherwise despawn the paired entities, unregister, free any contained
     *  little, and drop the crib item. */
    private void attemptBreak(Player player, Crib crib, org.bukkit.World world) {
        if (crib.hasBed()) {
            player.spigot().sendMessage(net.md_5.bungee.api.ChatMessageType.ACTION_BAR,
                new net.md_5.bungee.api.chat.TextComponent("Remove the bed first."));
            return;
        }

        // Despawn paired entities
        org.bukkit.entity.Entity displayEntity = Bukkit.getEntity(crib.displayUuid());
        if (displayEntity != null) displayEntity.remove();
        org.bukkit.entity.Entity interactionEntity = Bukkit.getEntity(crib.interactionUuid());
        if (interactionEntity != null) interactionEntity.remove();

        registry.unregister(crib.id());

        // Defensive: if a little was contained, free them
        UUID containedLittle = registry.containedLittles().stream()
            .filter(uuid -> crib.id().equals(registry.cribIdForLittle(uuid)))
            .findFirst().orElse(null);
        if (containedLittle != null) {
            registry.releaseLittle(containedLittle);
            Player little = Bukkit.getPlayer(containedLittle);
            if (little != null) {
                var stats = plugin.getPlayerStats(little.getUniqueId());
                if (stats != null) stats.setContainedInCribId(null);
            }
        }

        // Drop the crib item
        ItemStack drop = makeCribItem(crib.woodVariant());
        Location dropLoc = new Location(world,
            crib.originX() + 0.5, crib.originY(), crib.originZ() + 0.5);
        world.dropItemNaturally(dropLoc, drop);
    }

    private ItemStack makeCribItem(int variant) {
        ItemStack stack = new ItemStack(Material.SLIME_BALL, 1);
        ItemMeta m = stack.getItemMeta();
        m.setCustomModelData(627000 + variant);
        m.setDisplayName("Crib");
        stack.setItemMeta(m);
        return stack;
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.NORMAL, ignoreCancelled = true)
    public void onBlockBreak(org.bukkit.event.block.BlockBreakEvent event) {
        if (com.storynook.nanny.Protection.asking()) return;
        Object killSwitch = plugin.getGlobalConfig().get("Crib_New_System");
        if (killSwitch instanceof Boolean && !((Boolean) killSwitch)) return;

        Block broken = event.getBlock();
        String worldName = broken.getWorld().getName();

        // Floor-block protection: cancel break if it's a tracked crib's floor
        Crib floorCrib = registry.findByFloorBlock(worldName, broken.getX(), broken.getY(), broken.getZ());
        if (floorCrib != null) {
            event.setCancelled(true);
            event.getPlayer().spigot().sendMessage(net.md_5.bungee.api.ChatMessageType.ACTION_BAR,
                new net.md_5.bungee.api.chat.TextComponent("Remove the crib first."));
            return;
        }

        // Bed protection: only if broken block is a Bed
        if (!(broken.getBlockData() instanceof org.bukkit.block.data.type.Bed)) return;

        Crib bedCrib = findCribByBedCell(worldName, broken.getX(), broken.getY(), broken.getZ());
        if (bedCrib == null) return;

        UUID containedLittle = findContainedLittleOf(bedCrib.id());
        if (containedLittle != null && containedLittle.equals(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
            event.getPlayer().spigot().sendMessage(net.md_5.bungee.api.ChatMessageType.ACTION_BAR,
                new net.md_5.bungee.api.chat.TextComponent("You can't break your own crib's bed."));
            return;
        }

        // Allowed; if a little was contained, free them
        if (containedLittle != null) {
            freeLittle(containedLittle);
        }
    }

    private Crib findCribByBedCell(String worldName, int x, int y, int z) {
        for (Crib c : new java.util.ArrayList<>(allRegisteredCribs())) {
            if (!c.worldName().equals(worldName)) continue;
            if ((c.bedHeadX() == x && c.bedHeadY() == y && c.bedHeadZ() == z)
             || (c.bedFootX() == x && c.bedFootY() == y && c.bedFootZ() == z)) {
                return c;
            }
        }
        return null;
    }

    private java.util.Collection<Crib> allRegisteredCribs() {
        java.util.List<Crib> all = new java.util.ArrayList<>();
        for (org.bukkit.World w : Bukkit.getWorlds()) {
            for (org.bukkit.Chunk ch : w.getLoadedChunks()) {
                all.addAll(registry.findByChunk(w.getName(), ch.getX(), ch.getZ()));
            }
        }
        return all;
    }

    private UUID findContainedLittleOf(UUID cribId) {
        for (UUID littleUuid : registry.containedLittles()) {
            if (cribId.equals(registry.cribIdForLittle(littleUuid))) return littleUuid;
        }
        return null;
    }

    private void freeLittle(UUID littleUuid) {
        registry.releaseLittle(littleUuid);
        Player little = Bukkit.getPlayer(littleUuid);
        if (little != null) {
            var stats = plugin.getPlayerStats(little.getUniqueId());
            if (stats != null) stats.setContainedInCribId(null);
        }
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplode(org.bukkit.event.entity.EntityExplodeEvent event) {
        Object killSwitch = plugin.getGlobalConfig().get("Crib_New_System");
        if (killSwitch instanceof Boolean && !((Boolean) killSwitch)) return;
        handleExplosionBlocks(event.blockList(), event.getEntity().getWorld().getName());
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplode(org.bukkit.event.block.BlockExplodeEvent event) {
        Object killSwitch = plugin.getGlobalConfig().get("Crib_New_System");
        if (killSwitch instanceof Boolean && !((Boolean) killSwitch)) return;
        handleExplosionBlocks(event.blockList(), event.getBlock().getWorld().getName());
    }

    private void handleExplosionBlocks(java.util.List<Block> blocks, String worldName) {
        java.util.Set<UUID> cribsToRemove = new java.util.HashSet<>();
        for (Block b : blocks) {
            Crib byFloor = registry.findByFloorBlock(worldName, b.getX(), b.getY(), b.getZ());
            if (byFloor != null) cribsToRemove.add(byFloor.id());
            Crib byBed = findCribByBedCell(worldName, b.getX(), b.getY(), b.getZ());
            if (byBed != null) cribsToRemove.add(byBed.id());
        }
        for (UUID cribId : cribsToRemove) {
            Crib c = registry.findById(cribId);
            if (c == null) continue;
            UUID little = findContainedLittleOf(cribId);
            if (little != null) freeLittle(little);
            org.bukkit.entity.Entity disp = Bukkit.getEntity(c.displayUuid());
            if (disp != null) disp.remove();
            org.bukkit.entity.Entity inter = Bukkit.getEntity(c.interactionUuid());
            if (inter != null) inter.remove();
            registry.unregister(cribId);
        }
    }

    @EventHandler
    public void onChunkLoad(org.bukkit.event.world.ChunkLoadEvent event) {
        Object killSwitch = plugin.getGlobalConfig().get("Crib_New_System");
        if (killSwitch instanceof Boolean && !((Boolean) killSwitch)) return;
        for (org.bukkit.entity.Entity entity : event.getChunk().getEntities()) {
            if (!(entity instanceof Interaction interaction)) continue;
            if (!interaction.getScoreboardTags().contains(CribPdcKeys.SCOREBOARD_TAG)) continue;
            Crib crib = Crib.fromPdc(interaction, keys);
            if (crib == null) {
                plugin.getLogger().warning("Removing orphan crib Interaction at " + interaction.getLocation());
                interaction.remove();
                continue;
            }
            if (Bukkit.getEntity(crib.displayUuid()) == null) {
                plugin.getLogger().warning("Crib " + crib.id() + " has missing display; removing Interaction.");
                interaction.remove();
                continue;
            }
            registry.register(crib);
        }
    }

    @EventHandler
    public void onChunkUnload(org.bukkit.event.world.ChunkUnloadEvent event) {
        Object killSwitch = plugin.getGlobalConfig().get("Crib_New_System");
        if (killSwitch instanceof Boolean && !((Boolean) killSwitch)) return;
        registry.unregisterChunk(
            event.getWorld().getName(),
            event.getChunk().getX(),
            event.getChunk().getZ()
        );
    }

    @EventHandler(priority = org.bukkit.event.EventPriority.MONITOR)
    public void onPlayerJoin(org.bukkit.event.player.PlayerJoinEvent event) {
        Object killSwitch = plugin.getGlobalConfig().get("Crib_New_System");
        if (killSwitch instanceof Boolean && !((Boolean) killSwitch)) return;
        Player player = event.getPlayer();
        var stats = plugin.getPlayerStats(player.getUniqueId());
        if (stats == null) return;
        UUID cribId = stats.getContainedInCribId();
        if (cribId == null) return;

        // Defer one tick so the player is fully spawned + chunks loaded.
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Crib crib = registry.findById(cribId);
            if (crib == null) {
                stats.setContainedInCribId(null);
                return;
            }
            if (!crib.hasBed()) {
                stats.setContainedInCribId(null);
                return;
            }
            registry.containLittle(player.getUniqueId(), cribId);
            Location target = crib.bedHeadLocation();
            if (target != null) player.teleport(target);
        }, 1L);
    }

    private static boolean sameCell(Location loc, Block block) {
        return loc.getBlockX() == block.getX()
            && loc.getBlockY() == block.getY()
            && loc.getBlockZ() == block.getZ();
    }

    private static BlockFace yawToFace(float yaw) {
        if (yaw == 0.0f)   return BlockFace.SOUTH;
        if (yaw == 90.0f)  return BlockFace.WEST;
        if (yaw == 180.0f) return BlockFace.NORTH;
        if (yaw == 270.0f) return BlockFace.EAST;
        return BlockFace.SOUTH;
    }
}
