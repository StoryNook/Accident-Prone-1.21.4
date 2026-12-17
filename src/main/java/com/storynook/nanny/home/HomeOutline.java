package com.storynook.nanny.home;

import java.util.ArrayList;
import java.util.List;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

import com.storynook.Plugin;
import com.storynook.nanny.NannyData;

/**
 * Shows one player the edge of a Nanny's home as a line of particles at their feet, for half a
 * minute. Only that player sees it, and only the part near them is drawn.
 */
public final class HomeOutline {

    private HomeOutline() {}

    static final int SECONDS = 30;
    static final double NEAR = 48.0;
    static final int MAX_POINTS = 700;

    /** The edge as straight pieces {x1, z1, x2, z2}: the grown area, or the square of the fixed radius. */
    public static List<int[]> pieces(NannyData data, HomeScanner scanner) {
        HomeArea area = scanner == null ? null : scanner.areaFor(data);
        if (area != null) return area.outline();
        List<int[]> out = new ArrayList<>();
        int hx = (int) Math.floor(data.getHomeX());
        int hz = (int) Math.floor(data.getHomeZ());
        int r = data.getHomeRadius();
        int x0 = hx - r, x1 = hx + r + 1, z0 = hz - r, z1 = hz + r + 1;
        out.add(new int[] {x0, z0, x1, z0});
        out.add(new int[] {x0, z1, x1, z1});
        out.add(new int[] {x0, z0, x0, z1});
        out.add(new int[] {x1, z0, x1, z1});
        return out;
    }

    public static void show(Plugin plugin, Player player, NannyData data, HomeScanner scanner) {
        if (plugin == null || player == null || data == null) return;
        final List<int[]> pieces = pieces(data, scanner);
        final String world = data.getHomeWorld();
        new BukkitRunnable() {
            int pulses = SECONDS * 2;
            @Override public void run() {
                if (pulses-- <= 0 || !player.isOnline()) { cancel(); return; }
                Location at = player.getLocation();
                if (at.getWorld() == null || !at.getWorld().getName().equals(world)) return;
                double y = at.getY() + 0.3;
                int points = 0;
                for (int[] p : pieces) {
                    int steps = Math.max(Math.abs(p[2] - p[0]), Math.abs(p[3] - p[1]));
                    for (int i = 0; i <= steps && points < MAX_POINTS; i++) {
                        double x = p[0] + (steps == 0 ? 0 : (double) (p[2] - p[0]) * i / steps);
                        double z = p[1] + (steps == 0 ? 0 : (double) (p[3] - p[1]) * i / steps);
                        double dx = x - at.getX(), dz = z - at.getZ();
                        if (dx * dx + dz * dz > NEAR * NEAR) continue;
                        player.spawnParticle(Particle.HAPPY_VILLAGER, x, y, z, 1, 0, 0, 0, 0);
                        points++;
                    }
                }
            }
        }.runTaskTimer(plugin, 0L, 10L);
    }
}
