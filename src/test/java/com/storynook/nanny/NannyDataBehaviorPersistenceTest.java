package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.File;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

public class NannyDataBehaviorPersistenceTest {

    private File dataFolder;

    @BeforeEach
    public void setUp() throws Exception {
        MockBukkit.mock();
        dataFolder = Files.createTempDirectory("nanny-behavior-test").toFile();
        new File(dataFolder, "nannies").mkdirs();
    }

    @AfterEach
    public void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    public void behaviorScoreRoundTrips() {
        UUID nid = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID littleA = UUID.randomUUID();
        UUID littleB = UUID.randomUUID();

        NannyData data = new NannyData(nid, owner, "TestNanny", null);
        data.getBehaviorScore().put(littleA, -42);
        data.getBehaviorScore().put(littleB, 15);
        data.getBehaviorStreak().put(littleA, -8);
        data.save(dataFolder);

        NannyData loaded = NannyData.load(nid, dataFolder, null);
        assertNotNull(loaded);
        assertEquals(Integer.valueOf(-42), loaded.getBehaviorScore().get(littleA));
        assertEquals(Integer.valueOf(15),  loaded.getBehaviorScore().get(littleB));
        assertEquals(Integer.valueOf(-8),  loaded.getBehaviorStreak().get(littleA));
    }

    @Test
    public void disciplineCooldownsNestedRoundTrip() {
        UUID nid = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID little = UUID.randomUUID();

        NannyData data = new NannyData(nid, owner, "TestNanny", null);
        Map<String, Long> littleCooldowns = new HashMap<>();
        littleCooldowns.put("LEASH_WARD", 1779999999000L);
        littleCooldowns.put("FORCE_FEED_LAXATIVE", 1780000099000L);
        data.getDisciplineCooldowns().put(little, littleCooldowns);
        data.save(dataFolder);

        NannyData loaded = NannyData.load(nid, dataFolder, null);
        Map<String, Long> got = loaded.getDisciplineCooldowns().get(little);
        assertNotNull(got);
        assertEquals(Long.valueOf(1779999999000L), got.get("LEASH_WARD"));
        assertEquals(Long.valueOf(1780000099000L), got.get("FORCE_FEED_LAXATIVE"));
    }

    @Test
    public void activePersistentPunishmentsRoundTrip() {
        UUID nid = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID little = UUID.randomUUID();

        NannyData data = new NannyData(nid, owner, "TestNanny", null);
        data.getActivePersistentPunishments()
                .put(little, new java.util.ArrayList<>(List.of("LEASH_WARD", "BINDING_LEGGINGS")));
        data.save(dataFolder);

        NannyData loaded = NannyData.load(nid, dataFolder, null);
        List<String> got = loaded.getActivePersistentPunishments().get(little);
        assertNotNull(got);
        assertEquals(2, got.size());
        assertEquals("LEASH_WARD", got.get(0));
        assertEquals("BINDING_LEGGINGS", got.get(1));
    }

    @Test
    public void emptyMapsDefaultOnLoad() {
        UUID nid = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        NannyData data = new NannyData(nid, owner, "TestNanny", null);
        data.save(dataFolder);
        NannyData loaded = NannyData.load(nid, dataFolder, null);
        assertNotNull(loaded.getBehaviorScore());
        assertNotNull(loaded.getBehaviorStreak());
        assertNotNull(loaded.getDisciplineCooldowns());
        assertEquals(0, loaded.getBehaviorScore().size());
    }

    @Test
    public void laxativeDoseRecordRoundTripsAndStaleOnesAreNotSaved() {
        UUID nid = UUID.randomUUID();
        UUID little = UUID.randomUUID();
        UUID gone = UUID.randomUUID();
        NannyData data = new NannyData(nid, UUID.randomUUID(), "TestNanny", null);
        long now = System.currentTimeMillis();
        data.laxRecordFor(little).dose(now - 120_000L, LaxRecord.Why.PUNISHMENT, 100, 30);
        data.laxRecordFor(little).dose(now - 60_000L, LaxRecord.Why.PUNISHMENT, 0, 60);
        LaxRecord old = data.laxRecordFor(gone);
        old.dose(now - 3_600_000L, LaxRecord.Why.CARE, 0, 30);
        old.end(now - 3_000_000L);   // ended long ago: not worth keeping
        data.save(dataFolder);

        NannyData loaded = NannyData.load(nid, dataFolder, null);
        LaxRecord got = loaded.getLaxRecord(little);
        assertNotNull(got);
        assertEquals(2, got.doseCount());
        assertEquals(LaxRecord.Why.PUNISHMENT, got.why());
        assertEquals(data.getLaxRecord(little).expectedEndMs(), got.expectedEndMs());
        assertEquals(true, got.active());
        assertEquals(null, loaded.getLaxRecord(gone));
    }

    @Test
    public void diaperChecksDefaultToOnAndRoundTrip() {
        UUID nid = UUID.randomUUID();
        NannyData data = new NannyData(nid, UUID.randomUUID(), "TestNanny", null);
        org.junit.jupiter.api.Assertions.assertTrue(data.isDiaperChecks());
        data.setDiaperChecks(false);
        data.save(dataFolder);
        NannyData loaded = NannyData.load(nid, dataFolder, null);
        assertNotNull(loaded);
        org.junit.jupiter.api.Assertions.assertFalse(loaded.isDiaperChecks());
        loaded.setDiaperChecks(true);
        loaded.save(dataFolder);
        org.junit.jupiter.api.Assertions.assertTrue(NannyData.load(nid, dataFolder, null).isDiaperChecks());
    }
}
