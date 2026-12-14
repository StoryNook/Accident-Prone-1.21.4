package com.storynook.nanny;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import com.storynook.Plugin;
import com.storynook.debug.TestEvents;

/**
 * Floating "what am I out of?" icon shown above a Nanny's head.
 *
 * <p>When a care task bails out because the Nanny has no diapers / food / water
 * left, {@link NannyCareEngine#warnLowSupplies} asks this class to float a small
 * {@link ItemDisplay} above her head so players can see at a glance what to
 * bring her. The icon is removed again as soon as she is restocked, when it
 * expires, or when she is despawned.
 *
 * <p>Every method here is main-thread only (the care engine's repeating tasks
 * and the task classes that call them both run on the server thread), so no
 * locking is done. Nothing in this class ever throws: entity work is wrapped in
 * try/catch and the entry is dropped on failure.
 */
public final class NannyNeedIcon {

    /** Scoreboard tag added to every icon so it can be found / cleaned up. */
    public static final String TAG = "accidentprone.nannyicon";

    /** How long an icon stays up before it is cleared automatically. */
    static final long SHOW_MS = 20_000L;

    /** Vertical offset above the Nanny's feet (her height + this). */
    private static final float HOVER_OFFSET = 0.6f;

    /** Uniform scale of the floating icon. */
    private static final float SCALE = 0.6f;

    private final Plugin plugin;

    /** nannyUUID → the icon currently floating above that Nanny. */
    private final Map<UUID, Need> needs = new HashMap<>();

    public NannyNeedIcon(Plugin plugin) {
        this.plugin = plugin;
    }

    // -------------------------------------------------------------------------
    // Pure helpers
    // -------------------------------------------------------------------------

    /**
     * The material used for the "out of" icon of the given supply kind.
     *
     * @param kind {@code diapers}, {@code food} or {@code water}
     * @return the icon material, or {@code null} for anything unknown / null
     */
    public static Material iconMaterial(String kind) {
        if (kind == null) return null;
        switch (kind) {
            case "diapers": return Material.SLIME_BALL;
            case "food":    return Material.BREAD;
            case "water":   return Material.POTION;
            default:        return null;
        }
    }

    /**
     * The item stack floated inside the icon (the plugin's own item where one
     * exists, so the icon matches what the Nanny actually consumes).
     *
     * @param kind {@code diapers}, {@code food} or {@code water}
     * @return the icon item, or {@code null} for anything unknown / null
     */
    static ItemStack iconItem(String kind) {
        if (kind == null) return null;
        switch (kind) {
            case "diapers":
                return com.storynook.items.underwear.Diaper();
            case "food":
                return new ItemStack(Material.BREAD);
            case "water": {
                ItemStack potion = new ItemStack(Material.POTION);
                org.bukkit.inventory.meta.PotionMeta pm =
                        (org.bukkit.inventory.meta.PotionMeta) potion.getItemMeta();
                if (pm != null) {
                    pm.setBasePotionType(org.bukkit.potion.PotionType.WATER);
                    potion.setItemMeta(pm);
                }
                return potion;
            }
            default:
                return null;
        }
    }

    // -------------------------------------------------------------------------
    // Public surface
    // -------------------------------------------------------------------------

    /**
     * Shows (or refreshes) the "out of {@code kind}" icon above the Nanny's head.
     * Does nothing when the kind is unknown or the Nanny has no live entity.
     *
     * @param nanny the Nanny to float the icon above
     * @param kind  {@code diapers}, {@code food} or {@code water}
     */
    public void show(NannyEntity nanny, String kind) {
        if (nanny == null || iconMaterial(kind) == null) return;
        try {
            org.bukkit.entity.Entity npc = nanny.getNpcEntity();
            Location here = nanny.getLocation();
            if (npc == null || here == null) return;

            UUID id = nannyId(nanny);
            if (id == null) return;

            Need need = needs.get(id);
            boolean kindChanged = need != null && !kind.equals(need.kind);
            if (need != null && (need.display == null || need.display.isDead() || kindChanged)) {
                removeDisplay(need);
                needs.remove(id);
                need = null;
            }

            if (need == null) {
                Location iconLoc = iconLocation(here, npc);
                if (iconLoc == null) return;
                final ItemStack icon = iconItem(kind);
                ItemDisplay display = iconLoc.getWorld().spawn(iconLoc, ItemDisplay.class, d -> {
                    if (icon != null) d.setItemStack(icon);
                    d.setBillboard(Display.Billboard.CENTER);
                    d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.GUI);
                    d.setPersistent(false);
                    d.setBrightness(new Display.Brightness(15, 15));
                    d.setTeleportDuration(3);
                    d.addScoreboardTag(TAG);
                    d.setTransformation(new Transformation(
                            new Vector3f(),
                            new AxisAngle4f(),
                            new Vector3f(SCALE, SCALE, SCALE),
                            new AxisAngle4f()));
                });
                need = new Need(nanny, kind, System.currentTimeMillis() + SHOW_MS, display);
                needs.put(id, need);
                if (TestEvents.isEnabled()) {
                    TestEvents.event("nanny_need", "-", "kind", kind, "state", "shown");
                }
            } else {
                need.kind = kind;
                need.expiresAt = System.currentTimeMillis() + SHOW_MS;
            }

        } catch (RuntimeException e) {
            // Never let a display hiccup break the care loop.
            UUID id = safeId(nanny);
            if (id != null) needs.remove(id);
        }
    }

    /**
     * Keeps every live icon glued to its Nanny's head and clears the ones that
     * expired, whose display died, or whose Nanny is gone.
     */
    public void follow() {
        if (needs.isEmpty()) return;
        Iterator<Map.Entry<UUID, Need>> it = needs.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Need> entry = it.next();
            Need need = entry.getValue();
            try {
                boolean expired = System.currentTimeMillis() >= need.expiresAt;
                boolean displayGone = need.display == null || need.display.isDead();
                org.bukkit.entity.Entity npc =
                        need.nanny != null ? need.nanny.getNpcEntity() : null;
                Location here = need.nanny != null ? need.nanny.getLocation() : null;
                if (expired || displayGone || npc == null || here == null) {
                    removeDisplay(need);
                    it.remove();
                    logCleared();
                    continue;
                }
                Location iconLoc = iconLocation(here, npc);
                if (iconLoc == null) {
                    removeDisplay(need);
                    it.remove();
                    logCleared();
                    continue;
                }
                need.display.teleport(iconLoc);
            } catch (RuntimeException e) {
                removeDisplay(need);
                it.remove();
                logCleared();
            }
        }
    }

    /**
     * Removes the icon for the given Nanny, if any.
     *
     * @param nannyId the Nanny's UUID
     */
    public void clear(UUID nannyId) {
        if (nannyId == null) return;
        Need need = needs.remove(nannyId);
        if (need == null) return;
        removeDisplay(need);
        logCleared();
    }

    /** Removes every floating icon. */
    public void clearAll() {
        if (needs.isEmpty()) return;
        for (Need need : needs.values()) {
            removeDisplay(need);
        }
        int removed = needs.size();
        needs.clear();
        for (int i = 0; i < removed; i++) {
            logCleared();
        }
    }

    /**
     * @param nannyId the Nanny's UUID
     * @return {@code true} when an icon is currently floating above her
     */
    public boolean isShowing(UUID nannyId) {
        if (nannyId == null) return false;
        Need need = needs.get(nannyId);
        return need != null && need.display != null && !need.display.isDead();
    }

    /**
     * @param nannyId the Nanny's UUID
     * @return the kind currently shown ({@code diapers} / {@code food} /
     *         {@code water}), or {@code null} when nothing is shown
     */
    public String kindFor(UUID nannyId) {
        if (nannyId == null) return null;
        Need need = needs.get(nannyId);
        if (need == null || need.display == null || need.display.isDead()) return null;
        return need.kind;
    }

    // -------------------------------------------------------------------------
    // Internals
    // -------------------------------------------------------------------------

    /** The Nanny's UUID, falling back to the data object's id. */
    private UUID nannyId(NannyEntity nanny) {
        if (nanny == null) return null;
        NannyData data = nanny.getData();
        return data != null ? data.getNannyUUID() : null;
    }

    /** Same as {@link #nannyId(NannyEntity)} but never throws. */
    private UUID safeId(NannyEntity nanny) {
        try {
            return nannyId(nanny);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The icon's location: the Nanny's location, raised above her head. */
    private Location iconLocation(Location here, org.bukkit.entity.Entity npc) {
        if (here == null || here.getWorld() == null) return null;
        double height = 1.8D;
        try {
            if (npc != null) height = npc.getHeight();
        } catch (RuntimeException ignored) {
            // Fall back to a player-ish height.
        }
        return here.clone().add(0.0D, height + (double) HOVER_OFFSET, 0.0D);
    }

    /** Removes the display entity, ignoring any failure. */
    private void removeDisplay(Need need) {
        if (need == null || need.display == null) return;
        try {
            if (!need.display.isDead()) {
                need.display.remove();
            }
        } catch (RuntimeException ignored) {
            // Best effort only.
        }
        need.display = null;
    }

    private void logCleared() {
        if (TestEvents.isEnabled()) {
            TestEvents.event("nanny_need", "-", "state", "cleared");
        }
    }

    /** One Nanny's floating icon. */
    private static final class Need {
        final NannyEntity nanny;
        String kind;
        long expiresAt;
        ItemDisplay display;

        Need(NannyEntity nanny, String kind, long expiresAt, ItemDisplay display) {
            this.nanny = nanny;
            this.kind = kind;
            this.expiresAt = expiresAt;
            this.display = display;
        }
    }
}