package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

public class WeaveLinesTest {

    private static final List<String> LINES = List.of(
            "It is quiet here, {little}.",
            "Come along now, {little}, nice and slow.",
            "Just stay close to me.",
            "Nanny is still here, {little}.",
            "We will go soon.");

    @Test
    void wholeWordAnyCaseAndPlaceholdersIgnored() {
        assertTrue(WeaveLines.carries("Come along Now, {little}.", "now"));
        assertFalse(WeaveLines.carries("Nowhere to go, {little}.", "now"));
        assertFalse(WeaveLines.carries("Hello {now}", "now"), "a placeholder is not a word");
        assertFalse(WeaveLines.carries(null, "now"));
        assertFalse(WeaveLines.carries("now", null));
    }

    @Test
    void candidatesAreTheLinesWithTheWordNotUsedLately() {
        assertEquals(List.of("Come along now, {little}, nice and slow."), WeaveLines.candidates(LINES, "now", null));
        assertEquals(List.of(), WeaveLines.candidates(LINES, "now", List.of("Come along now, {little}, nice and slow.")));
        assertEquals(List.of(), WeaveLines.candidates(LINES, "carrot", null));
        assertEquals(List.of(), WeaveLines.candidates(null, "now", null));
    }

    @Test
    void someCategoriesNeverCarryAWord() {
        assertTrue(WeaveLines.eligible("idle_ambient"));
        assertTrue(WeaveLines.eligible("keyword_wet"));
        assertTrue(WeaveLines.eligible("diaper_check_dry"));
        assertTrue(WeaveLines.eligible("accident_reaction"));
        assertFalse(WeaveLines.eligible("language_redirect"));
        assertFalse(WeaveLines.eligible("lax_pending"));
        assertFalse(WeaveLines.eligible("potty_answer_hold"));
        assertFalse(WeaveLines.eligible("care_request_no"));
        assertFalse(WeaveLines.eligible("hypnotized_ward"));
        assertFalse(WeaveLines.eligible(null));
        assertFalse(WeaveLines.eligible(""));
    }

    @Test
    void pickWithTakesALineThatHoldsTheWord() {
        LinePicker p = new LinePicker();
        for (int i = 0; i < 20; i++) {
            assertTrue(List.of("It is quiet here, {little}.", "Nanny is still here, {little}.")
                    .contains(p.pickWith("k" + i, LINES, "here", new Random(i))));
        }
    }

    @Test
    void pickWithReturnsNullWhenNoLineHoldsTheWordSoTheWordStaysDue() {
        LinePicker p = new LinePicker();
        assertNull(p.pickWith("k", LINES, "carrot", new Random(1)));
        assertNull(p.pickWith("k", List.of(), "now", new Random(1)));
        assertNull(p.pickWith("k", LINES, null, new Random(1)));
    }

    @Test
    void pickWithDoesNotRepeatALineSheUsedLately() {
        LinePicker p = new LinePicker();
        String first = p.pickWith("same", LINES, "now", new Random(1));
        assertNotNull(first);
        assertNull(p.pickWith("same", LINES, "now", new Random(2)), "the only line with the word was just used");
        assertNotNull(p.pickWith("other", LINES, "now", new Random(3)), "another situation is separate");
    }
}
