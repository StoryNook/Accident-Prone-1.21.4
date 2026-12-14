package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NannyChatEngineEventSelectionTest {
    private final UUID owner = UUID.randomUUID();
    private final UUID little = UUID.randomUUID();
    private final UUID stranger = UUID.randomUUID();

    @Test void ownerIsRelated() {
        assertTrue(NannyChatEngine.isRelatedToNanny(owner, owner, List.of(little)));
    }
    @Test void littleIsRelated() {
        assertTrue(NannyChatEngine.isRelatedToNanny(little, owner, List.of(little)));
    }
    @Test void strangerIsNotRelated() {
        assertFalse(NannyChatEngine.isRelatedToNanny(stranger, owner, List.of(little)));
    }
    @Test void nullsAreNotRelated() {
        assertFalse(NannyChatEngine.isRelatedToNanny(null, owner, List.of(little)));
        assertFalse(NannyChatEngine.isRelatedToNanny(stranger, null, null));
    }
}
