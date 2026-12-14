package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.bukkit.Material;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

/**
 * Unit tests for the pure {@link NannyNeedIcon#iconMaterial(String)} mapping
 * that decides which item floats above a Nanny who ran out of supplies.
 */
public class NannyNeedIconTest {

    @BeforeEach public void setUp() { MockBukkit.mock(); }
    @AfterEach public void tearDown() { MockBukkit.unmock(); }

    @Test public void diapersMapToSlimeBall() {
        assertEquals(Material.SLIME_BALL, NannyNeedIcon.iconMaterial("diapers"));
    }

    @Test public void foodMapsToBread() {
        assertEquals(Material.BREAD, NannyNeedIcon.iconMaterial("food"));
    }

    @Test public void waterMapsToPotion() {
        assertEquals(Material.POTION, NannyNeedIcon.iconMaterial("water"));
    }

    @Test public void unknownKindMapsToNothing() {
        assertNull(NannyNeedIcon.iconMaterial("unknown"));
    }

    @Test public void nullKindMapsToNothing() {
        assertNull(NannyNeedIcon.iconMaterial(null));
    }
}