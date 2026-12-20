package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

/** The written lines for putting the locking pants on and taking them off (nanny_messages.yml), and her hints for them. */
public class LockingPantsLinesYamlTest {

    private static final String[] MOODS = {"CARING", "STRICT", "WARDEN"};
    private static final String[] BANNED = {"damn", "hell ", "crap", "shit", "fuck", "bitch", "ass ", "bastard", "piss"};
    private static final String[] CATEGORIES = {"locking_pants_on", "locking_pants_off"};

    private YamlConfiguration yaml() {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                getClass().getResourceAsStream("/nanny_messages.yml"), StandardCharsets.UTF_8));
    }

    @Test
    public void everyMoodThatCanUseThemHasFiveCleanLinesPerCategory() {
        YamlConfiguration y = yaml();
        for (String cat : CATEGORIES) {
            for (String mood : MOODS) {
                List<String> lines = y.getStringList(cat + "." + mood);
                assertTrue(lines.size() >= 5, cat + "." + mood + " has only " + lines.size() + " lines");
                for (String line : lines) {
                    assertFalse(line.isBlank(), cat + "." + mood);
                    String low = (line + " ").toLowerCase(Locale.ROOT);
                    for (String bad : BANNED) assertFalse(low.contains(bad), cat + "." + mood + ": " + line);
                }
            }
        }
    }

    @Test
    public void theLinesSayNothingAboutBeingHeldInAPlace() {
        YamlConfiguration y = yaml();
        for (String cat : CATEGORIES) {
            for (String mood : MOODS) {
                for (String line : y.getStringList(cat + "." + mood)) {
                    String low = line.toLowerCase(Locale.ROOT);
                    assertFalse(low.contains("stay here") || low.contains("don't move") || low.contains("contained"), line);
                }
            }
        }
    }

    @Test
    public void theHintsAreAboutClothingAndNeverAPlace() {
        String on = NannyChatEngine.eventHint("locking_pants_on", NannyData.MoodTier.WARDEN);
        assertTrue(on.contains("NOT being held in a place") && on.contains("walk around"));
        assertTrue(on.contains("use their diaper") && on.contains("toilet"));
        String off = NannyChatEngine.eventHint("locking_pants_off", NannyData.MoodTier.WARDEN);
        assertTrue(off.contains("still locked") && off.contains("use a toilet again"));
        assertTrue(off.contains("never held in a place"));
    }
}
