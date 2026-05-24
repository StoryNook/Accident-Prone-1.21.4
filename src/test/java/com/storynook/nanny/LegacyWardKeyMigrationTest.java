package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

public class LegacyWardKeyMigrationTest {

    private File dataFolder;

    @BeforeEach
    public void setUp() throws Exception {
        MockBukkit.mock();
        dataFolder = Files.createTempDirectory("little-migration-test").toFile();
        new File(dataFolder, "nannies").mkdirs();
    }

    @AfterEach
    public void tearDown() {
        MockBukkit.unmock();
    }

    private File nannyFile(UUID nid) {
        return new File(new File(dataFolder, "nannies"), nid.toString() + ".yml");
    }

    @Test
    public void legacyWardsKeyLoadsIntoLittlesThenMigratesOnSave() throws Exception {
        UUID nid = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID littleA = UUID.randomUUID();
        UUID littleB = UUID.randomUUID();

        NannyData seed = new NannyData(nid, owner, "TestNanny", null);
        seed.getLittles().add(littleA);
        seed.getLittles().add(littleB);
        seed.save(dataFolder);

        File f = nannyFile(nid);
        YamlConfiguration raw = YamlConfiguration.loadConfiguration(f);
        List<String> ids = raw.getStringList("littles");
        assertEquals(2, ids.size(), "precondition: seed wrote littles");
        raw.set("littles", null);
        raw.set("wards", ids);   // simulate legacy on-disk format
        raw.save(f);

        NannyData loaded = NannyData.load(nid, dataFolder, null);
        assertNotNull(loaded);
        assertEquals(2, loaded.getLittles().size());
        assertTrue(loaded.getLittles().contains(littleA));
        assertTrue(loaded.getLittles().contains(littleB));

        loaded.save(dataFolder);
        YamlConfiguration after = YamlConfiguration.loadConfiguration(f);
        assertEquals(2, after.getStringList("littles").size());
        assertFalse(after.contains("wards"), "legacy wards key must be cleared after migrating save");
    }
}
