package com.storynook.nanny.build;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.Material;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

/**
 * Unit tests for {@link BuildService#replaceable(Material)}, the one Bukkit
 * value a build has to check before a plan may be built into a spot.
 */
public class BuildServiceTextTest {

    @BeforeEach public void setUp() { MockBukkit.mock(); }
    @AfterEach public void tearDown() { MockBukkit.unmock(); }

    @Test public void airIsReplaceable() {
        assertTrue(BuildService.replaceable(Material.AIR));
    }

    @Test public void stoneIsNotReplaceable() {
        assertFalse(BuildService.replaceable(Material.STONE));
    }

    @Test public void smallPlantsAreReplaceable() {
        for (String name : new String[] {"SHORT_GRASS", "TALL_GRASS", "FERN", "LARGE_FERN",
                "SNOW", "DEAD_BUSH", "DANDELION", "POPPY"}) {
            Material type = Material.matchMaterial(name);
            if (type == null) continue; // not in this API version
            assertTrue(BuildService.replaceable(type), name + " should be replaceable");
        }
    }

    @Test public void nullIsNotReplaceable() {
        assertFalse(BuildService.replaceable(null));
    }
}