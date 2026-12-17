package com.storynook.nanny.mining;

import com.storynook.Plugin;
import com.storynook.debug.TestEvents;
import com.storynook.nanny.NannyChatEngine;
import com.storynook.nanny.NannyData;
import com.storynook.nanny.NannyEntity;
import com.storynook.nanny.NannyManager;
import com.storynook.nanny.house.HouseWork;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;

/**
 * Helps while the owner or a little is mining, the way another player would:
 * when an ore block is broken she remembers the rest of that vein so the mining
 * task can dig it out, she puts a torch down where it is dark, and she calls out
 * a creeper or other danger. Also answers the three bag requests in chat
 * (what she carries, hand it over, carry this for me).
 *
 * <p>One instance per server. All state is per Nanny and is only touched on the
 * main thread. The choosing of what is an ore, a vein, a good enough pickaxe
 * or a danger lives in {@link MiningPolicy}; this class only does the Bukkit side.
 */
public final class MineHelp implements Listener {

    /** Longest queue of vein blocks kept per Nanny. */
    private static final int MAX_QUEUE = 12;
    /** How far from the broken block she must be to take the job. */
    private static final double JOIN_RADIUS = 24.0;

    /**
     * Digging out the rest of a vein is finished and tested but held back for a later
     * release (with the farm building). While this is false she never breaks a block.
     */
    public static final boolean VEIN_DIGGING = false;
    private static final long TORCH_GAP_MS = 6_000L;
    private static final long DANGER_GAP_MS = 4_000L;
    private static final long REMARK_GAP_MS = 5L * 60_000L;

    /** One block of a vein waiting to be dug out, and the player she is helping. */
    public record Queued(String world, int x, int y, int z, String ore, UUID player) {}

    private final Plugin plugin;
    private final NannyManager manager;
    private final HouseWork houseWork;

    private final Map<UUID, ConcurrentLinkedDeque<Queued>> queues = new ConcurrentHashMap<>();
    private final Map<UUID, Location> lastTorch = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastTorchMs = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastDangerMs = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastNoPickMs = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastBagFullMs = new ConcurrentHashMap<>();
    // Ore spotting
    private final Map<UUID, Long> lastSpotScanMs = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastSpotSaidMs = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, Long>> lastSpotKindMs = new ConcurrentHashMap<>();
    private final Map<UUID, java.util.ArrayDeque<OreSpotter.Told>> spotTold = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> spotCount = new ConcurrentHashMap<>();
    /** Ticks between looks around for ore, per Nanny. */
    private static final long SPOT_SCAN_GAP_MS = 4_000L;

    /** True while the mining task fires its own break event, so this class ignores it. */
    private boolean firing = false;

    public MineHelp(Plugin plugin, NannyManager manager, HouseWork houseWork) {
        this.plugin = plugin;
        this.manager = manager;
        this.houseWork = houseWork;
    }

    /** Forget everything about a Nanny (she was despawned or removed). */
    public void forget(UUID nannyId) {
        queues.remove(nannyId);
        lastTorch.remove(nannyId);
        lastTorchMs.remove(nannyId);
        lastDangerMs.remove(nannyId);
        lastNoPickMs.remove(nannyId);
        lastBagFullMs.remove(nannyId);
        lastSpotScanMs.remove(nannyId);
        lastSpotSaidMs.remove(nannyId);
        lastSpotKindMs.remove(nannyId);
        spotTold.remove(nannyId);
        spotCount.remove(nannyId);
    }

    /** Set by the mining task around the break event it fires for protection plugins. */
    public void setFiring(boolean value) {
        this.firing = value;
    }

    // ------------------------------------------------------------------
    // Queue
    // ------------------------------------------------------------------

    /** The next block to dig, or null. Not removed until {@link #done}. */
    public Queued next(UUID nannyId) {
        ConcurrentLinkedDeque<Queued> q = queues.get(nannyId);
        return q == null ? null : q.peekFirst();
    }

    public void done(UUID nannyId, Queued item) {
        ConcurrentLinkedDeque<Queued> q = queues.get(nannyId);
        if (q != null && item != null) q.remove(item);
    }

    public void clear(UUID nannyId) {
        queues.remove(nannyId);
    }

    /** True at most once per 5 minutes per Nanny: lets her say the "no pickaxe" line. */
    public boolean mayRemarkNoPick(UUID nannyId, long now) {
        return gate(lastNoPickMs, nannyId, now);
    }

    /** True at most once per 5 minutes per Nanny: lets her say the "bag is full" line. */
    public boolean mayRemarkBagFull(UUID nannyId, long now) {
        return gate(lastBagFullMs, nannyId, now);
    }

    private static boolean gate(Map<UUID, Long> map, UUID id, long now) {
        Long last = map.get(id);
        if (last != null && now - last < REMARK_GAP_MS) return false;
        map.put(id, now);
        return true;
    }

    // ------------------------------------------------------------------
    // Pickaxes
    // ------------------------------------------------------------------

    public static boolean isPickaxe(ItemStack stack) {
        return stack != null && stack.getType().name().endsWith("_PICKAXE");
    }

    /** True when she carries any pickaxe at all. */
    public boolean hasAnyPickaxe(NannyData data) {
        for (ItemStack s : data.getPersonalInventory()) if (isPickaxe(s)) return true;
        for (ItemStack s : data.getWorkBag()) if (isPickaxe(s)) return true;
        return false;
    }

    /**
     * The pickaxe she would use for this ore (the cheapest one that can mine it),
     * as the real stack in her inventory or bag. Not removed. Null when none can.
     */
    public ItemStack pickFor(NannyData data, String ore) {
        if (data == null) return null;
        List<String> names = new ArrayList<>();
        for (ItemStack s : data.getPersonalInventory()) if (isPickaxe(s)) names.add(s.getType().name());
        for (ItemStack s : data.getWorkBag()) if (isPickaxe(s)) names.add(s.getType().name());
        String best = MiningPolicy.bestPick(names, ore);
        if (best == null) return null;
        for (ItemStack s : data.getPersonalInventory()) {
            if (isPickaxe(s) && s.getType().name().equals(best)) return s;
        }
        for (ItemStack s : data.getWorkBag()) {
            if (isPickaxe(s) && s.getType().name().equals(best)) return s;
        }
        return null;
    }

    /** Remove exactly this stack (by identity) from her inventory or bag. */
    public void removeStack(NannyData data, ItemStack stack) {
        ItemStack[] inv = data.getPersonalInventory();
        for (int i = 0; i < inv.length; i++) if (inv[i] == stack) { inv[i] = null; data.markDirty(); return; }
        ItemStack[] bag = data.getWorkBag();
        for (int i = 0; i < bag.length; i++) if (bag[i] == stack) { bag[i] = null; data.markDirty(); return; }
    }

    // ------------------------------------------------------------------
    // Listener: remember the rest of a vein
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (com.storynook.nanny.Protection.asking()) return;
        if (!VEIN_DIGGING) return;
        if (firing) return;
        Player breaker = event.getPlayer();
        if (breaker == null) return;
        Block block = event.getBlock();
        String ore = block.getType().name();
        if (!MiningPolicy.isOre(ore)) return;

        List<UUID> nannyIds = manager.getLittleToNannies().get(breaker.getUniqueId());
        if (nannyIds == null || nannyIds.isEmpty()) return;
        World world = block.getWorld();
        double r2 = JOIN_RADIUS * JOIN_RADIUS;
        List<int[]> vein = null;
        for (UUID nannyId : new ArrayList<>(nannyIds)) {
            NannyEntity entity = manager.getActiveNannies().get(nannyId);
            if (entity == null) continue;
            NannyData data = entity.getData();
            if (data == null || !data.isMiningHelp()) continue;
            Location here = entity.getLocation();
            if (here == null || here.getWorld() == null || !here.getWorld().equals(world)) continue;
            if (here.distanceSquared(block.getLocation()) > r2) continue;
            if (vein == null) {
                vein = MiningPolicy.vein(block.getX(), block.getY(), block.getZ(), ore,
                        (x, y, z) -> typeAt(world, x, y, z), MAX_QUEUE);
            }
            ConcurrentLinkedDeque<Queued> q = new ConcurrentLinkedDeque<>();
            for (int[] p : vein) {
                if (q.size() >= MAX_QUEUE) break;
                q.add(new Queued(world.getName(), p[0], p[1], p[2], ore, breaker.getUniqueId()));
            }
            if (q.isEmpty()) queues.remove(nannyId);
            else queues.put(nannyId, q);
        }
    }

    /** The material name at a position, or null when its chunk is not loaded. */
    public static String typeAt(World world, int x, int y, int z) {
        if (world == null || !world.isChunkLoaded(x >> 4, z >> 4)) return null;
        return world.getBlockAt(x, y, z).getType().name();
    }

    // ------------------------------------------------------------------
    // Tick: torches and danger call-outs
    // ------------------------------------------------------------------

    public void tick(Collection<NannyEntity> active, long now) {
        if (active == null) return;
        for (NannyEntity entity : active) {
            try {
                tickOne(entity, now);
            } catch (RuntimeException e) {
                plugin.getLogger().warning("[MineHelp] tick failed: " + e);
            }
        }
    }

    private void tickOne(NannyEntity entity, long now) {
        if (entity == null) return;
        NannyData data = entity.getData();
        if (data == null || !data.isMiningHelp() || !data.isAwayFollowing()) return;
        Player owner = Bukkit.getPlayer(data.getOwnerUUID());
        if (owner == null || !owner.isOnline()) return;
        Location here = entity.getLocation();
        if (here == null || here.getWorld() == null) return;
        Location ownerLoc = owner.getLocation();
        if (!here.getWorld().equals(ownerLoc.getWorld())) return;
        if (here.distanceSquared(ownerLoc) > 16.0 * 16.0) return;
        UUID id = data.getNannyUUID();

        // Torch: where the owner stands it is dark and the last torch is far enough behind.
        Long torchAt = lastTorchMs.get(id);
        if (torchAt == null || now - torchAt >= TORCH_GAP_MS) {
            int light = ownerLoc.getBlock().getLightLevel();
            boolean hasTorch = hasTorch(data);
            Location prev = lastTorch.get(id);
            double dist = prev == null || prev.getWorld() == null || !prev.getWorld().equals(here.getWorld())
                    ? 1.0e9 : prev.distance(here);
            if (MiningPolicy.shouldPlaceTorch(light, dist, hasTorch)) {
                placeTorch(entity, data, owner, here, now);
            } else if (TestEvents.isEnabled() && light <= 7) {
                // Test aid: why no torch went down although it is dim.
                lastTorchMs.put(id, now);
                TestEvents.event("nanny_torch_skip", owner.getName(), "light", String.valueOf(light),
                        "dist", String.valueOf((int) Math.min(dist, 9999)), "hasTorch", String.valueOf(hasTorch));
            }
        }

        // Danger: a creeper or hostile close to the owner.
        Long dangerAt = lastDangerMs.get(id);
        if (dangerAt == null || now - dangerAt >= DANGER_GAP_MS) {
            lastDangerMs.put(id, now);
            MiningPolicy.Threat worst = MiningPolicy.Threat.NONE;
            for (Entity e : owner.getNearbyEntities(10, 6, 10)) {
                if (!(e instanceof LivingEntity)) continue;
                worst = MiningPolicy.worse(worst,
                        MiningPolicy.threat(e.getType().name(), e.getLocation().distance(ownerLoc)));
            }
            if (worst != MiningPolicy.Threat.NONE) {
                NannyChatEngine chat = manager.getChatEngine();
                String category = worst == MiningPolicy.Threat.CREEPER
                        ? "mining_danger_creeper" : "mining_danger_hostile";
                if (chat != null) {
                    chat.speakIfNearby(owner, category, "mining_danger", 15_000L, NannyChatEngine.PRI_CARE);
                }
                if (TestEvents.isEnabled()) {
                    TestEvents.event("nanny_danger", owner.getName(), "threat", worst.name());
                }
            }
        }

        spotOre(entity, data, owner, here, ownerLoc, now);
    }

    /**
     * Ore spotting: she points out ore that is in view near the player. Only exposed ore with a clear
     * line of sight from her or from the player counts; she never sees through stone.
     */
    private void spotOre(NannyEntity entity, NannyData data, Player owner, Location here, Location ownerLoc, long now) {
        UUID id = data.getNannyUUID();
        Long scanned = lastSpotScanMs.get(id);
        if (scanned != null && now - scanned < SPOT_SCAN_GAP_MS) return;
        lastSpotScanMs.put(id, now);
        Long said = lastSpotSaidMs.get(id);
        if (said != null && now - said < OreSpotter.GAP_ANY_MS) return;
        if (data.getOreMuted().containsAll(OrePreference.KINDS)) return;

        World world = ownerLoc.getWorld();
        int ox = ownerLoc.getBlockX(), oy = ownerLoc.getBlockY(), oz = ownerLoc.getBlockZ();
        java.util.ArrayDeque<OreSpotter.Told> told = spotTold.computeIfAbsent(id, k -> new java.util.ArrayDeque<>());
        Map<String, Long> kindAt = lastSpotKindMs.computeIfAbsent(id, k -> new ConcurrentHashMap<>());
        java.util.List<OreSpotter.Told> toldList = new java.util.ArrayList<>(told);
        java.util.List<Block> found = new java.util.ArrayList<>();
        int minY = world.getMinHeight(), maxY = world.getMaxHeight() - 1;
        for (int x = ox - OreSpotter.RADIUS; x <= ox + OreSpotter.RADIUS; x++) {
            for (int z = oz - OreSpotter.RADIUS; z <= oz + OreSpotter.RADIUS; z++) {
                if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
                for (int y = Math.max(minY, oy - OreSpotter.RADIUS_Y); y <= Math.min(maxY, oy + OreSpotter.RADIUS_Y); y++) {
                    Block b = world.getBlockAt(x, y, z);
                    String type = b.getType().name();
                    if (OreSpotter.value(type) <= 0) continue;
                    if (data.getOreMuted().contains(OreSpotter.kind(type))) continue;
                    if (b.getLocation().add(0.5, 0.5, 0.5).distance(ownerLoc) < OreSpotter.TOO_CLOSE) continue;
                    if (OreSpotter.alreadyTold(toldList, type, x, y, z)) continue;
                    Long kindSaid = kindAt.get(OreSpotter.kind(type));
                    if (kindSaid != null && now - kindSaid < OreSpotter.gapMs(type)) continue;
                    if (!exposed(b)) continue;
                    found.add(b);
                }
            }
        }
        if (found.isEmpty()) return;
        found.sort((a, b) -> {
            int v = Integer.compare(OreSpotter.value(b.getType().name()), OreSpotter.value(a.getType().name()));
            if (v != 0) return v;
            return Double.compare(a.getLocation().distanceSquared(ownerLoc), b.getLocation().distanceSquared(ownerLoc));
        });
        Location herEye = here.clone().add(0, 1.6, 0);
        Location ownerEye = owner.getEyeLocation();
        int checked = 0;
        for (Block b : found) {
            if (checked++ >= 6) break; // sight checks are the costly part
            if (!inSight(herEye, b) && !inSight(ownerEye, b)) continue;
            String type = b.getType().name();
            Location centre = b.getLocation().add(0.5, 0.5, 0.5);
            String where = OreSpotter.direction(ownerLoc.getYaw(), centre.getX() - ownerLoc.getX(),
                    centre.getY() - ownerEye.getY(), centre.getZ() - ownerLoc.getZ());
            int n = spotCount.merge(id, 1, Integer::sum);
            NannyChatEngine chat = manager.getChatEngine();
            if (chat != null) {
                // Written lines in her mood's voice (the chat engine keeps her from repeating recent ones).
                String category = OreSpotter.rare(type) ? "ore_spot_rare" : "ore_spot";
                String template = chat.writtenLine(category, owner, data);
                String line = OreSpotter.fill(template, type, where);
                if (line == null) line = OreSpotter.sentence(type, where, n);
                // Half the time, for the four ores that have them, one of the older excited lines instead.
                String legacy = OreSpotter.legacyCategory(type);
                if (legacy != null && n % 2 == 0) {
                    String old = chat.writtenLine(legacy, owner, data);
                    if (old != null) line = OreSpotter.withDirection(old, where);
                }
                chat.sayPlain(data, owner, line);
            }
            entity.faceLocation(centre);
            told.addLast(new OreSpotter.Told(OreSpotter.kind(type), b.getX(), b.getY(), b.getZ()));
            while (told.size() > OreSpotter.REMEMBERED) told.removeFirst();
            kindAt.put(OreSpotter.kind(type), now);
            lastSpotSaidMs.put(id, now);
            if (TestEvents.isEnabled()) {
                TestEvents.event("nanny_ore_spotted", owner.getName(), "ore", type,
                        "at", b.getX() + "," + b.getY() + "," + b.getZ());
            }
            return;
        }
    }

    /** True when at least one side of the block is open to view. */
    private static boolean exposed(Block b) {
        for (org.bukkit.block.BlockFace f : new org.bukkit.block.BlockFace[] {
                org.bukkit.block.BlockFace.UP, org.bukkit.block.BlockFace.DOWN, org.bukkit.block.BlockFace.NORTH,
                org.bukkit.block.BlockFace.SOUTH, org.bukkit.block.BlockFace.EAST, org.bukkit.block.BlockFace.WEST}) {
            if (!b.getRelative(f).getType().isOccluding()) return true;
        }
        return false;
    }

    /** True when nothing solid lies between the eye and the block. */
    private static boolean inSight(Location eye, Block target) {
        Location centre = target.getLocation().add(0.5, 0.5, 0.5);
        org.bukkit.util.Vector dir = centre.toVector().subtract(eye.toVector());
        double dist = dir.length();
        if (dist < 0.1) return true;
        org.bukkit.util.RayTraceResult hit = eye.getWorld().rayTraceBlocks(eye, dir.normalize(), dist + 0.5,
                org.bukkit.FluidCollisionMode.NEVER, true);
        return hit != null && hit.getHitBlock() != null && hit.getHitBlock().equals(target);
    }

    private void placeTorch(NannyEntity entity, NannyData data, Player owner, Location here, long now) {
        Block spot = here.getBlock();
        if (!spot.getType().isAir()) return;
        if (!spot.getRelative(org.bukkit.block.BlockFace.DOWN).getType().isSolid()) return;
        if (!com.storynook.nanny.Protection.mayPlace(data, owner, spot, Material.TORCH)) return;
        if (!takeTorch(data)) return;
        spot.setType(Material.TORCH);
        UUID id = data.getNannyUUID();
        lastTorch.put(id, spot.getLocation());
        lastTorchMs.put(id, now);
        if (TestEvents.isEnabled()) {
            TestEvents.event("nanny_torch", owner.getName(), "at",
                    spot.getX() + "," + spot.getY() + "," + spot.getZ());
        }
    }

    private static boolean hasTorch(NannyData data) {
        for (ItemStack s : data.getPersonalInventory()) if (s != null && s.getType() == Material.TORCH) return true;
        for (ItemStack s : data.getWorkBag()) if (s != null && s.getType() == Material.TORCH) return true;
        return false;
    }

    /** Takes one torch from her inventory first, then her bag (never from a chest). */
    private static boolean takeTorch(NannyData data) {
        if (takeOneFrom(data.getPersonalInventory())) { data.markDirty(); return true; }
        if (takeOneFrom(data.getWorkBag())) { data.markDirty(); return true; }
        return false;
    }

    private static boolean takeOneFrom(ItemStack[] slots) {
        for (int i = 0; i < slots.length; i++) {
            ItemStack s = slots[i];
            if (s == null || s.getType() != Material.TORCH) continue;
            if (s.getAmount() > 1) s.setAmount(s.getAmount() - 1);
            else slots[i] = null;
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Chat: what she carries
    // ------------------------------------------------------------------

    /** Carry out a bag request and return the sentence she says; never null. */
    public String handleBagRequest(NannyData data, Player speaker, BagRequestParser.Request req) {
        if (data == null || speaker == null || req == null) return "I'm not sure what you mean.";
        switch (req.kind()) {
            case LIST:
                return listSentence(houseWork.bagCounts(data));
            case GIVE_ALL: {
                if (!nearEnough(data, speaker)) return "Come a bit closer and I'll hand it over.";
                int moved = 0;
                for (String name : new ArrayList<>(houseWork.bagCounts(data).keySet())) {
                    Material m = Material.matchMaterial(name);
                    if (m != null) moved += giveMaterial(data, speaker, m);
                }
                return moved > 0 ? "Here you go." : "I'm not carrying anything.";
            }
            case GIVE: {
                if (!nearEnough(data, speaker)) return "Come a bit closer and I'll hand it over.";
                Material m = req.item() == null ? null : Material.matchMaterial(req.item());
                int moved = m == null ? 0 : giveSome(data, speaker, m, req.count());
                return moved > 0 ? "Here you go."
                        : "I'm not carrying any " + HouseWork.pretty(req.item()) + ".";
            }
            case TAKE:
                return takeSentence(data, speaker);
            default:
                return "I'm not sure what you mean.";
        }
    }

    /** "I'm carrying 34 raw iron, 12 coal and 3 diamond." */
    public static String listSentence(Map<String, Integer> counts) {
        if (counts == null || counts.isEmpty()) return "I'm not carrying anything.";
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            parts.add(String.format(Locale.ROOT, "%,d", e.getValue()) + " " + plural(HouseWork.pretty(e.getKey()), e.getValue()));
        }
        StringBuilder sb = new StringBuilder("I'm carrying ");
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) sb.append(i == parts.size() - 1 ? " and " : ", ");
            sb.append(parts.get(i));
        }
        return sb.append('.').toString();
    }

    /** "torch" -> "torches" for more than one of a tool or made thing; raw materials stay as they are ("12 coal"). */
    static String plural(String name, int count) {
        if (count == 1 || name == null || name.isEmpty()) return name;
        if (name.endsWith("torch")) return name + "es";
        if (name.endsWith("pickaxe") || name.endsWith("diamond") || name.endsWith("emerald")
                || name.endsWith("bucket") || name.endsWith("block") || name.endsWith("ingot")) return name + "s";
        return name;
    }

    /**
     * Plain things she may hand over from her own inventory when asked: nothing with custom model
     * data (the plugin's own items) and none of her care supplies, except empty bottles.
     */
    public static boolean mayHandOver(ItemStack stack) {
        if (stack == null || stack.getType() == Material.AIR) return false;
        ItemMeta meta = stack.getItemMeta();
        if (meta != null && meta.hasCustomModelData()) return false;
        if (stack.getType() == Material.GLASS_BOTTLE) return true;
        return !com.storynook.nanny.NannyInventoryManager.isUsableItem(stack);
    }

    /**
     * Hands over up to {@code count} of a material (0 = all she has): from her work bag first, then
     * from her own inventory. What does not fit is dropped at the player's feet.
     */
    private int giveSome(NannyData data, Player player, Material type, int count) {
        int want = count <= 0 ? Integer.MAX_VALUE : count;
        int moved = 0;
        for (int guard = 0; guard < 64 && moved < want; guard++) {
            ItemStack got = houseWork.takeFromBag(data, type, Math.min(type.getMaxStackSize(), want - moved));
            if (got == null) break;
            moved += got.getAmount();
            handTo(player, got);
        }
        ItemStack[] own = data.getPersonalInventory();
        for (int i = 0; i < own.length && moved < want; i++) {
            ItemStack s = own[i];
            if (s == null || s.getType() != type || !mayHandOver(s)) continue;
            int take = Math.min(s.getAmount(), want - moved);
            ItemStack out = s.clone();
            out.setAmount(take);
            if (take >= s.getAmount()) own[i] = null; else s.setAmount(s.getAmount() - take);
            moved += take;
            handTo(player, out);
            data.markDirty();
        }
        return moved;
    }

    /** She tosses it across, as a player would, so it is seen coming; it never just appears in the inventory. */
    private void handTo(Player player, ItemStack stack) {
        try {
            com.storynook.nanny.NannyEntity her = null;
            for (com.storynook.nanny.NannyEntity e : manager.getActiveNannies().values()) {
                Location at = e.getLocation();
                if (at != null && at.getWorld() == player.getWorld() && at.distanceSquared(player.getLocation()) <= TOSS_RANGE * TOSS_RANGE) {
                    her = e;
                    break;
                }
            }
            if (her != null) {
                Location from = her.getLocation().add(0, 1.3, 0);
                org.bukkit.util.Vector way = player.getLocation().add(0, 1.0, 0).toVector().subtract(from.toVector());
                double far = Math.max(0.5, way.length());
                org.bukkit.entity.Item item = from.getWorld().dropItem(from, stack);
                item.setPickupDelay(15);
                item.setVelocity(way.normalize().multiply(Math.min(0.45, 0.12 + far * 0.05)).setY(0.25));
                her.faceLocation(player.getLocation());
                return;
            }
        } catch (RuntimeException e) {
            // fall back to dropping it at their feet
        }
        player.getWorld().dropItemNaturally(player.getLocation(), stack);
    }

    /** She hands things over to a player this close; from further away she asks them to come nearer. */
    public static final double TOSS_RANGE = 8.0;

    private boolean nearEnough(NannyData data, Player player) {
        try {
            com.storynook.nanny.NannyEntity her = manager.getActiveNannies().get(data.getNannyUUID());
            Location at = her == null ? null : her.getLocation();
            return at != null && at.getWorld() == player.getWorld()
                    && at.distanceSquared(player.getLocation()) <= TOSS_RANGE * TOSS_RANGE;
        } catch (RuntimeException e) {
            return true;
        }
    }

    /** Moves all of one material from her bag to the player; what does not fit is dropped at their feet. */
    private int giveMaterial(NannyData data, Player player, Material type) {
        int moved = 0;
        for (int guard = 0; guard < 64; guard++) {
            ItemStack got = houseWork.takeFromBag(data, type, type.getMaxStackSize());
            if (got == null) break;
            moved += got.getAmount();
            handTo(player, got);
        }
        return moved;
    }

    private String takeSentence(NannyData data, Player player) {
        PlayerInventory inv = player.getInventory();
        ItemStack hand = inv.getItemInMainHand();
        if (hand == null || hand.getType() == Material.AIR || hand.getAmount() <= 0) {
            return "Hand me what? Put it in your hand and ask again.";
        }
        ItemMeta meta = hand.getItemMeta();
        if (meta != null && meta.hasCustomModelData()) return "I can only carry plain things.";
        int put = houseWork.addToBag(data, hand);
        if (put <= 0) return "My bag is full.";
        int rest = hand.getAmount() - put;
        if (rest <= 0) {
            inv.setItemInMainHand(null);
        } else {
            ItemStack left = hand.clone();
            left.setAmount(rest);
            inv.setItemInMainHand(left);
        }
        return "Got it, I'll carry that.";
    }
}
