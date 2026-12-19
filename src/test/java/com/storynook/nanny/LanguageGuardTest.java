package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.*;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

class LanguageGuardTest {
    @BeforeEach void up() { MockBukkit.mock(); }
    @AfterEach void down() { MockBukkit.unmock(); }

    private final LanguageGuard guard = new LanguageGuard(LanguageGuard.DEFAULT_WORDS);

    @Test
    void catchesListedWordsInAnyCaseAndPunctuation() {
        assertTrue(guard.violates("Oh, shit."));
        assertTrue(guard.violates("WHAT THE HELL, Dude"));
        assertTrue(guard.violates("Damn it, {little}!"));
        assertTrue(guard.violates("you little bitch"));
        assertTrue(guard.violates("this is f*cking silly"));
        assertTrue(guard.violates("sh1t happens"));
        assertTrue(guard.violates("wtf"));
    }

    @Test
    void leavesOrdinaryWordsAlone() {
        for (String ok : new String[]{"Hello there, Dude.", "Good evening, sweetheart.", "You are in the shell of a house.", "Class dismissed.",
                "Assume nothing.", "The scunthorpe problem does not apply.", "Passing the pass.", "Nanny is proud of you!", ""}) {
            assertFalse(guard.violates(ok), ok);
        }
        assertFalse(guard.violates(null));
    }

    @Test
    void emptyListNeverFlagsAnything() {
        assertFalse(new LanguageGuard(List.of()).violates("shit"));
        assertEquals(0, new LanguageGuard(null).size());
    }

    @Test
    void bundledListIsPresentAndCatchesTheBasics() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new InputStreamReader(
                getClass().getResourceAsStream("/nanny_behavior_words.yml"), StandardCharsets.UTF_8));
        List<String> words = y.getStringList("forbidden_output_words");
        assertTrue(words.size() >= 15);
        LanguageGuard g = new LanguageGuard(words);
        assertTrue(g.violates("fuck"));
        assertTrue(g.violates("what a bitch"));
        assertFalse(g.violates("Gentle hands, dear."));
    }

    @Test
    void redirectLinesExistForEveryMoodAndAreClean() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new InputStreamReader(
                getClass().getResourceAsStream("/nanny_messages.yml"), StandardCharsets.UTF_8));
        YamlConfiguration w = YamlConfiguration.loadConfiguration(new InputStreamReader(
                getClass().getResourceAsStream("/nanny_behavior_words.yml"), StandardCharsets.UTF_8));
        LanguageGuard g = new LanguageGuard(w.getStringList("forbidden_output_words"));
        for (String mood : new String[]{"SWEET", "CARING", "STRICT", "WARDEN"}) {
            List<String> lines = y.getStringList("language_redirect." + mood);
            assertTrue(lines.size() >= 3, mood);
            for (String l : lines) assertFalse(g.violates(l), l);
        }
    }

    @Test
    void promptLinesThemselvesAreClean() {
        for (String name : PromptScenarios.NAMES) {
            String sys = PromptAssembler.assemble(PromptScenarios.scenario(name, false), 0, 20, 6).system;
            // the prompt may quote the little's rude words only inside the SCORE example text
            assertFalse(guard.violates(sys.replace("swearing, insults, \"shut up\", \"I hate you\"", "")), name);
        }
    }
}
