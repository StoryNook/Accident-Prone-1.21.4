package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.storynook.nanny.NannyData.MoodTier;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

public class UnderwearPolicyTest {

    private final UnderwearPolicy.Settings d = UnderwearPolicy.Settings.defaults();

    @Test
    public void gentleMoodsTrustAnyScoreFromZero() {
        assertTrue(UnderwearPolicy.mayStayInUnderwear(d, MoodTier.SWEET, 0, false));
        assertTrue(UnderwearPolicy.mayStayInUnderwear(d, MoodTier.CARING, 0, false));
        assertFalse(UnderwearPolicy.mayStayInUnderwear(d, MoodTier.CARING, -1, false));
    }

    @Test
    public void strictAndWardenNeedAGoodRecord() {
        assertFalse(UnderwearPolicy.mayStayInUnderwear(d, MoodTier.STRICT, 9, false));
        assertTrue(UnderwearPolicy.mayStayInUnderwear(d, MoodTier.STRICT, 10, false));
        assertFalse(UnderwearPolicy.mayStayInUnderwear(d, MoodTier.WARDEN, 24, false));
        assertTrue(UnderwearPolicy.mayStayInUnderwear(d, MoodTier.WARDEN, 25, false));
    }

    @Test
    public void customMoodCountsAsStrict() {
        assertFalse(UnderwearPolicy.mayStayInUnderwear(d, MoodTier.CUSTOM, 9, false));
        assertTrue(UnderwearPolicy.mayStayInUnderwear(d, MoodTier.CUSTOM, 10, false));
        assertFalse(UnderwearPolicy.mayStayInUnderwear(d, null, 9, false));
    }

    @Test
    public void aForcedDiaperAlwaysWins() {
        assertFalse(UnderwearPolicy.mayStayInUnderwear(d, MoodTier.SWEET, 100, true));
    }

    @Test
    public void disabledMeansAlwaysDiaper() {
        UnderwearPolicy.Settings off = new UnderwearPolicy.Settings(false, 0, 0, 10, 25);
        assertFalse(UnderwearPolicy.mayStayInUnderwear(off, MoodTier.SWEET, 100, false));
        assertFalse(UnderwearPolicy.mayStayInUnderwear(null, MoodTier.SWEET, 100, false));
    }

    @Test
    public void readsConfigWithDefaultsForMissingKeys() {
        assertEquals(d, UnderwearPolicy.fromConfig(null));
        assertEquals(d, UnderwearPolicy.fromConfig(new HashMap<>()));
        Map<String, Object> cfg = new HashMap<>();
        cfg.put("Nanny_Underwear_Allowed_Enabled", false);
        cfg.put("Nanny_Underwear_Allowed_Min_Score_Strict", 40);
        UnderwearPolicy.Settings s = UnderwearPolicy.fromConfig(cfg);
        assertFalse(s.enabled());
        assertEquals(40, s.strict());
        assertEquals(25, s.warden());
    }
}
