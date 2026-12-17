package com.storynook.nanny;

import com.storynook.debug.TestEvents;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Asks claim and protection plugins before the Nanny touches the world.
 *
 * <p>She asks as if her owner were doing it: wherever the owner is trusted on a claim she may
 * act. If the owner is offline she asks as the little she is serving. If neither is online she
 * leaves things alone. The question is a normal Bukkit event (a right click, a block place, a
 * block break) that claim plugins already listen to; nothing is changed by it.</p>
 *
 * <p>While one of these events is in the air {@link #asking()} is true, and this plugin's own
 * listeners return early so they do not mistake it for a real player. Answers (allow and
 * deny) are remembered for five minutes so a plugin is asked once per block, not every two
 * seconds. A third-party listener that throws is logged (at most once a minute) and counts as
 * "allowed", so one broken plugin cannot freeze her. Everything here runs on the main thread.</p>
 *
 * <p>Letting a trapped player out is never asked about: releasing a held player always wins.
 * Switched off with {@code Nanny.Respect_Protection: false}.</p>
 */
public final class Protection {

    private static final long CONFIG_REFRESH_MS = 30_000L;

    private static final ProtectionCache CACHE = new ProtectionCache(System::currentTimeMillis);
    private static boolean asking;
    private static boolean enabledCached = true;
    private static long enabledReadAt = Long.MIN_VALUE;

    private Protection() {
        // Utility class - not instantiable.
    }

    /** Whether the Nanny asks at all (config {@code Nanny.Respect_Protection}, default true). */
    public static boolean enabled() {
        long now = System.currentTimeMillis();
        if (enabledReadAt == Long.MIN_VALUE || now - enabledReadAt >= CONFIG_REFRESH_MS) {
            enabledReadAt = now;
            try {
                enabledCached = JavaPlugin.getProvidingPlugin(Protection.class).getConfig()
                        .getBoolean("Nanny.Respect_Protection", true);
            } catch (RuntimeException | LinkageError e) {
                enabledCached = true;
            }
        }
        return enabledCached;
    }

    /** Forget the cached config value so the next call re-reads it (after a reload). */
    public static void reloadConfig() {
        enabledReadAt = Long.MIN_VALUE;
    }

    /** The player she asks as: the owner if online, else the little if online, else null. */
    public static Player actor(NannyData data, Player little) {
        if (data != null && data.getOwnerUUID() != null) {
            Player owner = Bukkit.getPlayer(data.getOwnerUUID());
            if (owner != null && owner.isOnline()) return owner;
        }
        if (little != null && little.isOnline()) return little;
        // No particular little in hand (her chest lists, doors while walking): any of her
        // littles who is online will do, so an offline owner does not stop her caring for them.
        if (data != null && data.getLittles() != null) {
            for (UUID id : data.getLittles()) {
                Player p = id == null ? null : Bukkit.getPlayer(id);
                if (p != null && p.isOnline()) return p;
            }
        }
        return null;
    }

    /** True while this class is firing one of its own events. */
    public static boolean asking() {
        return asking;
    }

    /** May she use this switch, door, container, furnace? */
    /**
     * Like {@link #mayUse} but without her saying or noting anything when the answer is no. For
     * looking ahead (should this spot become part of her home?) and not for an action.
     */
    public static boolean wouldAllowUse(NannyData data, Block block) {
        if (!enabled()) return true;
        if (data == null || block == null) return false;
        Player actor = actor(data, null);
        if (actor == null) return false;
        String key = actor.getUniqueId() + "|" + block.getWorld().getName() + "|"
                + block.getX() + "|" + block.getY() + "|" + block.getZ();
        Boolean known = CACHE.get(data.getNannyUUID(), key);
        if (known != null) return known;
        boolean allow = true;
        PlayerInteractEvent ev = new PlayerInteractEvent(actor, Action.RIGHT_CLICK_BLOCK,
                null, block, BlockFace.UP, EquipmentSlot.HAND);
        if (fire(ev)) allow = ev.useInteractedBlock() != Event.Result.DENY;
        CACHE.put(data.getNannyUUID(), key, allow);
        return allow;
    }

    public static boolean mayUse(NannyData data, Player little, Block block) {
        if (!enabled()) return true;
        if (data == null || block == null) return false;
        Player actor = actor(data, little);
        if (actor == null) return false;
        UUID nanny = data.getNannyUUID();
        String key = actor.getUniqueId() + "|" + block.getWorld().getName() + "|"
                + block.getX() + "|" + block.getY() + "|" + block.getZ();
        Boolean known = CACHE.get(nanny, key);
        if (known != null) return known;
        boolean allow = true;
        PlayerInteractEvent ev = new PlayerInteractEvent(actor, Action.RIGHT_CLICK_BLOCK,
                null, block, BlockFace.UP, EquipmentSlot.HAND);
        if (fire(ev)) allow = ev.useInteractedBlock() != Event.Result.DENY;
        CACHE.put(nanny, key, allow);
        return allow || refuse(data, actor, "use", block);
    }

    /** May she place {@code item} at this block? Built the way the build task builds it. */
    public static boolean mayPlace(NannyData data, Player little, Block block, Material item) {
        if (!enabled()) return true;
        if (data == null || block == null || item == null) return false;
        Player actor = actor(data, little);
        if (actor == null) return refuse(data, null, "place", block);
        BlockPlaceEvent ev = new BlockPlaceEvent(block, block.getState(), block.getRelative(BlockFace.DOWN),
                new ItemStack(item), actor, true, EquipmentSlot.HAND);
        boolean allow = true;
        if (fire(ev)) allow = !ev.isCancelled() && ev.canBuild();
        return allow || refuse(data, actor, "place", block);
    }

    /** May she break this block? */
    public static boolean mayBreak(NannyData data, Player little, Block block) {
        if (!enabled()) return true;
        if (data == null || block == null) return false;
        Player actor = actor(data, little);
        if (actor == null) return refuse(data, null, "break", block);
        BlockBreakEvent ev = new BlockBreakEvent(block, actor);
        boolean allow = true;
        if (fire(ev)) allow = !ev.isCancelled();
        return allow || refuse(data, actor, "break", block);
    }

    /** Drop everything remembered for this Nanny (she despawned or was deleted). */
    public static void forget(UUID nannyId) {
        if (nannyId != null) CACHE.forget(nannyId);
    }

    /** True at most once per ten minutes per Nanny: the caller then says the refusal sentence. */
    public static boolean sayRefusedOnce(UUID nannyId) {
        return nannyId != null && CACHE.sayOnce(nannyId);
    }

    /** The sentence she says when a refusal stops something a player asked for. */
    public static final String SENTENCE = "I'm not allowed to use that here.";

    /** Logs the refusal as a test event and returns false, so callers can write "allow || refuse(...)". */
    private static boolean refuse(NannyData data, Player actor, String what, Block block) {
        if (TestEvents.isEnabled()) {
            TestEvents.event("nanny_refused", actor == null ? data.getName() : actor.getName(),
                    "what", what,
                    "at", block.getX() + "," + block.getY() + "," + block.getZ());
        }
        return false;
    }

    /** Fires the event with {@link #asking()} set; false when another plugin's listener threw. */
    private static boolean fire(Event ev) {
        boolean before = asking;
        asking = true;
        try {
            Bukkit.getPluginManager().callEvent(ev);
            return true;
        } catch (RuntimeException | LinkageError e) {
            if (CACHE.warnOnce()) {
                try {
                    Bukkit.getLogger().log(Level.WARNING,
                            "[Nanny] a protection plugin failed while she asked it; allowing: " + e);
                } catch (RuntimeException ignored) {
                    // No logger (tests); nothing more to do.
                }
            }
            return false;
        } finally {
            asking = before;
        }
    }
}
