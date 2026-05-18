package com.storynook.nanny;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

public class MoodLookupTest {

    @Test
    public void moodKeyForTierFormatsCorrectly() {
        assertEquals("Nanny_Punishment_Mood_Sweet_Overdose_Multiplier",
                MoodLookup.moodKey(NannyData.MoodTier.SWEET, "Overdose_Multiplier"));
        assertEquals("Nanny_Punishment_Mood_Warden_Escalation_Strikes",
                MoodLookup.moodKey(NannyData.MoodTier.WARDEN, "Escalation_Strikes"));
    }

    @Test
    public void customTierFallsBackToStrict() {
        // CUSTOM doesn't have its own mood-keyed config; treat as STRICT.
        assertEquals("Nanny_Punishment_Mood_Strict_Overdose_Multiplier",
                MoodLookup.moodKey(NannyData.MoodTier.CUSTOM, "Overdose_Multiplier"));
    }

    @Test
    public void readDoubleReadsFromMapWithFallback() {
        Map<String, Object> cfg = new HashMap<>();
        cfg.put("Nanny_Punishment_Mood_Sweet_Overdose_Multiplier", 0.5);
        assertEquals(0.5, MoodLookup.readDouble(cfg,
                NannyData.MoodTier.SWEET, "Overdose_Multiplier", 1.0), 0.001);
        // missing key -> fallback
        assertEquals(1.0, MoodLookup.readDouble(cfg,
                NannyData.MoodTier.WARDEN, "Overdose_Multiplier", 1.0), 0.001);
    }

    @Test
    public void readIntReadsFromMapWithFallback() {
        Map<String, Object> cfg = new HashMap<>();
        cfg.put("Nanny_Punishment_Mood_Strict_Escalation_Strikes", 3);
        assertEquals(3, MoodLookup.readInt(cfg, NannyData.MoodTier.STRICT, "Escalation_Strikes", 99));
        // missing -> fallback
        assertEquals(99, MoodLookup.readInt(cfg, NannyData.MoodTier.WARDEN, "Escalation_Strikes", 99));
    }
}
