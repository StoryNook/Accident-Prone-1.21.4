package com.storynook;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Brings new lines of an update into a line file the server already has (nanny_messages.yml).
 * The ordinary merge only adds missing situations; it never adds a new line to a situation that
 * exists. This adds each bundled line once: a file next to the data file remembers every line that
 * has been offered, so a line the server owner deleted on purpose does not come back with the next update.
 */
public final class ConfigListMerge {
    private ConfigListMerge() {}

    /** Bundled lines to append: not in the list now, and never offered before. */
    public static List<String> additions(List<String> existing, List<String> bundled, Set<String> offered) {
        List<String> out = new ArrayList<>();
        for (String line : bundled) {
            if (line == null || existing.contains(line) || offered.contains(line) || out.contains(line)) continue;
            out.add(line);
        }
        return out;
    }

    /**
     * Appends new bundled list items to {@code existing} (not saved here) and updates the memory file.
     * Returns how many lines were added.
     */
    public static int apply(YamlConfiguration existing, YamlConfiguration bundled, File offeredFile) {
        Set<String> offered = new LinkedHashSet<>();
        try {
            if (offeredFile.exists()) offered.addAll(Files.readAllLines(offeredFile.toPath(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            return 0; // cannot tell what was offered: add nothing rather than bring deleted lines back
        }
        int added = 0;
        for (String key : bundled.getKeys(true)) {
            if (!bundled.isList(key)) continue;
            List<String> theirs = bundled.getStringList(key);
            if (existing.isList(key)) {
                List<String> mine = new ArrayList<>(existing.getStringList(key));
                List<String> add = new ArrayList<>();
                for (String a : additions(mine, theirs, prefixed(offered, key))) add.add(a);
                if (!add.isEmpty()) {
                    mine.addAll(add);
                    existing.set(key, mine);
                    added += add.size();
                }
            }
            for (String line : theirs) offered.add(key + "\t" + line.replace("\n", " "));
        }
        try {
            Files.write(offeredFile.toPath(), offered, StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            // next start offers the same lines again; they are already present, so nothing is duplicated
        }
        return added;
    }

    private static Set<String> prefixed(Set<String> offered, String key) {
        Set<String> out = new LinkedHashSet<>();
        String p = key + "\t";
        for (String o : offered) if (o.startsWith(p)) out.add(o.substring(p.length()));
        return out;
    }
}
