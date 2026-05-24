package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

public class NannyChatEngineTagParseTest {

    @Test public void parsesRewardUnbindTag() {
        NannyChatEngine.ParseResult r = NannyChatEngine.parseTagsForTest(
                "<SCORE:+2> Fine, let's get you out. <REWARD:unbind>");
        boolean hasUnbind = r.tags.stream()
                .anyMatch(t -> "REWARD".equals(t.type) && "unbind".equals(t.action));
        assertTrue(hasUnbind, "expected a REWARD:unbind tag");
        assertEquals("Fine, let's get you out.", r.cleanedText.trim());
    }
}
