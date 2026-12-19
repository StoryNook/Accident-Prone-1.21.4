package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.*;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

class AccidentGuidanceTest {
    @BeforeEach void up() { MockBukkit.mock(); }
    @AfterEach void down() { MockBukkit.unmock(); }

    @Test
    void neverDemandsTellingBeforeAndNeverCallsItABrokenRule() {
        for (NannyData.MoodTier m : NannyData.MoodTier.values()) {
            for (boolean pro : new boolean[]{true, false}) {
                for (boolean asleep : new boolean[]{true, false}) {
                    String g = NannyChatEngine.accidentGuidance(m, pro, asleep);
                    assertTrue(g.contains("never a broken rule"), g);
                    assertTrue(g.contains("Never tell the little to tell you or ask you BEFORE an accident"), g);
                }
            }
        }
    }

    @Test
    void askEarlierReminderOnlyForHarshMoodsAwakeAndNotProDiaper() {
        assertTrue(NannyChatEngine.accidentGuidance(NannyData.MoodTier.WARDEN, false, false).contains("EARLIER"));
        assertFalse(NannyChatEngine.accidentGuidance(NannyData.MoodTier.WARDEN, false, true).contains("EARLIER"));
        assertFalse(NannyChatEngine.accidentGuidance(NannyData.MoodTier.WARDEN, true, false).contains("EARLIER"));
        assertFalse(NannyChatEngine.accidentGuidance(NannyData.MoodTier.SWEET, false, false).contains("EARLIER"));
        assertTrue(NannyChatEngine.accidentGuidance(NannyData.MoodTier.CARING, false, false).contains("Comfort"));
    }

    @Test
    void bedwettingHintsCarryTheGuidance() {
        String h = NannyChatEngine.eventHint("bedwetting_reaction_encouraging", NannyData.MoodTier.STRICT);
        assertTrue(h.contains("asleep"));
        assertTrue(h.contains("never a broken rule"));
        assertTrue(NannyChatEngine.eventHint("bedwetting_reaction", null).contains("could not help"));
        assertTrue(NannyChatEngine.eventHint("accident_reaction", NannyData.MoodTier.WARDEN).contains("never a broken rule"));
        assertTrue(NannyChatEngine.eventHint("accident_reaction_encouraging", NannyData.MoodTier.WARDEN).contains("never a broken rule"));
    }

    @Test
    void replacementLinesExistForEveryMoodAndStance() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new InputStreamReader(
                getClass().getResourceAsStream("/nanny_messages.yml"), StandardCharsets.UTF_8));
        for (String cat : new String[]{"accident_no_blame", "accident_no_blame_encouraging"}) {
            for (String mood : new String[]{"SWEET", "CARING", "STRICT", "WARDEN"}) {
                var lines = y.getStringList(cat + "." + mood);
                assertTrue(lines.size() >= 3, cat + "." + mood);
                for (String l : lines) {
                    assertFalse(AccidentAskGuard.demandsTellingBeforeAccident(l), l);
                }
            }
        }
    }
}
