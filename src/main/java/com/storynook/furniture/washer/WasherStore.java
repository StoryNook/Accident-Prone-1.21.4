package com.storynook.furniture.washer;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

/**
 * Saves one washer's contents and wash timer as {@code <dataFolder>/Washers/<id>.yml}, in the style of
 * the changing table's inventory files. The file is written to a temporary name and moved into place,
 * so a crash mid-write cannot leave half a file.
 *
 * <pre>
 * version: 1
 * input:  &lt;item&gt;      (omitted when empty)
 * fuel:   &lt;item&gt;
 * output: &lt;item&gt;
 * burn-time: 0 / burn-total: 0 / cook-time: 0
 * </pre>
 */
public final class WasherStore {

    public static final int VERSION = 1;

    private final File dir;

    public WasherStore(File dataFolder) {
        this.dir = new File(dataFolder, "Washers");
    }

    public File fileFor(UUID id) {
        return new File(dir, id + ".yml");
    }

    public boolean exists(UUID id) {
        return fileFor(id).exists();
    }

    public void save(UUID id, WasherData data) throws IOException {
        YamlConfiguration yml = new YamlConfiguration();
        yml.set("version", VERSION);
        put(yml, "input", data.input);
        put(yml, "fuel", data.fuel);
        put(yml, "output", data.output);
        yml.set("burn-time", data.progress.burnTime());
        yml.set("burn-total", data.progress.burnTotal());
        yml.set("cook-time", data.progress.cookTime());
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot create " + dir);
        File target = fileFor(id);
        File tmp = new File(dir, id + ".yml.tmp");
        yml.save(tmp);
        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }

    /** The saved data, or an empty washer when there is no (readable) file. */
    public WasherData load(UUID id) {
        File f = fileFor(id);
        WasherData d = new WasherData();
        if (!f.exists()) return d;
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(f);
        d.input = yml.getItemStack("input");
        d.fuel = yml.getItemStack("fuel");
        d.output = yml.getItemStack("output");
        d.progress = new WashProgress(yml.getInt("burn-time"), yml.getInt("burn-total"), yml.getInt("cook-time"));
        return d;
    }

    public void delete(UUID id) {
        File f = fileFor(id);
        if (f.exists()) //noinspection ResultOfMethodCallIgnored
            f.delete();
    }

    private static void put(YamlConfiguration yml, String key, ItemStack s) {
        if (s != null && s.getType() != Material.AIR && s.getAmount() > 0) yml.set(key, s);
    }
}
