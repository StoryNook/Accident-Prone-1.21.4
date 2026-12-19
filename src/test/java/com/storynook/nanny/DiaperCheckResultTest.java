package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.storynook.nanny.DiaperCheckResult.Result;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Coverage for {@link DiaperCheckResult}: the result to line-category mapping and the thresholds of the check. */
public class DiaperCheckResultTest {

    @Test
    public void diaperResultsFollowTheThresholdsOfTheCheckCommand() {
        assertEquals(Result.DRY, DiaperCheckResult.classify(0, 0, 2));
        assertEquals(Result.DRY, DiaperCheckResult.classify(1, 1, 2));          // 1 shows nothing ("Clean")
        assertEquals(Result.WET_LITTLE, DiaperCheckResult.classify(2, 0, 2));    // "Wet" above 1
        assertEquals(Result.WET_LITTLE, DiaperCheckResult.classify(50, 0, 3));
        assertEquals(Result.WET_LOT, DiaperCheckResult.classify(51, 0, 2));      // "Soaked" above 50
        assertEquals(Result.WET_LOT, DiaperCheckResult.classify(99, 1, 2));
        assertEquals(Result.MESSY, DiaperCheckResult.classify(0, 2, 2));         // "Dirty" above 1
        assertEquals(Result.MESSY, DiaperCheckResult.classify(80, 60, 3));       // a mess beats wetness
        assertEquals(Result.LEAKING, DiaperCheckResult.classify(100, 0, 2));
        assertEquals(Result.LEAKING, DiaperCheckResult.classify(10, 100, 3));
    }

    @Test
    public void underwearAndPullUpsHaveTheirOwnTwoResults() {
        for (int type = 0; type <= 1; type++) {
            assertEquals(Result.UNDERWEAR_DRY, DiaperCheckResult.classify(0, 0, type));
            assertEquals(Result.UNDERWEAR_DRY, DiaperCheckResult.classify(1, 1, type));
            assertEquals(Result.UNDERWEAR_ACCIDENT, DiaperCheckResult.classify(2, 0, type));
            assertEquals(Result.UNDERWEAR_ACCIDENT, DiaperCheckResult.classify(0, 30, type));
            assertEquals(Result.UNDERWEAR_ACCIDENT, DiaperCheckResult.classify(100, 100, type));
        }
    }

    @Test
    public void everyResultHasItsOwnWrittenCategory() {
        Set<String> seen = new HashSet<>();
        for (Result r : Result.values()) {
            assertTrue(r.category.startsWith("diaper_check_"), r.name());
            assertTrue(seen.add(r.category), "duplicate category " + r.category);
        }
        assertEquals("diaper_check_dry", Result.DRY.category);
        assertEquals("diaper_check_undies_accident", Result.UNDERWEAR_ACCIDENT.category);
        assertEquals(7, seen.size());
    }

    @Test
    public void soiledMeansAnythingButADryResult() {
        assertFalse(Result.DRY.soiled());
        assertFalse(Result.UNDERWEAR_DRY.soiled());
        for (Result r : new Result[] {Result.WET_LITTLE, Result.WET_LOT, Result.MESSY, Result.LEAKING, Result.UNDERWEAR_ACCIDENT}) {
            assertTrue(r.soiled(), r.name());
        }
    }

    @Test
    public void changeDueUsesHerThresholdAndObviousMeansTheLimit() {
        assertFalse(DiaperCheckResult.needsChange(69, 69, 70));
        assertTrue(DiaperCheckResult.needsChange(70, 0, 70));
        assertTrue(DiaperCheckResult.needsChange(0, 70, 70));
        assertFalse(DiaperCheckResult.obvious(99, 99));
        assertTrue(DiaperCheckResult.obvious(100, 0));
        assertTrue(DiaperCheckResult.obvious(0, 100));
    }
}
