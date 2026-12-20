package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import com.storynook.Event_Listeners.HypnoMatcher;

/** The bundled Nanny word list (HyponosisWords.yml, key nanny_words) against how she really talks (nanny_messages.yml). */
public class NannyWordsYamlTest {

    private static final String[] MOODS = {"SWEET", "CARING", "STRICT", "WARDEN"};
    /** Every word needs at least this many written lines in every mood, so a written tier can carry it. */
    private static final int MIN_LINES = 3;
    /** Words tied to a topic, and her constant words: never in the list. */
    private static final Set<String> DENY = Set.of(
            "carrot", "farm", "cow", "bucket", "chicken", "diamond", "tree", "food", "diaper", "wet", "dry", "clean", "change",
            "bed", "toilet", "potty", "garden", "water", "milk", "binky", "villager", "curse", "crinkle", "squishy", "thick",
            "little", "nanny", "you", "your", "sweetie", "the", "and", "for", "that", "with", "are", "not", "can", "will",
            "have", "this", "what", "was", "has", "had", "its", "but", "all", "off", "let", "too", "own");

    private static YamlConfiguration yaml(String name) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                NannyWordsYamlTest.class.getResourceAsStream(name), StandardCharsets.UTF_8));
    }

    private static List<String> nannyWords() {
        return yaml("/HyponosisWords.yml").getStringList(NannyWordList.KEY);
    }

    private static List<String> lines(YamlConfiguration msgs, String mood) {
        List<String> out = new ArrayList<>();
        for (String cat : msgs.getKeys(false)) {
            if (!msgs.isConfigurationSection(cat)) continue;
            out.addAll(msgs.getStringList(cat + "." + mood));
        }
        return out;
    }

    @Test
    public void theListIsUsableAndCleanAsItStands() {
        List<String> w = nannyWords();
        assertTrue(w.size() >= 25 && w.size() <= 45, "about 30 to 40 words, found " + w.size());
        assertEquals(w, NannyWordList.clean(w), "every entry is one plain lower-case word of 3+ letters, no repeats");
    }

    @Test
    public void theOrdinaryWordListIsLeftAlone() {
        List<String> words = yaml("/HyponosisWords.yml").getStringList("words");
        assertTrue(words.contains("carrot") && words.contains("diaper") && words.contains("why"));
        assertFalse(nannyWords().stream().anyMatch(words::contains), "the Nanny list is separate");
    }

    @Test
    public void noWordIsATopicWordOrOneOfHerConstantWords() {
        for (String w : nannyWords()) assertFalse(DENY.contains(w), w);
    }

    @Test
    public void everyWordIsInEnoughLinesOfEveryMood() {
        YamlConfiguration msgs = yaml("/nanny_messages.yml");
        for (String mood : MOODS) {
            List<String> ls = lines(msgs, mood);
            assertTrue(ls.size() > 100, mood);
            for (String w : nannyWords()) {
                long n = ls.stream().filter(l -> WeaveLines.carries(l, w)).count();
                assertTrue(n >= MIN_LINES, w + " is in only " + n + " " + mood + " lines");
                assertTrue(n * 100.0 / ls.size() <= 12.0, w + " is too constant in " + mood + ": " + n + " of " + ls.size());
            }
        }
    }

    /** A word must not fire on a different word she says (the cute spellings turn "wet" into "let", "of" into "off"). */
    @Test
    public void noWordFiresOnAnotherWordInHerLines() {
        YamlConfiguration msgs = yaml("/nanny_messages.yml");
        for (String mood : MOODS) {
            for (String l : lines(msgs, mood)) {
                for (String w : nannyWords()) {
                    assertEquals(HypnoMatcher.matches(l, w, true, false), HypnoMatcher.matches(l, w, true, true),
                            "'" + w + "' fires by cute spelling on: " + l);
                }
            }
        }
    }
}
