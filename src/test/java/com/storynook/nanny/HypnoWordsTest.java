package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.storynook.PlayerStatsManagement.HypnoTrigger;

public class HypnoWordsTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 19, 12, 0);
    private static final String ME = "nanny-1";
    private static final String OTHER = "nanny-2";

    private static HypnoTrigger t(String word, String caster, int hoursLeft) {
        return new HypnoTrigger(word, "wetting", NOW.plusHours(hoursLeft), caster);
    }

    @Test
    public void shesAtTheCapAfterTwoOfHerOwnWords() {
        List<HypnoTrigger> l = new ArrayList<>(List.of(t("cow", ME, 10), t("farm", OTHER, 10)));
        assertFalse(HypnoWords.atCap(l, ME, NOW, 2), "another Nanny's word does not count");
        l.add(t("bucket", ME, 10));
        assertEquals(2, HypnoWords.castBy(l, ME, NOW));
        assertTrue(HypnoWords.atCap(l, ME, NOW, 2));
        assertFalse(HypnoWords.atCap(l, ME, NOW, 3));
        assertFalse(HypnoWords.atCap(l, ME, NOW, 0), "0 means no limit of her own");
    }

    @Test
    public void expiredWordsAreNotActive() {
        List<HypnoTrigger> l = List.of(t("cow", ME, -1), t("farm", ME, 5));
        assertEquals(1, HypnoWords.castBy(l, ME, NOW));
        assertEquals(1, HypnoWords.activeCount(l, NOW));
        assertFalse(HypnoWords.atCap(l, ME, NOW, 2));
        assertEquals(List.of("farm"), HypnoWords.herWords(l, ME, NOW, 2));
    }

    @Test
    public void herWordsAreHersAndAtMostTwoTheNewestOnes() {
        List<HypnoTrigger> l = List.of(t("old", ME, 5), t("newest", ME, 70), t("mid", ME, 40), t("theirs", OTHER, 99),
                t("legacy", null, 30), t("legacy2", "null", 20));
        List<String> mine = HypnoWords.herWords(l, ME, NOW, 2);
        assertEquals(List.of("newest", "mid"), mine, "two words, newest first, nobody else's");
        assertEquals(List.of("newest", "mid", "legacy", "legacy2", "old"), HypnoWords.herWords(l, ME, NOW, 0));
        assertFalse(HypnoWords.herWords(l, ME, NOW, 10).contains("theirs"));
    }

    @Test
    public void aWordAlreadyActiveIsRecognisedWhateverItsCase() {
        List<HypnoTrigger> l = List.of(t("Lax", OTHER, 5), t("gone", OTHER, -2));
        assertTrue(HypnoWords.hasWord(l, "lax", NOW));
        assertFalse(HypnoWords.hasWord(l, "gone", NOW));
        assertFalse(HypnoWords.hasWord(null, "x", NOW));
    }
}
