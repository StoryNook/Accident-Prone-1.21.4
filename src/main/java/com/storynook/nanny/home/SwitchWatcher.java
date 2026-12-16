package com.storynook.nanny.home;

import com.storynook.debug.TestEvents;
import com.storynook.nanny.NannyData;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.Openable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPistonEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Teaches the Nanny what each lever and button in her home does, by watching
 * what happens when a player uses one: which pistons move, whether honey is
 * involved (a trap), which doors open, and where a player would be held. She
 * never presses an unknown switch herself — this only records.
 *
 * <p>Everything runs on the server thread.
 */
public final class SwitchWatcher implements Listener {

    /** How far from a switch she looks for doors and trapdoors it may move. */
    private static final int DOOR_RADIUS = 8;
    private static final int DOOR_HEIGHT = 4;

    /** How long after a switch is used the world is watched for the answer. */
    public static final int WATCH_TICKS = 30;
    /** How far from the switch the contraption may be. */
    public static final int WATCH_RADIUS = 16;
    /** At most this many cell positions are remembered per trap. */
    public static final int MAX_CELL = 32;

    private final Plugin plugin;
    private final HomeScanner scanner;
    private final Supplier<Collection<NannyData>> nannies;

    /** One book per Nanny, loaded from her saved switches on first use. */
    private final Map<UUID, SwitchBook> books = new ConcurrentHashMap<>();
    /** Watches still open, on the server thread only. */
    private final List<Watch> open = new ArrayList<>();

    public SwitchWatcher(Plugin plugin, HomeScanner scanner,
                         Supplier<Collection<NannyData>> nannies) {
        this.plugin = plugin;
        this.scanner = scanner;
        this.nannies = nannies;
    }

    /**
     * One watch: the switch a player just used and everything seen around it
     * while the contraption moved.
     */
    private static final class Watch {
        final String worldName;
        final int x, y, z;
        final boolean lever;
        /** The Nannies whose home contains the switch. */
        final List<NannyData> nannies;
        final Set<HomeMap.Pos> pistons = new HashSet<>();
        boolean honey;
        boolean sawExtend;
        /** Door positions near the switch and whether they were open before. */
        final Map<HomeMap.Pos, Boolean> doorsBefore = new HashMap<>();

        Watch(String worldName, int x, int y, int z, boolean lever, List<NannyData> nannies) {
            this.worldName = worldName;
            this.x = x;
            this.y = y;
            this.z = z;
            this.lever = lever;
            this.nannies = nannies;
        }

        /** True when the position is within {@link #WATCH_RADIUS} of the switch. */
        boolean near(int px, int py, int pz) {
            return Math.abs(px - x) <= WATCH_RADIUS
                    && Math.abs(py - y) <= WATCH_RADIUS
                    && Math.abs(pz - z) <= WATCH_RADIUS;
        }
    }

    /** The Nanny's switch book, created from her saved lines on first use. */
    public SwitchBook bookFor(NannyData data) {
        if (data == null) return new SwitchBook();
        return books.computeIfAbsent(data.getNannyUUID(),
                id -> SwitchBook.decodeAll(data.getSwitches()));
    }

    /** Drop what is known about the Nanny (and any watch of hers). */
    public void forget(UUID nannyId) {
        books.remove(nannyId);
        synchronized (open) {
            open.removeIf(watch -> {
                for (NannyData data : watch.nannies) {
                    if (data.getNannyUUID().equals(nannyId)) return true;
                }
                return false;
            });
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (com.storynook.nanny.Protection.asking()) return;
        try {
            if (event.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) return;
            if (event.getHand() != EquipmentSlot.HAND) return;
            if (event.useInteractedBlock() == org.bukkit.event.Event.Result.DENY) return;
            Block block = event.getClickedBlock();
            if (block == null) return;
            Material type = block.getType();
            boolean lever = type == Material.LEVER;
            if (!lever && !isButton(type)) return;

            String worldName = block.getWorld() == null ? null : block.getWorld().getName();
            if (worldName == null || worldName.isEmpty()) return;
            int x = block.getX();
            int y = block.getY();
            int z = block.getZ();

            List<NannyData> owners = new ArrayList<>();
            Collection<NannyData> all = nannies.get();
            if (all != null) {
                for (NannyData data : all) {
                    if (data == null) continue;
                    if (scanner.inHome(data, worldName, x, y, z)) owners.add(data);
                }
            }
            if (owners.isEmpty()) return;

            synchronized (open) {
                for (Watch watch : open) {
                    if (watch.worldName.equals(worldName)
                            && watch.x == x && watch.y == y && watch.z == z) {
                        return;
                    }
                }
                Watch watch = new Watch(worldName, x, y, z, lever, owners);
                // Remember how the doors near the switch were before, so the
                // ones that move can be told apart afterwards.
                // Look at the blocks themselves rather than a Nanny's map: the map of a
                // Nanny who is not around is empty, and a door placed a moment ago may
                // not be in it yet.
                org.bukkit.World world = block.getWorld();
                for (int dx = -DOOR_RADIUS; dx <= DOOR_RADIUS; dx++) {
                    for (int dz = -DOOR_RADIUS; dz <= DOOR_RADIUS; dz++) {
                        if (!world.isChunkLoaded((x + dx) >> 4, (z + dz) >> 4)) continue;
                        for (int dy = -DOOR_HEIGHT; dy <= DOOR_HEIGHT; dy++) {
                            Block door = world.getBlockAt(x + dx, y + dy, z + dz);
                            String name = door.getType().name();
                            if (!name.endsWith("_DOOR") && !name.endsWith("_TRAPDOOR")) continue;
                            if (door.getBlockData() instanceof Openable openable) {
                                watch.doorsBefore.put(new HomeMap.Pos(x + dx, y + dy, z + dz), openable.isOpen());
                            }
                        }
                    }
                }
                open.add(watch);
                Bukkit.getScheduler().runTaskLater(plugin, () -> finish(watch), WATCH_TICKS);
            }
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[SwitchWatcher] failed to watch a switch: " + e.getMessage());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        try {
            notePiston(event, true);
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[SwitchWatcher] failed to watch a piston: " + e.getMessage());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        try {
            notePiston(event, false);
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[SwitchWatcher] failed to watch a piston: " + e.getMessage());
        }
    }

    /** Record one piston move against every open watch it belongs to. */
    private void notePiston(BlockPistonEvent event, boolean extend) {
        Block piston = event.getBlock();
        if (piston == null || piston.getWorld() == null) return;
        String worldName = piston.getWorld().getName();
        if (worldName == null || worldName.isEmpty()) return;
        int px = piston.getX();
        int py = piston.getY();
        int pz = piston.getZ();
        List<Watch> matching = new ArrayList<>();
        synchronized (open) {
            for (Watch watch : open) {
                if (!watch.worldName.equals(worldName)) continue;
                if (!watch.near(px, py, pz)) continue;
                watch.pistons.add(new HomeMap.Pos(px, py, pz));
                if (extend) watch.sawExtend = true;
                matching.add(watch);
            }
        }
        for (Watch watch : matching) {
            if (isHoneyAround(piston, event)) watch.honey = true;
        }
    }

    /**
     * True when the piston itself, the block in front of it, or anything
     * within 2 blocks of it is a honey block — the sign of a trap.
     */
    private boolean isHoneyAround(Block piston, BlockPistonEvent event) {
        if (piston.getType() == Material.HONEY_BLOCK) return true;
        Block front = piston.getRelative(event.getDirection());
        if (front != null && front.getType() == Material.HONEY_BLOCK) return true;
        int px = piston.getX();
        int py = piston.getY();
        int pz = piston.getZ();
        org.bukkit.World world = piston.getWorld();
        if (world == null) return false;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (world.getBlockAt(px + dx, py + dy, pz + dz).getType() == Material.HONEY_BLOCK) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (com.storynook.nanny.Protection.asking()) return;
        try {
            Block block = event.getBlock();
            if (block == null) return;
            Material type = block.getType();
            boolean lever = type == Material.LEVER;
            if (!lever && !isButton(type)) return;
            String worldName = block.getWorld() == null ? null : block.getWorld().getName();
            if (worldName == null || worldName.isEmpty()) return;
            int x = block.getX();
            int y = block.getY();
            int z = block.getZ();
            Collection<NannyData> all = nannies.get();
            if (all == null) return;
            boolean removed = false;
            for (NannyData data : all) {
                if (data == null) continue;
                if (!scanner.inHome(data, worldName, x, y, z)) continue;
                SwitchBook book = bookFor(data);
                if (book.remove(x, y, z)) {
                    data.setSwitches(book.encodeAll());
                    data.markDirty();
                    removed = true;
                }
            }
            if (removed) {
                plugin.getLogger().info("[SwitchWatcher] forgot the switch at "
                        + x + "," + y + "," + z);
            }
        } catch (RuntimeException e) {
            plugin.getLogger().warning("[SwitchWatcher] failed to forget a broken switch: "
                    + e.getMessage());
        }
    }

    /** Work out what the switch did and remember it for every Nanny of the watch. */
    private void finish(Watch watch) {
        synchronized (open) {
            open.remove(watch);
        }
        if (watch.nannies.isEmpty()) return;
        Block block = Bukkit.getWorld(watch.worldName) == null ? null
                : Bukkit.getWorld(watch.worldName).getBlockAt(watch.x, watch.y, watch.z);
        if (block == null) return;
        Material type = block.getType();
        boolean lever = type == Material.LEVER;
        if (!lever && !isButton(type)) return;

        // Doors that are open now but were not before (or the other way round).
        List<HomeMap.Pos> changedDoors = new ArrayList<>();
        for (Map.Entry<HomeMap.Pos, Boolean> before : watch.doorsBefore.entrySet()) {
            Block door = block.getWorld().getBlockAt(before.getKey().x, before.getKey().y, before.getKey().z);
            if (!(door.getBlockData() instanceof Openable openable)) continue;
            if (openable.isOpen() != before.getValue()) changedDoors.add(before.getKey());
        }

        // Trapdoors that flip up around a honey floor (often under carpet) are a trap
        // too: nobody can jump out of honey, so a ring of raised trapdoors holds them.
        boolean trapdoorRaised = false;
        boolean trapdoorHoney = false;
        for (HomeMap.Pos pos : changedDoors) {
            Block door = block.getWorld().getBlockAt(pos.x, pos.y, pos.z);
            if (!door.getType().name().endsWith("_TRAPDOOR")) continue;
            if (door.getBlockData() instanceof Openable openable && openable.isOpen()) trapdoorRaised = true;
            if (honeyWithin(door, 2)) trapdoorHoney = true;
        }
        boolean honey = watch.honey || trapdoorHoney;
        SwitchBook.Kind kind = SwitchBook.classify(watch.pistons.size(), honey, changedDoors.size());
        // "Closing" is pistons pushing out, or (without pistons) trapdoors standing up.
        boolean closing = watch.pistons.isEmpty() ? trapdoorRaised : watch.sawExtend;
        boolean closedWhenOn;
        if (lever) {
            // A lever stays where it was put: the contraption is closed while the lever
            // is on when this use closed it and the lever is on now (or the reverse).
            closedWhenOn = NannyHands.isOn(block) ? closing : !closing;
        } else {
            closedWhenOn = true;
        }

        List<HomeMap.Pos> parts = watch.pistons.isEmpty() ? changedDoors : new ArrayList<>(watch.pistons);
        List<HomeMap.Pos> cell = kind == SwitchBook.Kind.TRAP
                ? findCell(block.getWorld(), new LinkedHashSet<>(parts))
                : new ArrayList<>();

        SwitchBook.Entry entry = new SwitchBook.Entry(
                new HomeMap.Pos(watch.x, watch.y, watch.z), lever, kind, closedWhenOn, parts, cell);
        for (NannyData data : watch.nannies) {
            // Seeing nothing happen this time does not un-teach her what the switch does
            // (the retract half of a lever, or a use she only half saw).
            SwitchBook.Entry known = bookFor(data).get(watch.x, watch.y, watch.z);
            if (kind == SwitchBook.Kind.NOTHING && known != null
                    && known.kind != SwitchBook.Kind.NOTHING) {
                continue;
            }
            bookFor(data).put(entry);
            data.setSwitches(bookFor(data).encodeAll());
            data.markDirty();
        }

        if (TestEvents.isEnabled()) {
            TestEvents.event("nanny_switch_learned", watch.nannies.get(0).getName(),
                    "kind", kind.name(),
                    "at", watch.x + "," + watch.y + "," + watch.z,
                    "parts", String.valueOf(parts.size()),
                    "cell", String.valueOf(cell.size()),
                    "closedWhenOn", String.valueOf(closedWhenOn));
        }
    }

    /**
     * The feet positions a player is held at: passable blocks with a passable
     * block above and honey below or beside them. At most {@link #MAX_CELL}
     * distinct positions.
     */
    private List<HomeMap.Pos> findCell(org.bukkit.World world, Set<HomeMap.Pos> pistons) {
        List<HomeMap.Pos> cell = new ArrayList<>();
        if (world == null || pistons.isEmpty()) return cell;
        Set<HomeMap.Pos> seen = new LinkedHashSet<>();
        int onHoney = 0;
        for (HomeMap.Pos piston : pistons) {
            for (int dx = -3; dx <= 3; dx++) {
                for (int dy = -3; dy <= 3; dy++) {
                    for (int dz = -3; dz <= 3; dz++) {
                        int x = piston.x + dx;
                        int y = piston.y + dy;
                        int z = piston.z + dz;
                        Block block = world.getBlockAt(x, y, z);
                        // Somewhere a player can stand: open space, or carpet (often laid
                        // over the honey to hide it).
                        if (!block.isPassable() && !block.getType().name().endsWith("_CARPET")) continue;
                        if (!block.getRelative(org.bukkit.block.BlockFace.UP).isPassable()) continue;
                        if (!isHoney(block)) continue;
                        HomeMap.Pos pos = new HomeMap.Pos(x, y, z);
                        if (!seen.add(pos)) continue;
                        // A spot standing ON honey is the surest sign of where the
                        // trap holds someone, so those go first; spots that only
                        // touch honey sideways follow.
                        if (block.getRelative(org.bukkit.block.BlockFace.DOWN).getType() == Material.HONEY_BLOCK) {
                            cell.add(onHoney++, pos);
                        } else {
                            cell.add(pos);
                        }
                        if (cell.size() >= MAX_CELL) return cell;
                    }
                }
            }
        }
        // Spots standing on honey are where the trap really holds someone; when there
        // are any, the ones that only touch honey sideways are left out.
        if (onHoney > 0) return new ArrayList<>(cell.subList(0, onHoney));
        return cell;
    }

    /** True when a honey block lies within {@code r} blocks (each axis) of the block. */
    private boolean honeyWithin(Block centre, int r) {
        org.bukkit.World world = centre.getWorld();
        if (world == null) return false;
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (world.getBlockAt(centre.getX() + dx, centre.getY() + dy, centre.getZ() + dz)
                            .getType() == Material.HONEY_BLOCK) return true;
                }
            }
        }
        return false;
    }

    /** True when the block below or one of its four horizontal neighbours is honey. */
    private boolean isHoney(Block block) {
        if (block.getRelative(org.bukkit.block.BlockFace.DOWN).getType() == Material.HONEY_BLOCK) return true;
        for (org.bukkit.block.BlockFace face : new org.bukkit.block.BlockFace[]{
                org.bukkit.block.BlockFace.NORTH, org.bukkit.block.BlockFace.EAST,
                org.bukkit.block.BlockFace.SOUTH, org.bukkit.block.BlockFace.WEST}) {
            if (block.getRelative(face).getType() == Material.HONEY_BLOCK) return true;
        }
        return false;
    }

    /** True for any button material. */
    private static boolean isButton(Material type) {
        String name = type == null ? null : type.name();
        return name != null && name.endsWith("_BUTTON");
    }
}