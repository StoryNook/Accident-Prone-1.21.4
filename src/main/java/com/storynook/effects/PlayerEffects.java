package com.storynook.effects;

import java.io.File;
import java.lang.reflect.Method;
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
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import net.md_5.bungee.api.ChatColor;

import com.storynook.Plugin;
import com.storynook.PlayerStatsManagement.PlayerStats;
import com.storynook.nanny.Protection;

/**
 * Visual accident effects: a leak drop that hangs behind a player who stands still (and drips straight
 * down while the player moves), stink lines behind the player and puddles on the floor. One shared task drives everything. All effects are off by default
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
    /** Blocks below the top of the player's head where the drop hangs. */
    private static final double DROP_DOWN = 1.10;
    /** Blocks behind the body centre where the drops hang. Negative = in front: on the front of the thighs, at the leg holes. */
    private static final double DROP_BACK = -0.14;
    /** Blocks behind the body centre where drips start while moving: between the legs, a little to the front. */
    private static final double DRIP_BACK = -0.05;
    /** While moving, one falling-honey drip every DRIP_MOVING_MIN + random(DRIP_MOVING_RANDOM) ticks (1.2 to 2.2 s). */
    private static final int DRIP_MOVING_MIN = 24;
    private static final int DRIP_MOVING_RANDOM = 21;
    /** While standing still, each drop hangs FALL_MIN + random(FALL_RANDOM) ticks before it lets go (2 to 5 s). */
    private static final int FALL_MIN = 40;
    private static final int FALL_RANDOM = 60;
    /** Up to this many drops hang at once; a new one appears NEXT_DROP_MIN + random(NEXT_DROP_RANDOM) ticks after the last (0.5 to 2.5 s). */
    private static final int DROPS_MAX = 3;
    private static final int NEXT_DROP_MIN = 10;
    private static final int NEXT_DROP_RANDOM = 40;
    /** Each drop hangs up to this far left or right of the middle, so several can be told apart. */
    private static final double DROP_SIDE_SPREAD = 0.21;
    /** Stink particle colour and size. */
    private static final Color STINK_COLOR = Color.fromRGB(107, 112, 45);
    private static final float STINK_SIZE = 0.6f;
    private static final double STINK_BASE_HEIGHT = 0.75;
    private static final double STINK_BASE_HEIGHT_SNEAK = 0.55;
    /**
     * The one character each "lines" stink line shows (Minecraft's built-in font, no resource pack).
     * Alternatives to try in game: "\u2E3E" (wiggly vertical line, default), "\u2307" (wavy line),
     * "\u2240" (wreath product). Never use the section sign: it is a formatting code.
     */
    private static final String STINK_GLYPH = "\u2E3E";
    /** Olive text colour of the lines (same colour as the dust). */
    private static final String STINK_LINE_COLOR = "#6B702D";
    /** Text display scale at spawn and after the rise. */
    private static final float LINE_SCALE_START = 1.4f;
    private static final float LINE_SCALE_END = 2.3f;
    /** Blocks a line climbs while it lives. */
    private static final float LINE_RISE = 0.9f;
    /** Interpolation ticks of the rise. */
    private static final int LINE_RISE_TICKS = 30;
    /** Puddle thickness and grow/shrink time in ticks. */
    private static final float PUDDLE_THICKNESS = 0.02f;
    private static final int PUDDLE_ANIM_TICKS = 20;
    /** Ticks between checks for rain and running water on each puddle. */
    private static final int WEATHER_TICKS = 40;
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
    /** true: "lines" style (default); false: "dust" particles. */
    private boolean cfgStinkLines = true;
    private long puddleSerial;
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
            removeAll(fx);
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
        cfgStinkLines = !"dust".equalsIgnoreCase(c.getString("Effects.Stink_Style", "lines"));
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
                for (Entity e : w.getEntitiesByClass(TextDisplay.class)) {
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
        long now = System.currentTimeMillis();
        if (!wantsDrops(player, fx, now)) removeDrop(fx);
        if (!wantsStink(player, fx, now)) removeLines(fx);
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

    /** /debug fx: kind is drops, stink, puddle or off. style ("dust" or "lines", may be null) applies to stink only. */
    public void debugForce(Player player, String kind, String style) {
        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        switch (kind.toLowerCase()) {
            case "drops", "stink" -> {
                PlayerFx fx = states.computeIfAbsent(id, k -> new PlayerFx());
                if (!fx.forcedActive(now)) {
                    fx.forcedDrops = false;
                    fx.forcedStink = false;
                    fx.forcedStyle = null;
                }
                if (kind.equalsIgnoreCase("drops")) {
                    fx.forcedDrops = true;
                } else {
                    fx.forcedStink = true;
                    fx.forcedStyle = style == null ? null : style.toLowerCase();
                }
                fx.forcedUntilMs = now + FORCED_MS;
            }
            case "puddle" -> placePuddle(player);
            default -> {
                PlayerFx fx = states.remove(id);
                if (fx != null) removeAll(fx);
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

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent e) {
        for (Entity en : e.getEntities()) {
            if ((en instanceof BlockDisplay || en instanceof TextDisplay) && en.getScoreboardTags().contains(TAG)) en.remove();
        }
    }

    private void dropState(UUID id) {
        PlayerFx fx = states.remove(id);
        if (fx != null) removeAll(fx);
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
                    removeAll(fx);
                    if (!fx.forcedActive(now)) states.remove(id);
                }
                continue;
            }
            if (fx == null) {
                fx = new PlayerFx();
                states.put(id, fx);
            }
            if (drops) {
                runDrop(p, fx);
            } else {
                removeDrop(fx);
                fx.resetTrack();
            }
            if (stink) runStink(p, fx, now); else removeLines(fx);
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

    /** Paper's LivingEntity#getBodyYaw(), looked up once by reflection (the compile API is spigot-api). */
    private static final Method BODY_YAW = findBodyYaw();

    private static Method findBodyYaw() {
        try {
            return LivingEntity.class.getMethod("getBodyYaw");
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** Direction the body faces (not the head); falls back to the location yaw when Paper's method is absent. */
    public static double bodyYaw(Player p) {
        if (BODY_YAW != null) {
            try {
                return ((Number) BODY_YAW.invoke(p)).doubleValue();
            } catch (ReflectiveOperationException | RuntimeException e) {
                // fall through
            }
        }
        return p.getLocation().getYaw();
    }

    // ------------------------------------------------------------ leak drop

    /**
     * The hanging drop is shown only while the player stands still. While moving, a falling-honey
     * particle drips from the hip spot every second or two instead (it falls and stays where it landed).
     */
    private void runDrop(Player p, PlayerFx fx) {
        Location loc = p.getLocation();
        double moved = fx.track(loc.getX(), loc.getZ());
        Entity vehicle = p.getVehicle();
        boolean hide = bodyHidden(p) || p.isSneaking() || (vehicle != null && !(vehicle instanceof ArmorStand));
        if (hide) {
            removeDrop(fx);
            return;
        }
        if (!EffectMath.isStill(moved, p.isOnGround())) {
            // Moving: take the drop away at once (no particle) and drip directly.
            removeDrop(fx);
            fx.nextDropTick = 0;
            if (fx.nextDripTick == 0) {
                fx.nextDripTick = tick + DRIP_MOVING_MIN + random.nextInt(DRIP_MOVING_RANDOM);
            } else if (tick >= fx.nextDripTick) {
                p.getWorld().spawnParticle(Particle.FALLING_HONEY, dropWorldPos(p, bodyYaw(p), DRIP_BACK), 1, 0, 0, 0, 0);
                fx.nextDripTick = tick + DRIP_MOVING_MIN + random.nextInt(DRIP_MOVING_RANDOM);
            }
            return;
        }
        fx.nextDripTick = 0;
        // Each hanging drop lets go on its own timer: vanilla falling honey takes over from where it hung.
        Iterator<PlayerFx.Drop> it = fx.drops.iterator();
        while (it.hasNext()) {
            PlayerFx.Drop d = it.next();
            if (!d.display.isValid()) {
                it.remove();
            } else if (tick >= d.fallTick) {
                p.getWorld().spawnParticle(Particle.FALLING_HONEY, d.at, 1, 0, 0, 0, 0);
                d.display.remove();
                it.remove();
            }
        }
        // A new one appears on a random timer, so one, two or three hang at once.
        if (fx.nextDropTick == 0) fx.nextDropTick = tick; // the first one at once
        if (fx.drops.size() < DROPS_MAX && tick >= fx.nextDropTick) {
            double yaw = bodyYaw(p);
            Location at = dropWorldPos(p, yaw, DROP_BACK);
            double dk = size(p);
            double[] side = EffectMath.right(yaw, (random.nextDouble() * 2 - 1) * DROP_SIDE_SPREAD * dk);
            at.add(side[0], (random.nextDouble() - 0.5) * 0.08 * dk, side[1]);
            fx.drops.add(new PlayerFx.Drop(spawnDrop(p, at.clone()), at,
                    tick + FALL_MIN + random.nextInt(FALL_RANDOM)));
            fx.nextDropTick = tick + NEXT_DROP_MIN + random.nextInt(NEXT_DROP_RANDOM);
        }
    }

    /** World position of the hanging drop's centre (also where it lets go and where drips start). */
    private static Location dropWorldPos(Player p, double yaw, double back) {
        double k = size(p);
        double[] b = EffectMath.behind(yaw, back * k);
        Location l = p.getLocation();
        return l.add(b[0], Math.max(0.3 * k, p.getHeight() - DROP_DOWN * k), b[1]);
    }

    /** The player's size (1 = normal): everything drawn on them is scaled and placed by it. */
    private static double size(Player p) {
        double k = com.storynook.PlayerSize.of(p);
        return k > 0 ? k : 1.0;
    }

    private static float[] dropSize() {
        return DROP_ELONGATED ? DROP_SIZE_LONG : new float[] {DROP_SIZE, DROP_SIZE, DROP_SIZE};
    }

    /** Centres the block on the entity position horizontally. */
    private static Transformation dropTransform() {
        return dropTransform(1f);
    }

    private static Transformation dropTransform(float k) {
        float[] s = dropSize();
        s = new float[] {s[0] * k, s[1] * k, s[2] * k};
        return new Transformation(new Vector3f(-s[0] / 2f, -s[1] / 2f, -s[2] / 2f),
                new AxisAngle4f(), new Vector3f(s[0], s[1], s[2]), new AxisAngle4f());
    }

    private BlockDisplay spawnDrop(Player p, Location at) {
        at.setYaw(0);
        at.setPitch(0);
        return p.getWorld().spawn(at, BlockDisplay.class, d -> {
            d.setBlock(Material.HONEY_BLOCK.createBlockData());
            d.setPersistent(false);
            d.addScoreboardTag(TAG);
            d.setShadowRadius(0f);
            d.setViewRange(0.5f);
            d.setTransformation(dropTransform((float) size(p)));
        });
    }

    private void removeDrop(PlayerFx fx) {
        for (PlayerFx.Drop d : fx.drops) d.display.remove();
        fx.drops.clear();
    }

    private void removeLines(PlayerFx fx) {
        for (PlayerFx.Line l : fx.lines) l.display.remove();
        fx.lines.clear();
    }

    /** Every display of one player (quit, death, world change, shutdown, /debug fx off). */
    private void removeAll(PlayerFx fx) {
        removeDrop(fx);
        removeLines(fx);
    }

    private static void glide(BlockDisplay d, Transformation t, int ticks) {
        d.setInterpolationDuration(ticks);
        d.setInterpolationDelay(0);
        d.setTransformation(t);
    }

    // ------------------------------------------------------------ stink lines

    private void runStink(Player p, PlayerFx fx, long now) {
        boolean lines = fx.forcedActive(now) && fx.forcedStyle != null
                ? fx.forcedStyle.equals("lines") : cfgStinkLines;
        if (lines) {
            runStinkLines(p, fx);
            return;
        }
        removeLines(fx);
        if (bodyHidden(p)) return;
        double t = (now - fx.startMs) / 1000.0;
        double yaw = bodyYaw(p);
        double base = p.isSneaking() ? STINK_BASE_HEIGHT_SNEAK : STINK_BASE_HEIGHT;
        Location feet = p.getLocation();
        World w = p.getWorld();
        double k = size(p);
        Particle.DustOptions dust = new Particle.DustOptions(STINK_COLOR, (float) Math.max(0.25, STINK_SIZE * k));
        for (int line = 0; line < EffectMath.STINK_LINES; line++) {
            double[] o = EffectMath.stinkOffset(line, t, yaw, base);
            w.spawnParticle(Particle.DUST, feet.getX() + o[0] * k, feet.getY() + o[1] * k, feet.getZ() + o[2] * k,
                    1, 0, 0, 0, 0, dust);
        }
    }

    /** "lines" style: advance the live lines (rise, fade, remove), then maybe start a new one. */
    private void runStinkLines(Player p, PlayerFx fx) {
        final float k = (float) size(p);
        Iterator<PlayerFx.Line> it = fx.lines.iterator();
        while (it.hasNext()) {
            PlayerFx.Line l = it.next();
            int opacity = EffectMath.lineOpacity(tick - l.bornTick);
            if (!l.display.isValid() || opacity < 0) {
                l.display.remove();
                it.remove();
                continue;
            }
            if (!l.risen && tick > l.bornTick) {
                // Interpolation only runs when the transformation is set after the spawn tick.
                l.risen = true;
                l.display.setInterpolationDuration(LINE_RISE_TICKS);
                l.display.setInterpolationDelay(0);
                l.display.setTransformation(lineTransform((float) l.sway * k, LINE_RISE * k, LINE_SCALE_END * k));
            }
            if (opacity != l.opacity) {
                l.opacity = opacity;
                l.display.setTextOpacity((byte) opacity);
            }
        }
        if (bodyHidden(p) || fx.lines.size() >= EffectMath.LINE_MAX_PER_PLAYER || tick < fx.nextLineTick) return;

        long n = fx.lineCount++;
        fx.nextLineTick = EffectMath.nextLineDue(tick);
        double base = p.isSneaking() ? STINK_BASE_HEIGHT_SNEAK : STINK_BASE_HEIGHT;
        double yaw = bodyYaw(p);
        double[] b = EffectMath.behind(yaw, EffectMath.STINK_BEHIND * k);
        double[] r = EffectMath.right(yaw, EffectMath.lineSide(n) * k);
        Location feet = p.getLocation();
        Location at = new Location(feet.getWorld(), feet.getX() + b[0] + r[0], feet.getY() + base * k,
                feet.getZ() + b[1] + r[1], 0f, 0f);
        String text = ChatColor.of(STINK_LINE_COLOR) + STINK_GLYPH;
        TextDisplay d = at.getWorld().spawn(at, TextDisplay.class, e -> {
            e.setText(text);
            e.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            e.setDefaultBackground(false);
            e.setShadowed(false);
            e.setSeeThrough(false);
            e.setBillboard(Display.Billboard.VERTICAL);
            e.setBrightness(new Display.Brightness(15, 15));
            e.setPersistent(false);
            e.addScoreboardTag(TAG);
            e.setShadowRadius(0f);
            e.setViewRange(0.6f);
            e.setTransformation(lineTransform(0f, 0f, LINE_SCALE_START * k));
        });
        fx.lines.add(new PlayerFx.Line(d, tick, EffectMath.lineSway(n)));
    }

    private static Transformation lineTransform(float sway, float rise, float scale) {
        return new Transformation(new Vector3f(sway, rise, 0f), new AxisAngle4f(),
                new Vector3f(scale, scale, scale), new AxisAngle4f());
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
        // Each puddle sits a hair higher than the one before it, so overlapping ones do not flicker.
        double shown = floorY + EffectMath.puddleHeightOffset(puddleSerial++);
        Location at = new Location(l.getWorld(), l.getX(), shown, l.getZ(), 0f, 0f);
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
        boolean weather = tick % WEATHER_TICKS == 0;
        Iterator<PuddleInstance> it = puddles.iterator();
        while (it.hasNext()) {
            PuddleInstance q = it.next();
            if (!q.display.isValid() && !q.shrinking) {
                it.remove();
                continue;
            }
            if (!q.shrinking && now >= q.expiresAtMs) {
                startShrink(q, now);
            } else if (q.shrinking && now >= q.removeAtMs) {
                q.display.remove();
                it.remove();
            } else if (!q.shrinking && weather) {
                weatherPuddle(q, now);
            }
        }
    }

    /** The puddle shrinks to nothing and is removed when the animation is over. */
    private void startShrink(PuddleInstance q, long now) {
        q.shrinking = true;
        q.removeAtMs = now + PUDDLE_ANIM_TICKS * 50L + 100L;
        glide(q.display, new Transformation(new Vector3f(), new AxisAngle4f(),
                new Vector3f(0.001f, PUDDLE_THICKNESS, 0.001f), new AxisAngle4f()), PUDDLE_ANIM_TICKS);
    }

    /** Every two seconds: water running over a puddle takes it away at once, rain washes it away slowly. */
    private void weatherPuddle(PuddleInstance q, long now) {
        World w = q.display.getWorld();
        int bx = (int) Math.floor(q.x);
        int bz = (int) Math.floor(q.z);
        if (!w.isChunkLoaded(bx >> 4, bz >> 4)) return;
        Block at = w.getBlockAt(bx, (int) Math.floor(q.y + 0.05), bz);
        boolean wet = at.isLiquid()
                || (at.getBlockData() instanceof Waterlogged wl && wl.isWaterlogged());
        if (wet) {
            startShrink(q, now);
            return;
        }
        if (!EffectMath.rainReaches(w.hasStorm(), w.getHighestBlockYAt(bx, bz), q.y, at.getTemperature())) return;
        double next = EffectMath.rainedWidth(q.width);
        if (next < 0) {
            startShrink(q, now);
        } else {
            q.width = next;
            glide(q.display, puddleTransform((float) next), WEATHER_TICKS);
        }
    }

    /** A dry sponge placed next to puddles soaks them up and becomes a wet sponge. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSponge(BlockPlaceEvent e) {
        if (Protection.asking() || puddles.isEmpty()) return;
        Block b = e.getBlockPlaced();
        if (b.getType() != Material.SPONGE) return;
        long now = System.currentTimeMillis();
        boolean any = false;
        for (PuddleInstance q : puddles) {
            if (q.shrinking || !q.display.getWorld().equals(b.getWorld())) continue;
            if (!EffectMath.spongeReaches(b.getX() + 0.5, b.getY(), b.getZ() + 0.5, q.x, q.y, q.z)) continue;
            startShrink(q, now);
            any = true;
        }
        if (!any) return;
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (b.getType() == Material.SPONGE) b.setType(Material.WET_SPONGE);
        });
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
