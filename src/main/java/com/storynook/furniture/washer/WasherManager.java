package com.storynook.furniture.washer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import com.storynook.Plugin;
import com.storynook.items.CustomItemCheck;

/**
 * Runs every washer's contents and wash timer, since a washer is no longer a furnace block.
 *
 * <p>The GUI is a virtual furnace inventory ({@code Bukkit.createInventory(holder, InventoryType.FURNACE,
 * title)}): input, fuel and output slots with the furnace's own screen and the vanilla title
 * ("Furnace", translated by the client). Which items may go into which slot is enforced here, because
 * a virtual inventory has no furnace rules of its own.
 *
 * <p>Ticking: ONE repeating task for all washers, every {@link #TICK_INTERVAL} ticks. It only visits
 * washers in {@link #active} (burning, part-way through a wash, or loaded and ready to start), and a
 * washer drops out of that set as soon as it has nothing to do. A washer's state exists only while its
 * chunk is loaded, so time passes for it only then, as for a real furnace. Progress is saved when a
 * wash finishes, when the GUI closes, when the chunk unloads and every {@link #FLUSH_EVERY} visits for
 * washers that changed.
 */
public final class WasherManager implements Listener {

    /** What the old furnace's screen was called. */
    public static final String TITLE = "Furnace";

    public static final int SLOT_INPUT = 0;
    public static final int SLOT_FUEL = 1;
    public static final int SLOT_OUTPUT = 2;

    public static final long TICK_INTERVAL = 20L;
    /** Sweeps between saves of washers whose timer moved (600 ticks = 30 s). */
    static final int FLUSH_EVERY = 30;
    /** A single visit never covers more than this many ticks (a long server stall). */
    static final int MAX_STEP_TICKS = 6000;
    /** A running washer crackles like a lit furnace every this many visits. */
    static final int CRACKLE_EVERY = 4;

    private final Plugin plugin;
    private final WasherRegistry registry;
    private final WasherStore store;

    private final Map<UUID, Unit> units = new ConcurrentHashMap<>();
    private final Set<UUID> active = ConcurrentHashMap.newKeySet();
    private BukkitTask task;
    private int sweeps;
    /** Game ticks elapsed, counted by the sweep (the server API used here has no tick counter of its own). */
    private long clock;

    public WasherManager(Plugin plugin, WasherRegistry registry, WasherStore store) {
        this.plugin = plugin;
        this.registry = registry;
        this.store = store;
    }

    public WasherRegistry registry() {
        return registry;
    }

    public WasherStore store() {
        return store;
    }

    // ------------------------------------------------------------------ lifecycle

    public void start() {
        if (task != null) return;
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::sweep, TICK_INTERVAL, TICK_INTERVAL);
    }

    /** Plugin disable: stop ticking and write every washer to disk. */
    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        for (Unit u : units.values()) saveIfChanged(u);
    }

    /**
     * Take a washer into use: index it, write its state file if {@code initial} is given (throws if
     * that cannot be done, so the caller can undo) and load its unit.
     */
    public void adopt(Washer w, WasherData initial) throws IOException {
        if (initial != null) store.save(w.id(), initial);
        registry.register(w);
        unitFor(w);
    }

    /** A chunk's washers are loading (entities arrived): index them and read their state. */
    public void adoptLoaded(Washer w) {
        registry.register(w);
        unitFor(w);
    }

    /** A chunk is unloading: save and forget its washers. */
    public void unloadChunk(String world, int cx, int cz) {
        for (Washer w : registry.unregisterChunk(world, cx, cz)) {
            Unit u = units.remove(w.id());
            active.remove(w.id());
            if (u == null) continue;
            for (HumanEntity v : new ArrayList<>(u.inv.getViewers())) v.closeInventory();
            saveIfChanged(u);
        }
    }

    /**
     * Remove a washer's state: close its GUI, drop what is inside at its cell and delete its file. The
     * caller removes the entities, the barrier and the registry entry.
     */
    public void dropContentsAndForget(Washer w) {
        Unit u = units.remove(w.id());
        active.remove(w.id());
        World world = w.world();
        if (u != null) {
            for (HumanEntity v : new ArrayList<>(u.inv.getViewers())) v.closeInventory();
            if (world != null) {
                Location at = new Location(world, w.x() + 0.5, w.y() + 0.5, w.z() + 0.5);
                for (ItemStack s : u.inv.getContents()) {
                    if (s != null && s.getType() != Material.AIR) world.dropItemNaturally(at, s);
                }
            }
            u.inv.clear();
        } else if (world != null && store.exists(w.id())) {
            // Not loaded as a unit (cannot normally happen for a registered washer): drop from the file.
            WasherData d = store.load(w.id());
            Location at = new Location(world, w.x() + 0.5, w.y() + 0.5, w.z() + 0.5);
            for (ItemStack s : new ItemStack[] {d.input, d.fuel, d.output}) {
                if (s != null && s.getType() != Material.AIR) world.dropItemNaturally(at, s);
            }
        }
        store.delete(w.id());
    }

    // ------------------------------------------------------------------ units

    private Unit unitFor(Washer w) {
        Unit u = units.get(w.id());
        if (u != null) return u;
        u = new Unit(w, store.load(w.id()));
        units.put(w.id(), u);
        if (u.busy()) wake(u);
        return u;
    }

    private void wake(Unit u) {
        u.lastTick = clock;
        active.add(u.washer.id());
    }

    /** An untouched, empty washer never gets a file. */
    private void saveIfChanged(Unit u) {
        if (u.dirty) saveUnit(u);
    }

    private void saveUnit(Unit u) {
        try {
            store.save(u.washer.id(), u.snapshot());
            u.dirty = false;
        } catch (IOException e) {
            plugin.getLogger().warning("[Washer] Could not save washer " + u.washer.id() + ": " + e.getMessage());
        }
    }

    /** Something other than the timer changed the contents: look again soon and save. */
    private void changed(Unit u) {
        u.dirty = true;
        if (u.busy()) {
            if (!active.contains(u.washer.id())) wake(u);
        }
    }

    // ------------------------------------------------------------------ the one shared task

    private void sweep() {
        clock += TICK_INTERVAL;
        long now = clock;
        sweeps++;
        for (UUID id : new ArrayList<>(active)) {
            Unit u = units.get(id);
            if (u == null) {
                active.remove(id);
                continue;
            }
            int dt = (int) Math.min(Math.max(0L, now - u.lastTick), (long) MAX_STEP_TICKS);
            u.lastTick = now;
            if (dt > 0) {
                u.progress.advance(dt, u.env);
                u.dirty = true;
                if (u.progress.isLit() && sweeps % CRACKLE_EVERY == 0) crackle(u.washer);
            }
            refreshViewers(u);
            if (!u.busy()) {
                active.remove(id);
                saveUnit(u);
            }
        }
        if (sweeps % FLUSH_EVERY == 0) {
            for (UUID id : active) {
                Unit u = units.get(id);
                if (u != null && u.dirty) saveUnit(u);
            }
        }
    }

    private void crackle(Washer w) {
        World world = w.world();
        if (world == null) return;
        world.playSound(new Location(world, w.x() + 0.5, w.y() + 0.5, w.z() + 0.5),
                Sound.BLOCK_FURNACE_FIRE_CRACKLE, SoundCategory.BLOCKS, 0.4f, 1.0f);
    }

    /** Move the furnace screen's flame and arrow for whoever has the washer open. */
    private void refreshViewers(Unit u) {
        List<HumanEntity> viewers = u.inv.getViewers();
        if (viewers.isEmpty()) return;
        for (HumanEntity v : viewers) {
            try {
                InventoryView view = v.getOpenInventory();
                view.setProperty(InventoryView.Property.BURN_TIME, u.progress.burnTime());
                view.setProperty(InventoryView.Property.TICKS_FOR_CURRENT_FUEL, Math.max(1, u.progress.burnTotal()));
                view.setProperty(InventoryView.Property.COOK_TIME, u.progress.cookTime());
                view.setProperty(InventoryView.Property.TICKS_FOR_CURRENT_SMELTING, WashProgress.COOK_TOTAL);
            } catch (RuntimeException ignored) {
                // cosmetic only
            }
        }
    }

    /** Number of washers that are currently being visited by the shared task. */
    public int activeCount() {
        return active.size();
    }

    // ------------------------------------------------------------------ player GUI

    public void open(Player player, Washer w) {
        Unit u = unitFor(w);
        player.openInventory(u.inv);
        refreshViewers(u);
    }

    // ------------------------------------------------------------------ Nanny API

    public Block blockOf(Washer w) {
        World world = w.world();
        return world == null ? null : world.getBlockAt(w.x(), w.y(), w.z());
    }

    /** Input and output both empty: she may load one. */
    public boolean isLoadable(Washer w) {
        Unit u = unitFor(w);
        return isEmpty(u.inv.getItem(SLOT_INPUT)) && isEmpty(u.inv.getItem(SLOT_OUTPUT));
    }

    /** Not burning and no fuel in the fuel slot. */
    public boolean needsFuel(Washer w) {
        Unit u = unitFor(w);
        return u.progress.burnTime() <= 0 && isEmpty(u.inv.getItem(SLOT_FUEL));
    }

    public ItemStack outputOf(Washer w) {
        return unitFor(w).inv.getItem(SLOT_OUTPUT);
    }

    public ItemStack inputOf(Washer w) {
        return unitFor(w).inv.getItem(SLOT_INPUT);
    }

    /** Put one item in the input (and, if given, fuel in the fuel slot) and let the washer run. */
    public boolean load(Washer w, ItemStack item, ItemStack fuelOrNull) {
        Unit u = unitFor(w);
        if (!isEmpty(u.inv.getItem(SLOT_INPUT))) return false;
        if (fuelOrNull != null) u.inv.setItem(SLOT_FUEL, fuelOrNull);
        u.inv.setItem(SLOT_INPUT, item);
        changed(u);
        saveUnit(u);
        return true;
    }

    /** Take what is in the output slot (null if nothing). */
    public ItemStack takeOutput(Washer w) {
        Unit u = unitFor(w);
        ItemStack out = u.inv.getItem(SLOT_OUTPUT);
        if (isEmpty(out)) return null;
        u.inv.setItem(SLOT_OUTPUT, null);
        changed(u);
        saveUnit(u);
        return out;
    }

    private static boolean isEmpty(ItemStack s) {
        return s == null || s.getType() == Material.AIR || s.getAmount() <= 0;
    }

    // ------------------------------------------------------------------ slot rules

    /** What each slot takes: washable items in the input, fuel in the fuel slot, nothing into the output. */
    static boolean accepts(int slot, ItemStack item) {
        if (isEmpty(item)) return true;
        switch (slot) {
            case SLOT_INPUT: return CustomItemCheck.isValidSmeltingItem(item);
            case SLOT_FUEL: return item.getType().isFuel();
            default: return false;
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof WasherHolder holder)) return;
        Unit u = units.get(holder.washerId());
        if (u == null) {
            event.setCancelled(true);
            return;
        }
        int raw = event.getRawSlot();
        boolean inTop = raw >= 0 && raw < top.getSize();
        InventoryAction action = event.getAction();

        if (action == InventoryAction.MOVE_TO_OTHER_INVENTORY) {
            event.setCancelled(true);
            shiftClick(event, u, top, inTop);
            afterChange(u);
            return;
        }
        if (inTop) {
            ItemStack incoming = null;
            switch (action) {
                case PLACE_ALL, PLACE_ONE, PLACE_SOME, SWAP_WITH_CURSOR -> incoming = event.getCursor();
                case HOTBAR_SWAP, HOTBAR_MOVE_AND_READD -> incoming = hotbarItem(event);
                case PICKUP_ALL, PICKUP_HALF, PICKUP_SOME, PICKUP_ONE, DROP_ALL_SLOT, DROP_ONE_SLOT,
                     COLLECT_TO_CURSOR, NOTHING -> { }
                default -> {
                    event.setCancelled(true);
                    return;
                }
            }
            if (!isEmpty(incoming) && !accepts(raw, incoming)) {
                event.setCancelled(true);
                return;
            }
        }
        afterChange(u);
    }

    private static ItemStack hotbarItem(InventoryClickEvent event) {
        int button = event.getHotbarButton();
        if (button >= 0) return event.getWhoClicked().getInventory().getItem(button);
        return event.getWhoClicked().getInventory().getItemInOffHand();
    }

    private void shiftClick(InventoryClickEvent event, Unit u, Inventory top, boolean inTop) {
        ItemStack current = event.getCurrentItem();
        if (isEmpty(current)) return;
        if (inTop) {
            // Out of the washer into the player's inventory.
            java.util.HashMap<Integer, ItemStack> left = event.getWhoClicked().getInventory().addItem(current.clone());
            if (left.isEmpty()) event.setCurrentItem(null);
            else event.setCurrentItem(left.values().iterator().next());
            return;
        }
        int target = CustomItemCheck.isValidSmeltingItem(current) ? SLOT_INPUT
                : current.getType().isFuel() ? SLOT_FUEL : -1;
        if (target < 0) return;
        ItemStack there = top.getItem(target);
        int max = current.getMaxStackSize();
        if (isEmpty(there)) {
            top.setItem(target, current.clone());
            event.setCurrentItem(null);
        } else if (there.isSimilar(current) && there.getAmount() < max) {
            int moved = Math.min(current.getAmount(), max - there.getAmount());
            there.setAmount(there.getAmount() + moved);
            top.setItem(target, there);
            if (moved >= current.getAmount()) event.setCurrentItem(null);
            else {
                ItemStack rest = current.clone();
                rest.setAmount(current.getAmount() - moved);
                event.setCurrentItem(rest);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (!(top.getHolder() instanceof WasherHolder holder)) return;
        Unit u = units.get(holder.washerId());
        for (Map.Entry<Integer, ItemStack> e : event.getNewItems().entrySet()) {
            int raw = e.getKey();
            if (raw >= 0 && raw < top.getSize() && !accepts(raw, e.getValue())) {
                event.setCancelled(true);
                return;
            }
        }
        if (u != null) afterChange(u);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder() instanceof WasherHolder holder)) return;
        Unit u = units.get(holder.washerId());
        if (u == null) return;
        changed(u);
        saveUnit(u);
    }

    /** Hoppers cannot reach a barrier, but another plugin may still try to push or pull. */
    @EventHandler(ignoreCancelled = true)
    public void onHopperMove(InventoryMoveItemEvent event) {
        if (event.getDestination().getHolder() instanceof WasherHolder
                || event.getSource().getHolder() instanceof WasherHolder) {
            event.setCancelled(true);
        }
    }

    /** The click has been applied by the time this runs: look at what is inside now. */
    private void afterChange(Unit u) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (units.get(u.washer.id()) == u) changed(u);
        });
    }

    // ------------------------------------------------------------------ one washer's runtime state

    private final class Unit {
        final Washer washer;
        final Inventory inv;
        final WashProgress progress;
        long lastTick;
        boolean dirty;

        final WashProgress.Env env = new WashProgress.Env() {
            @Override
            public boolean canWash() {
                return Unit.this.canWash();
            }

            @Override
            public int takeFuel() {
                ItemStack fuel = inv.getItem(SLOT_FUEL);
                if (isEmpty(fuel) || !fuel.getType().isFuel()) return 0;
                int ticks = WasherFuel.burnTicks(fuel.getType().name());
                Material left = fuel.getType().getCraftingRemainingItem();
                if (fuel.getAmount() > 1) {
                    fuel.setAmount(fuel.getAmount() - 1);
                    inv.setItem(SLOT_FUEL, fuel);
                } else {
                    inv.setItem(SLOT_FUEL, left == null ? null : new ItemStack(left));
                }
                return ticks;
            }

            @Override
            public void completeWash() {
                ItemStack in = inv.getItem(SLOT_INPUT);
                ItemStack made = WasherResults.washed(in);
                if (made == null) return;
                ItemStack out = inv.getItem(SLOT_OUTPUT);
                if (isEmpty(out)) {
                    inv.setItem(SLOT_OUTPUT, made);
                } else {
                    out.setAmount(out.getAmount() + 1);
                    inv.setItem(SLOT_OUTPUT, out);
                }
                if (in.getAmount() > 1) {
                    in.setAmount(in.getAmount() - 1);
                    inv.setItem(SLOT_INPUT, in);
                } else {
                    inv.setItem(SLOT_INPUT, null);
                }
            }
        };

        Unit(Washer washer, WasherData data) {
            this.washer = washer;
            WasherHolder holder = new WasherHolder(washer.id());
            this.inv = Bukkit.createInventory(holder, InventoryType.FURNACE, TITLE);
            holder.setInventory(inv);
            this.progress = data.progress == null ? new WashProgress() : data.progress.copy();
            if (!isEmpty(data.input)) inv.setItem(SLOT_INPUT, data.input);
            if (!isEmpty(data.fuel)) inv.setItem(SLOT_FUEL, data.fuel);
            if (!isEmpty(data.output)) inv.setItem(SLOT_OUTPUT, data.output);
            this.lastTick = clock;
        }

        /** A valid item in the input and room for its result in the output. */
        boolean canWash() {
            ItemStack made = WasherResults.washed(inv.getItem(SLOT_INPUT));
            if (made == null) return false;
            ItemStack out = inv.getItem(SLOT_OUTPUT);
            if (isEmpty(out)) return true;
            return out.isSimilar(made) && out.getAmount() < out.getMaxStackSize();
        }

        boolean fuelReady() {
            ItemStack fuel = inv.getItem(SLOT_FUEL);
            return !isEmpty(fuel) && fuel.getType().isFuel();
        }

        boolean busy() {
            return progress.isBusy(canWash(), fuelReady());
        }

        WasherData snapshot() {
            return new WasherData(inv.getItem(SLOT_INPUT), inv.getItem(SLOT_FUEL), inv.getItem(SLOT_OUTPUT),
                    progress.copy());
        }
    }
}
