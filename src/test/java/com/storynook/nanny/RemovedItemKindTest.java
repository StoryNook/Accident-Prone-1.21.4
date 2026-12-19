package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

public class RemovedItemKindTest {

    @Test
    public void cleanItemsOfEveryTypeComeBack() {
        assertEquals(RemovedItemKind.CLEAN_UNDIES, RemovedItemKind.classify(0, 0, 0));
        assertEquals(RemovedItemKind.CLEAN_PULLUP, RemovedItemKind.classify(1, 0, 0));
        assertEquals(RemovedItemKind.CLEAN_DIAPER, RemovedItemKind.classify(2, 0, 0));
        assertEquals(RemovedItemKind.CLEAN_THICK_DIAPER, RemovedItemKind.classify(3, 0, 0));
        assertFalse(RemovedItemKind.classify(2, 0, 0).soiled());
    }

    @Test
    public void lightlyUsedUnderwearComesBackAsPlainUnderwear() {
        assertEquals(RemovedItemKind.CLEAN_UNDIES, RemovedItemKind.classify(0, 50, 0));
        assertEquals(RemovedItemKind.CLEAN_UNDIES, RemovedItemKind.classify(0, 99, 99));
        assertEquals(RemovedItemKind.CLEAN_UNDIES, RemovedItemKind.classify(0, 0, 40));
    }

    @Test
    public void properlySoiledItemsStayOnTheOldPath() {
        assertEquals(RemovedItemKind.STINKY_DIAPER, RemovedItemKind.classify(2, 10, 5));
        assertEquals(RemovedItemKind.WET_PULLUP, RemovedItemKind.classify(1, 30, 0));
        assertEquals(RemovedItemKind.WET_DIAPER, RemovedItemKind.classify(2, 30, 0));
        assertEquals(RemovedItemKind.WET_THICK_DIAPER, RemovedItemKind.classify(3, 1, 0));
        assertEquals(RemovedItemKind.WET_AND_DIRTY_UNDIES, RemovedItemKind.classify(0, 100, 100));
        assertEquals(RemovedItemKind.WET_UNDIES, RemovedItemKind.classify(0, 100, 20));
        assertEquals(RemovedItemKind.DIRTY_UNDIES, RemovedItemKind.classify(0, 20, 100));
        assertTrue(RemovedItemKind.classify(0, 100, 0).soiled());
    }

    @Test
    public void unknownTypeIsNothing() {
        assertEquals(RemovedItemKind.NONE, RemovedItemKind.classify(7, 0, 0));
    }
}
