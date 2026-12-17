package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

public class MealtimeLinesTest {

    @Test
    public void everyMomentHasLinesInEveryMood() {
        Map<String, List<String>> p = MealtimeLines.readDefaults();
        long all = 0;
        for (String moment : MealtimeLines.MOMENTS) {
            for (String mood : MealtimeLines.MOODS) {
                long n = MealtimeLines.count(p, moment, mood);
                assertTrue(n >= 400, moment + "." + mood + " has only " + n + " lines");
                all += n;
            }
        }
        // "hundreds of lines, if not thousands"
        assertTrue(all >= 20_000, "only " + all + " lines in all");
    }

    @Test
    public void aLineIsWholeAndNamesTheLittle() {
        Map<String, List<String>> p = MealtimeLines.readDefaults();
        Random rng = new Random(7);
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 400; i++) {
            String line = MealtimeLines.compose(p.get("open.WARDEN"), p.get("stuck.WARDEN"), p.get("close.WARDEN"), rng, "Alex");
            assertNotNull(line);
            assertFalse(line.contains("{"), line);
            assertFalse(line.contains("  "), line);
            seen.add(line);
        }
        assertTrue(seen.size() > 150, "only " + seen.size() + " different lines in 400");
    }

    @Test
    public void noMiddleMeansNothingToSay() {
        assertNull(MealtimeLines.compose(List.of("Now."), List.of(), List.of("There."), new Random(1), "Alex"));
        assertEquals("CARING", MealtimeLines.moodKey(NannyData.MoodTier.CUSTOM));
    }

    @Test
    public void noLineCurses() {
        Map<String, List<String>> p = MealtimeLines.readDefaults();
        String[] banned = {"damn", "hell ", "crap", "shit", "fuck", "bitch", "bastard", "piss"};
        for (List<String> list : p.values()) {
            for (String line : list) {
                String low = line.toLowerCase();
                for (String b : banned) assertFalse(low.contains(b), line);
            }
        }
    }
}
