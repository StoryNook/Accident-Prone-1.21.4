package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.UUID;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

/**
 * Verifies the two new per-Nanny encouragement flags persist correctly through
 * the YAML save/load cycle and default to the shipped values when the keys are
 * missing from the underlying file. Mirrors {@link NannyDataCustomToneTest}'s
 * setup — no MockBukkit.load(Plugin.class), so recipe registration doesn't
 * skip the test.
 */
public class NannyDataEncouragementTest {

    private File dataFolder;

    @BeforeEach
    public void setUp() throws Exception {
        MockBukkit.mock();
        dataFolder = Files.createTempDirectory("nanny-enc-test").toFile();
        new File(dataFolder, "nannies").mkdirs();
    }

    @AfterEach
    public void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    public void defaultsMatchSpec() {
        NannyData data = new NannyData(UUID.randomUUID(), UUID.randomUUID(), "T", null);
        assertFalse(data.isAccidentEncouragement(),
                "accidentEncouragement default must be false (preserves existing scolding lines)");
        assertTrue(data.isPottyEncouragement(),
                "pottyEncouragement default must be true (closest to today's silent-on-potty behavior)");
    }

    @Test
    public void roundTripsThroughSaveLoad() {
        UUID nid = UUID.randomUUID();
        NannyData data = new NannyData(nid, UUID.randomUUID(), "T", null);
        data.setAccidentEncouragement(true);
        data.setPottyEncouragement(false);
        data.save(dataFolder);

        NannyData loaded = NannyData.load(nid, dataFolder, null);
        assertNotNull(loaded);
        assertTrue(loaded.isAccidentEncouragement());
        assertFalse(loaded.isPottyEncouragement());
    }

    @Test
    public void missingKeysLoadAsConstructorDefaults() {
        UUID nid = UUID.randomUUID();
        NannyData data = new NannyData(nid, UUID.randomUUID(), "T", null);
        data.save(dataFolder);

        File file = new File(dataFolder, "nannies/" + nid + ".yml");
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        y.set("accidentEncouragement", null);
        y.set("pottyEncouragement", null);
        try { y.save(file); } catch (Exception e) { throw new RuntimeException(e); }

        NannyData loaded = NannyData.load(nid, dataFolder, null);
        assertEquals(false, loaded.isAccidentEncouragement());
        assertEquals(true, loaded.isPottyEncouragement());
    }
}
