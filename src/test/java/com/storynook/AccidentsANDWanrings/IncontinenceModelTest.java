package com.storynook.AccidentsANDWanrings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.storynook.AccidentsANDWanrings.IncontinenceModel.Prompt;
import com.storynook.AccidentsANDWanrings.IncontinenceModel.Tuning;

public class IncontinenceModelTest {

    private static final Tuning T = Tuning.DEFAULT;

    @Test
    public void levelOneIsFullControl() {
        assertEquals(100.0, IncontinenceModel.accidentStart(1, T), 0.001);
        for (int f = 0; f < 100; f += 5) assertEquals(0.0, IncontinenceModel.accidentChance(1, f, T), 0.0001);
        assertEquals(0.0, IncontinenceModel.silentChance(1, T), 0.0001);
        assertEquals(Prompt.REMINDER, IncontinenceModel.prompt(1));
    }

    @Test
    public void pastFullEveryoneIsAtRealRisk() {
        for (int level = 1; level <= 10; level++) {
            assertEquals(0.50, IncontinenceModel.accidentChance(level, 100, T), 0.0001);
            assertEquals(0.90, IncontinenceModel.accidentChance(level, 130, T), 0.0001);
        }
    }

    @Test
    public void levelTenCanHappenAtAlmostAnyAmountWithoutWarning() {
        assertEquals(5.0, IncontinenceModel.accidentStart(10, T), 0.001);
        assertTrue(IncontinenceModel.accidentChance(10, 10, T) > 0.0);
        assertTrue(IncontinenceModel.accidentChance(10, 10, T) < 0.10, "rare when nearly empty");
        assertTrue(IncontinenceModel.accidentChance(10, 90, T) > 0.5, "likely when nearly full");
        assertEquals(0.35, IncontinenceModel.silentChance(10, T), 0.0001);
        assertEquals(Prompt.NONE, IncontinenceModel.prompt(10));
    }

    @Test
    public void theMiddleScalesAndNeverGoesBackwards() {
        assertEquals(Prompt.HOLD, IncontinenceModel.prompt(5));
        double last = 0;
        for (int f = 0; f <= 99; f++) {
            double p = IncontinenceModel.accidentChance(5, f, T);
            assertTrue(p >= last - 1e-9 && p <= 0.5);
            last = p;
        }
        assertEquals(0.0, IncontinenceModel.accidentChance(5, 50, T), 0.0001, "level 5 starts near 58");
        assertTrue(IncontinenceModel.accidentChance(5, 95, T) > 0.2);
        for (int level = 1; level < 10; level++) {
            assertTrue(IncontinenceModel.accidentStart(level + 1, T) < IncontinenceModel.accidentStart(level, T));
            assertTrue(IncontinenceModel.accidentChance(level + 1, 80, T) >= IncontinenceModel.accidentChance(level, 80, T));
        }
    }
}
