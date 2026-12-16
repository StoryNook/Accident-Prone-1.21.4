package com.storynook;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ScoreBoardSignatureTest {
    private String sig(String bar, boolean messing) {
        return ScoreBoard.signature(ScoreBoard.buildLines(true, true, "img", true, "state", true, "fill",
                messing, "bowel", bar));
    }

    @Test
    void sameLinesSameSignature() {
        assertEquals(sig("bar", false), sig("bar", false));
    }

    @Test
    void changedBarOrLineSetChangesSignature() {
        assertNotEquals(sig("bar", false), sig("bar2", false));
        assertNotEquals(sig("bar", false), sig("bar", true));
    }

    @Test
    void cleanStyleAddsPadLines() {
        int clean = ScoreBoard.buildLines(true, true, "i", false, "", false, "", false, null, "b").size();
        int classic = ScoreBoard.buildLines(true, false, "i", false, "", false, "", false, null, "b").size();
        assertEquals(classic + 6, clean);
    }
}
