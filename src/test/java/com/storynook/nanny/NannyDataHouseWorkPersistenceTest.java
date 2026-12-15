package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

public class NannyDataHouseWorkPersistenceTest {

    private File dataFolder;

    @BeforeEach
    public void setUp() throws Exception {
        MockBukkit.mock();
        dataFolder = Files.createTempDirectory("nanny-house-test").toFile();
        new File(dataFolder, "nannies").mkdirs();
    }

    @AfterEach
    public void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    public void workBagAndJobsRoundTrip() {
        UUID nid = UUID.randomUUID();
        NannyData data = new NannyData(nid, UUID.randomUUID(), "TestNanny", null);
        data.setHouseJobs(List.of("SMOOTH_STONE;100;10;;5"));
        data.getWorkBag()[2] = new ItemStack(Material.COBBLESTONE, 37);
        data.save(dataFolder);

        NannyData loaded = NannyData.load(nid, dataFolder, null);
        assertNotNull(loaded);
        assertEquals(List.of("SMOOTH_STONE;100;10;;5"), loaded.getHouseJobs());
        assertEquals(9, loaded.getWorkBag().length);
        assertEquals(Material.COBBLESTONE, loaded.getWorkBag()[2].getType());
        assertEquals(37, loaded.getWorkBag()[2].getAmount());
        assertNull(loaded.getWorkBag()[0]);
    }

    @Test
    public void missingKeysLoadAsEmpty() {
        UUID nid = UUID.randomUUID();
        new NannyData(nid, UUID.randomUUID(), "TestNanny", null).save(dataFolder);
        NannyData loaded = NannyData.load(nid, dataFolder, null);
        assertNotNull(loaded);
        assertEquals(0, loaded.getHouseJobs().size());
        assertEquals(9, loaded.getWorkBag().length);
    }
}
