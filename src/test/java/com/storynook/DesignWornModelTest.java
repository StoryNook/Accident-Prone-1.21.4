package com.storynook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Worn (equippable) model lookup for designs: own model, fallback to default design, unknown CMD. */
public class DesignWornModelTest {

    @BeforeAll
    static void setUp() {
        DesignRegistry.init();
        // Design with its own worn art for clean + wet only.
        DesignRegistry.register(1, 92, 999201, 999202, 999203, 999204,
            "worn-test-92", "Worn Test", "worn_test", "worn_test_wet");
    }

    @Test
    void defaultDesignKeepsItsModelPerState() {
        assertEquals("pull-up", DesignRegistry.equipmentIdForCmd(626003));
        assertEquals("pull-up_wet", DesignRegistry.equipmentIdForCmd(626028));
        assertEquals("pull-up_mess", DesignRegistry.equipmentIdForCmd(626029));
        assertEquals("pull-up_wetmess", DesignRegistry.equipmentIdForCmd(626030));
        assertEquals("diaper_wetmess", DesignRegistry.equipmentIdForCmd(626024));
    }

    @Test
    void designWithoutWornArtFallsBackToDefaultDesignOfSameType() {
        // goodnite_stars (pull-up design 1) has no worn art registered.
        assertEquals("pull-up", DesignRegistry.equipmentIdForCmd(626060));
        assertEquals("pull-up_wet", DesignRegistry.equipmentIdForCmd(626061));
        assertEquals("pull-up_mess", DesignRegistry.equipmentIdForCmd(626062));
        assertEquals("pull-up_wetmess", DesignRegistry.equipmentIdForCmd(626063));
    }

    @Test
    void designWithOwnWornModelUsesItAndFallsBackPerMissingState() {
        assertEquals("worn_test", DesignRegistry.equipmentIdForCmd(999201));
        assertEquals("worn_test_wet", DesignRegistry.equipmentIdForCmd(999202));
        assertEquals("pull-up_mess", DesignRegistry.equipmentIdForCmd(999203));
        assertEquals("pull-up_wetmess", DesignRegistry.equipmentIdForCmd(999204));
    }

    @Test
    void unknownCmdGivesNull() {
        assertNull(DesignRegistry.equipmentIdForCmd(1));
        assertNull(DesignRegistry.equipmentIdForCmd(626015)); // pants: not a design
    }
}
