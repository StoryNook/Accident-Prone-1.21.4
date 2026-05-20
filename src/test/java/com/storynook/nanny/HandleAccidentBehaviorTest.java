package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

/**
 * HandleAccident's full integration into BehaviorScoreboard requires a live
 * Plugin instance with NannyManager fully initialised — that's manual-e2e
 * territory. This test verifies the BehaviorScoreboard API shape used by C2
 * (recordRaw with a positive delta on a NannyData + ward UUID raises the
 * ward's score).
 */
public class HandleAccidentBehaviorTest {

    private ServerMock server;

    @BeforeEach public void setUp() { server = MockBukkit.mock(); }
    @AfterEach  public void tearDown() { MockBukkit.unmock(); }

    @Test public void recordRaw_positiveDelta_raisesScore() {
        BehaviorScoreboard sb = new BehaviorScoreboard();
        NannyData data = new NannyData();
        data.setNannyUUID(java.util.UUID.randomUUID());
        java.util.UUID wardId = java.util.UUID.randomUUID();
        int before = sb.getScore(data, wardId);
        sb.recordRaw(data, wardId, "accident_during_punishment", +1);
        int after = sb.getScore(data, wardId);
        assertEquals(before + 1, after);
    }
}
