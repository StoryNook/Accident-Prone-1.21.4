package com.storynook.nanny.home;

import com.storynook.Plugin;
import java.util.HashMap;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Lidded;
import org.bukkit.inventory.InventoryHolder;

/**
 * Makes a chest or barrel visibly open (real lid animation and sound) while she is using it, so a
 * player can tell she is in it. {@code Lidded.open()/close()} do what a player opening it does,
 * including the sound, so nothing else is played.
 *
 * <p>Rules: nothing happens with {@code Nanny.Chest_Lids: false}, in an unloaded chunk, or while a
 * player has the container open (then the lid is the player's). A lid stays open at least
 * {@link #HOLD_MS}, closed by one small scheduled task per use; touching it again pushes the time
 * out. {@link #closeAll()} closes every lid still open (plugin disable, reload) so none stays open.
 * The same state object that opened a lid closes it, because Bukkit remembers "opened" on it.
 */
public final class ChestLids {

    /** How long a lid stays open at least, so it is seen even when her action is instant. */
    public static final long HOLD_MS = 1200L;
    private static final long CLOSE_CHECK_TICKS = 25L;

    private final Plugin plugin;
    private final LidTracker tracker = new LidTracker();
    private final Map<String, Lidded> open = new HashMap<>();

    public ChestLids(Plugin plugin) {
        this.plugin = plugin;
    }

    private static String key(Block b) {
        return b.getWorld().getName() + ":" + b.getX() + "," + b.getY() + "," + b.getZ();
    }

    /** She is using this container now: open its lid (or keep it open a little longer). Never throws. */
    public void touch(Block block) {
        try {
            if (block == null || plugin == null || !plugin.getConfig().getBoolean("Nanny.Chest_Lids", true)) return;
            World world = block.getWorld();
            if (world == null || !world.isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)) return;
            String k = key(block);
            long now = System.currentTimeMillis();
            if (tracker.isOpen(k)) {
                tracker.touch(k, now, HOLD_MS);
                schedule();
                return;
            }
            BlockState state = block.getState();
            if (!(state instanceof Lidded lidded)) return;
            if (state instanceof InventoryHolder holder && holder.getInventory() != null
                    && !holder.getInventory().getViewers().isEmpty()) {
                return; // a player has it open: the lid is theirs, and closing it would shut it on them
            }
            lidded.open();
            tracker.touch(k, now, HOLD_MS);
            open.put(k, lidded);
            schedule();
        } catch (RuntimeException e) {
            // a lid that does not animate is better than an error in her work
        }
    }

    private void schedule() {
        try {
            Bukkit.getScheduler().runTaskLater(plugin, this::closeDue, CLOSE_CHECK_TICKS);
        } catch (RuntimeException e) {
            closeAll(); // the plugin is shutting down: nothing may stay open
        }
    }

    private void closeDue() {
        closeKeys(tracker.due(System.currentTimeMillis()));
    }

    /** Close every lid still open (plugin disable, reload). Safe to call any time. */
    public void closeAll() {
        closeKeys(tracker.drain());
    }

    private void closeKeys(Iterable<String> keys) {
        for (String k : keys) {
            Lidded lidded = open.remove(k);
            if (lidded == null) continue;
            try {
                lidded.close();
            } catch (RuntimeException e) {
                // chunk gone or block changed: nothing is left open there
            }
        }
    }
}
