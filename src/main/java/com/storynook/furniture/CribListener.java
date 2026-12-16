package com.storynook.furniture;

import java.util.UUID;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Display;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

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

        Block bedHead = origin;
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

        UUID cribId = UUID.randomUUID();

        // Display entity sits at the BED CENTRE (midpoint of head + foot cells)
        // so the model wraps both cells. The Transformation then adds a small
        // world-space right-shift to compensate for the model's asymmetric
        // Z centre. Interaction sits at displayLoc + that same shift so the
        // hitbox tracks the visible crib's centre of mass.
        BlockFace footFace = yawToFace(yaw);
        double placeYawRad = Math.toRadians(yaw);
        float visualShiftX = (float) (-0.6 * Math.cos(placeYawRad));
        float visualShiftZ = (float) (-0.6 * Math.sin(placeYawRad));
        Location displayLoc = new Location(origin.getWorld(),
            origin.getX() + 0.5 + footFace.getModX() * 0.5,
            origin.getY(),
            origin.getZ() + 0.5 + footFace.getModZ() * 0.5);
        // Hitbox stays at the CLICKED head-cell centre (the "spot the player
        // placed it down" — to their left, since the visible model expands
        // to the right via visualShift). 1 block wide and pushed below floor
        // level so it doesn't intercept right-clicks when placing a bed.
        Location interactionLoc = new Location(origin.getWorld(),
            origin.getX() + 0.5,
            origin.getY() - 0.3,
            origin.getZ() + 0.5);

        ItemDisplay display = origin.getWorld().spawn(displayLoc, ItemDisplay.class, d -> {
            ItemStack visual = inHand.clone();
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
            clicked.getX(), clicked.getY(), clicked.getZ(),
            bedHead.getX(), bedHead.getY(), bedHead.getZ(),
            display.getUniqueId(),
            interaction.getUniqueId(),
            player.getUniqueId()
        );
        crib.writeToPdc(interaction, keys);
        registry.register(crib);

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
