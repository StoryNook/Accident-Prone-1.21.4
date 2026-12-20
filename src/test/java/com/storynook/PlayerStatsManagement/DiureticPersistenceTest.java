package com.storynook.PlayerStatsManagement;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Field;
import java.util.HashMap;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

import com.storynook.Plugin;

/** The diuretic effect survives a save and load; an old player file loads with nothing running. */
public class DiureticPersistenceTest {

    private static void withStub(Runnable body) throws Exception {
        Field unsafeField = Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        Unsafe unsafe = (Unsafe) unsafeField.get(null);
        Plugin stub = (Plugin) unsafe.allocateInstance(Plugin.class);
        Field gc = Plugin.class.getDeclaredField("globalConfig");
        gc.setAccessible(true);
        gc.set(stub, new HashMap<String, Object>());
        Plugin.soundConfig = new HashMap<>();
        Field a = LoadStats.class.getDeclaredField("plugin");
        a.setAccessible(true);
        a.set(null, stub);
        Field b = LoadSelectedSounds.class.getDeclaredField("plugin");
        b.setAccessible(true);
        b.set(null, stub);
        try { body.run(); } finally { a.set(null, null); b.set(null, null); Plugin.soundConfig = new HashMap<>(); }
    }

    @Test
    public void oldFileLoadsWithNothingRunning() throws Exception {
        withStub(() -> {
            PlayerStats stats = new PlayerStats();
            stats.setDurEffectDuration(99);
            stats.setDurEffectDelay(99);
            LoadStats.loadPlayerStatsFromConfig(stats, new YamlConfiguration());
            assertEquals(0, stats.getDurEffectDuration());
            assertEquals(0, stats.getDurEffectDelay());
        });
    }

    @Test
    public void savedValuesComeBack() throws Exception {
        withStub(() -> {
            YamlConfiguration cfg = new YamlConfiguration();
            cfg.set("DurEffectDuration", 120);
            cfg.set("DurEffectDelay", 40);
            PlayerStats stats = new PlayerStats();
            LoadStats.loadPlayerStatsFromConfig(stats, cfg);
            assertEquals(120, stats.getDurEffectDuration());
            assertEquals(40, stats.getDurEffectDelay());
        });
    }

    @Test
    public void newPlayerStartsWithNothing() {
        PlayerStats stats = new PlayerStats();
        assertEquals(0, stats.getDurEffectDuration());
        assertEquals(0, stats.getDurEffectDelay());
    }
}
