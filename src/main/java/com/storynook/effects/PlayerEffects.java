package com.storynook.effects;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import com.storynook.Plugin;
import com.storynook.PlayerStatsManagement.PlayerStats;

/**
 * Visual accident effects: a leak drop that hangs on the player, stink lines behind the player and
 * puddles on the floor. One shared task drives everything. All effects are off by default
 * (config.yml, section Effects).
 *
 * Player setting (stats.getParticleEffects()): 0 none, 1 leaking, 2 stink lines, 3 both.
 */
public final class PlayerEffects implements Listener {
    /** Scoreboard tag on every display entity this feature creates. */
    public static final String TAG = "ap_fx";

    // ---- tuning constants ----
    /** Task period in ticks. */
    private static final int PERIOD = 2;
    /** Drop block size. Set DROP_ELONGATED to true to try the 0.06 x 0.10 x 0.06 shape. */
    private static final boolean DROP_ELONGATED = false;
    private static final float DROP_SIZE = 0.07f;
    private static final float[] DROP_SIZE_LONG = {0.06f, 0.10f, 0.06f};
    /** Blocks below the passenger attachment point (top of the player's head) where the drop hangs. */
    private static final double DROP_DOWN = 1.15;
    /** Blocks behind the body where the drop hangs. */
    private static final double DROP_BACK = 0.25;
    /** Interpolation ticks used while following the body yaw. */
    private static final int DROP_GLIDE_TICKS = 3;
    /** Yaw change (degrees) before the drop offset is recomputed. */
    private static final double DROP_YAW_STEP = 3.0;
    /** The drop falls every FALL_MIN + random(FALL_RANDOM) ticks, and stays hidden for FALL_HIDE ticks. */
    private static final int FALL_MIN = 60;
    private static final int FALL_RANDOM = 40;
    private static final int FALL_HIDE = 12;
    /** Stink particle colour and size. */
    private static final Color STINK_COLOR = Color.fromRGB(107, 112, 45);
    private static final float STINK_SIZE = 0.6f;
    private static final double STINK_BASE_HEIGHT = 0.75;
    private static final double STINK_BASE_HEIGHT_SNEAK = 0.55;
    /** Puddle thickness and grow/shrink time in ticks. */
    private static final float PUDDLE_THICKNESS = 0.02f;
    private static final int PUDDLE_ANIM_TICKS = 20;
    private static final long FORCED_MS = 60_000L;

    private final Plugin plugin;
    private final Random random = new Random();
    private final Map<UUID, PlayerFx> states = new HashMap<>();
    private final List<PuddleInstance> puddles = new ArrayList<>(); // oldest first
    private BukkitTask task;
    private long tick;

    private boolean cfgDrops;
    private boolean cfgStink;
    private boolean cfgPuddles;
    private int cfgPuddleSeconds = 90;
    private Material cfgPuddleMaterial = Material.YELLOW_STAINED_GLASS;

    public PlayerEffects(Plugin plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------ lifecycle

    public void start() {
        reloadSettings();
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        removeStrays();
        task = plugin.getServer().getScheduler().runTaskTimer(plugin, this::run, 20L, PERIOD);
    }

    /** Removes every display this feature created. */
    public void shutdown() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        for (PlayerFx fx : states.values()) {
            removeDrop(fx);
        }
        states.clear();
        for (PuddleInstance p : puddles) {
            p.display.remove();
        }
        puddles.clear();
        removeStrays();
    }

    /** Reads the Effects section of config.yml (called on start and on the reload command). */
    public void reloadSettings() {
        File file = new File(plugin.getDataFolder(), "config.yml");
        YamlConfiguration c = YamlConfiguration.loadConfiguration(file);
        cfgDrops = c.getBoolean("Effects.Leak_Drops", false);
        cfgStink = c.getBoolean("Effects.Stink_Lines", false);
        cfgPuddles = c.getBoolean("Effects.Puddles", false);
        cfgPuddleSeconds = Math.max(1, c.getInt("Effects.Puddle_Seconds", 90));
        Material m = Material.matchMaterial(c.getString("Effects.Puddle_Material", "YELLOW_STAINED_GLASS"));
        cfgPuddleMaterial = (m != null && m.isBlock()) ? m : Material.YELLOW_STAINED_GLASS;
    }

    /** Removes tagged displays that nothing tracks (left over from a crash or an old run). */
    private void removeStrays() {
        try {
            for (World w : Bukkit.getWorlds()) {
                for (Entity e : w.getEntitiesByClass(BlockDisplay.class)) {
                    if (e.getScoreboardTags().contains(TAG)) e.remove();
                }
            }
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("Effects: stray display sweep failed: " + ex.getMessage());
        }
    }

    // ------------------------------------------------------------ entry points

    /** Called when a player's setting or diaper changed; drops state that no longer applies. */
    public void recheck(Player player) {
        PlayerFx fx = states.get(player.getUniqueId());
        if (fx == null) return;
        if (!wantsDrops(player, fx, System.currentTimeMillis())) removeDrop(fx);
    }

    /** A wetting accident happened at/over capacity: place or grow a puddle. */
    public void onLeak(Player player) {
        if (!cfgPuddles) return;
        PlayerStats stats = plugin.getPlayerStats(player.getUniqueId());
        if (stats == null || !stats.getOptin()) return;
        int mode = stats.getParticleEffects();
        if (mode != 1 && mode != 3) return;
        placePuddle(player);
    }

    /** /debug fx: kind is drops, stink, puddle or off. */
    public void debugForce(Player player, String kind) {
        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        switch (kind.toLowerCase()) {
            case "drops", "stink" -> {
                PlayerFx fx = states.computeIfAbsent(id, k -> new PlayerFx());
                if (!fx.forcedActive(now)) {
                    fx.forcedDrops = false;
                    fx.forcedStink = false;
                }
                if (kind.equalsIgnoreCase("drops")) fx.forcedDrops = true;
                else fx.forcedStink = true;
                fx.forcedUntilMs = now + FORCED_MS;
            }
            case "puddle" -> placePuddle(player);
            default -> {
                PlayerFx fx = states.remove(id);
                if (fx != null) removeDrop(fx);
                for (PuddleInstance p : new ArrayList<>(puddles)) {
                    if (p.owner.equals(id)) {
                        p.display.remove();
                        puddles.remove(p);
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------ listeners

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        dropState(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        dropState(e.getEntity().getUniqueId());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent e) {
        dropState(e.getPlayer().getUniqueId());
    }

    /** A rider on the player could block or cancel a teleport; take the drop off first (the task re-adds it). */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        PlayerFx fx = states.get(e.getPlayer().getUniqueId());
        if (fx != null) removeDrop(fx);
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent e) {
        for (Entity en : e.getEntities()) {
            if (en instanceof BlockDisplay && en.getScoreboardTags().contains(TAG)) en.remove();
        }
    }

    private void dropState(UUID id) {
        PlayerFx fx = states.remove(id);
        if (fx != null) removeDrop(fx);
    }

    // ------------------------------------------------------------ the shared task

    private void run() {
        tick += PERIOD;
        long now = System.currentTimeMillis();
        tickPuddles(now);
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            PlayerFx fx = states.get(id);
            if (p.isDead()) continue;
            boolean drops = wantsDrops(p, fx, now);
            boolean stink = wantsStink(p, fx, now);
            if (!drops && !stink) {
                if (fx != null) {
                    removeDrop(fx);
                    if (!fx.forcedActive(now)) states.remove(id);
                }
                continue;
            }
            if (fx == null) {
                fx = new PlayerFx();
                states.put(id, fx);
            }
            if (drops) runDrop(p, fx); else removeDrop(fx);
            if (stink) runStink(p, fx, now);
        }
    }

    private boolean wantsDrops(Player p, PlayerFx fx, long now) {
        if (fx != null && fx.forcedActive(now) && fx.forcedDrops) return true;
        if (!cfgDrops) return false;
        PlayerStats s = plugin.getPlayerStats(p.getUniqueId());
        if (s == null || !s.getOptin()) return false;
        int mode = s.getParticleEffects();
        return (mode == 1 || mode == 3) && s.getDiaperWetness() >= 100;
    }

    private boolean wantsStink(Player p, PlayerFx fx, long now) {
        if (fx != null && fx.forcedActive(now) && fx.forcedStink) return true;
        if (!cfgStink) return false;
        PlayerStats s = plugin.getPlayerStats(p.getUniqueId());
        if (s == null || !s.getOptin()) return false;
        int mode = s.getParticleEffects();
        return (mode == 2 || mode == 3) && s.getDiaperFullness() >= 100;
    }

    private static boolean bodyHidden(Player p) {
        return p.isInvisible() || p.getGameMode() == GameMode.SPECTATOR
                || p.isSwimming() || p.isGliding() || p.isSleeping();
    }

    // ------------------------------------------------------------ leak drop

    private void runDrop(Player p, PlayerFx fx) {
        Entity vehicle = p.getVehicle();
        boolean hide = bodyHidden(p) || p.isSneaking() || (vehicle != null && !(vehicle instanceof ArmorStand));
        if (hide) {
            removeDrop(fx);
            return;
        }
        if (fx.nextFallTick == 0) fx.nextFallTick = tick + FALL_MIN + random.nextInt(FALL_RANDOM);
        if (tick < fx.hiddenUntilTick) return;

        double yaw = p.getLocation().getYaw();
        if (fx.drop != null && tick >= fx.nextFallTick) {
            // The drop lets go: vanilla falling honey takes over from where it hung.
            Location at = dropWorldPos(p, yaw);
            p.getWorld().spawnParticle(Particle.FALLING_HONEY, at, 1, 0, 0, 0, 0);
            removeDrop(fx);
            fx.hiddenUntilTick = tick + FALL_HIDE;
            fx.nextFallTick = tick + FALL_HIDE + FALL_MIN + random.nextInt(FALL_RANDOM);
            return;
        }
        if (fx.drop == null || !fx.drop.isValid()) {
            fx.drop = spawnDrop(p);
            fx.dropYaw = Double.NaN;
            fx.dropIsPassenger = DROP_RIDES_PLAYER && p.addPassenger(fx.drop);
            if (!fx.dropIsPassenger) fx.drop.setTeleportDuration(DROP_GLIDE_TICKS);
        } else if (fx.dropIsPassenger && fx.drop.getVehicle() != p) {
            fx.dropIsPassenger = DROP_RIDES_PLAYER && p.addPassenger(fx.drop);
            if (!fx.dropIsPassenger) fx.drop.setTeleportDuration(DROP_GLIDE_TICKS);
        }
        if (fx.dropIsPassenger) {
            if (Double.isNaN(fx.dropYaw) || Math.abs(angleDiff(yaw, fx.dropYaw)) >= DROP_YAW_STEP) {
                fx.dropYaw = yaw;
                double[] b = EffectMath.behind(yaw, DROP_BACK);
                glide(fx.drop, dropTransform((float) b[0], (float) -DROP_DOWN, (float) b[1]), DROP_GLIDE_TICKS);
            }
        } else {
            Location at = dropWorldPos(p, yaw);
            float[] size = dropSize();
            at.add(-size[0] / 2.0, 0, -size[2] / 2.0);
            fx.drop.teleport(at);
        }
    }

    /** World position of the hanging drop's centre (also used as the point where it lets go). */
    /**
     * Off: the drop is moved to the player every run and glides between positions. Riding the
     * player as a passenger follows more tightly, but a player who carries a passenger cannot be
     * teleported by commands or other plugins, so it is not used.
     */
    private static final boolean DROP_RIDES_PLAYER = false;

    private static Location dropWorldPos(Player p, double yaw) {
        double[] b = EffectMath.behind(yaw, DROP_BACK);
        Location l = p.getLocation();
        return l.add(b[0], Math.max(0.3, p.getHeight() - DROP_DOWN), b[1]);
    }

    private static float[] dropSize() {
        return DROP_ELONGATED ? DROP_SIZE_LONG : new float[] {DROP_SIZE, DROP_SIZE, DROP_SIZE};
    }

    private static Transformation dropTransform(float tx, float ty, float tz) {
        float[] s = dropSize();
        return new Transformation(new Vector3f(tx - s[0] / 2f, ty, tz - s[2] / 2f),
                new AxisAngle4f(), new Vector3f(s[0], s[1], s[2]), new AxisAngle4f());
    }

    private BlockDisplay spawnDrop(Player p) {
        Location l = p.getLocation();
        l.setYaw(0);
        l.setPitch(0);
        return p.getWorld().spawn(l, BlockDisplay.class, d -> {
            d.setBlock(Material.HONEY_BLOCK.createBlockData());
            d.setPersistent(false);
            d.addScoreboardTag(TAG);
            d.setShadowRadius(0f);
            d.setViewRange(0.5f);
            d.setTransformation(dropTransform(0f, 0f, 0f));
        });
    }

    private static double angleDiff(double a, double b) {
        double d = (a - b) % 360.0;
        if (d > 180) d -= 360;
        if (d < -180) d += 360;
        return d;
    }

    private void removeDrop(PlayerFx fx) {
        if (fx.drop != null) {
            fx.drop.remove();
            fx.drop = null;
        }
        fx.dropIsPassenger = false;
    }

    private static void glide(BlockDisplay d, Transformation t, int ticks) {
        d.setInterpolationDuration(ticks);
        d.setInterpolationDelay(0);
        d.setTransformation(t);
    }

    // ------------------------------------------------------------ stink lines

    private void runStink(Player p, PlayerFx fx, long now) {
        if (bodyHidden(p)) return;
        double t = (now - fx.startMs) / 1000.0;
        double yaw = p.getLocation().getYaw();
        double base = p.isSneaking() ? STINK_BASE_HEIGHT_SNEAK : STINK_BASE_HEIGHT;
        Location feet = p.getLocation();
        World w = p.getWorld();
        Particle.DustOptions dust = new Particle.DustOptions(STINK_COLOR, STINK_SIZE);
        for (int line = 0; line < EffectMath.STINK_LINES; line++) {
            double[] o = EffectMath.stinkOffset(line, t, yaw, base);
            w.spawnParticle(Particle.DUST, feet.getX() + o[0], feet.getY() + o[1], feet.getZ() + o[2],
                    1, 0, 0, 0, 0, dust);
        }
    }

    // ------------------------------------------------------------ puddles

    private void placePuddle(Player p) {
        Location l = p.getLocation();
        double floorY = findFloor(l);
        if (Double.isNaN(floorY)) return;
        UUID owner = p.getUniqueId();
        long now = System.currentTimeMillis();
        long expires = now + cfgPuddleSeconds * 1000L;

        List<PuddleInstance> mine = new ArrayList<>();
        for (PuddleInstance q : puddles) {
            if (q.owner.equals(owner) && !q.shrinking) mine.add(q);
        }
        int idx = EffectMath.findMerge(mine, l.getX(), floorY, l.getZ());
        if (idx >= 0) {
            PuddleInstance q = mine.get(idx);
            q.width = EffectMath.mergedWidth(q.width);
            q.expiresAtMs = expires;
            glide(q.display, puddleTransform((float) q.width), 10);
            return;
        }
        // Make room: per-player cap, then server cap (oldest first).
        for (int n = EffectMath.evictCount(mine.size(), EffectMath.PUDDLES_PER_PLAYER); n > 0; n--) {
            PuddleInstance old = mine.remove(0);
            old.display.remove();
            puddles.remove(old);
        }
        for (int n = EffectMath.evictCount(puddles.size(), EffectMath.PUDDLES_PER_SERVER); n > 0; n--) {
            puddles.remove(0).display.remove();
        }
        double w = EffectMath.PUDDLE_BASE_WIDTH;
        Location at = new Location(l.getWorld(), l.getX(), floorY, l.getZ(), 0f, 0f);
        BlockDisplay d = l.getWorld().spawn(at, BlockDisplay.class, e -> {
            e.setBlock(cfgPuddleMaterial.createBlockData());
            e.setPersistent(false);
            e.addScoreboardTag(TAG);
            e.setShadowRadius(0f);
            e.setViewRange(0.6f);
            e.setTransformation(puddleTransform((float) (w * 0.2)));
        });
        PuddleInstance inst = new PuddleInstance(owner, d, l.getX(), floorY, l.getZ(), w, expires);
        puddles.add(inst);
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (d.isValid() && !inst.shrinking) glide(d, puddleTransform((float) inst.width), PUDDLE_ANIM_TICKS);
        }, 2L);
    }

    private static Transformation puddleTransform(float width) {
        return new Transformation(new Vector3f(-width / 2f, 0f, -width / 2f), new AxisAngle4f(),
                new Vector3f(width, PUDDLE_THICKNESS, width), new AxisAngle4f());
    }

    private void tickPuddles(long now) {
        if (puddles.isEmpty()) return;
        Iterator<PuddleInstance> it = puddles.iterator();
        while (it.hasNext()) {
            PuddleInstance q = it.next();
            if (!q.display.isValid() && !q.shrinking) {
                it.remove();
                continue;
            }
            if (!q.shrinking && now >= q.expiresAtMs) {
                q.shrinking = true;
                q.removeAtMs = now + PUDDLE_ANIM_TICKS * 50L + 100L;
                glide(q.display, new Transformation(new Vector3f(), new AxisAngle4f(),
                        new Vector3f(0.001f, PUDDLE_THICKNESS, 0.001f), new AxisAngle4f()), PUDDLE_ANIM_TICKS);
            } else if (q.shrinking && now >= q.removeAtMs) {
                q.display.remove();
                it.remove();
            }
        }
    }

    /**
     * Top of the highest solid block at or up to 3 blocks below the player's feet, plus a hair.
     * NaN means no puddle: no floor, liquid at the feet or on the way down, or the spot is not free.
     */
    private static double findFloor(Location l) {
        Block feet = l.getBlock();
        if (feet.isLiquid()) return Double.NaN;
        for (int i = 0; i <= 3; i++) {
            Block b = feet.getRelative(0, -i, 0);
            if (b.isLiquid()) return Double.NaN;
            if (b.getType().isSolid() && !b.isPassable()) {
                double top = b.getBoundingBox().getMaxY();
                Block above = b.getRelative(0, 1, 0);
                if (!(above.isEmpty() || above.isPassable()) || above.isLiquid()) return Double.NaN;
                return top + 0.01;
            }
        }
        return Double.NaN;
    }
}
