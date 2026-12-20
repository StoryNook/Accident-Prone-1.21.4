package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

class RewriteJudgeTest {
    @Test
    void theRequestHoldsTheInstructionAndBothLines() {
        JsonObject b = JsonParser.parseString(RewriteJudge.requestBody("m", "You are nice.", "You are still \"nice\".")).getAsJsonObject();
        assertEquals("m", b.get("model").getAsString());
        assertEquals(0.0, b.get("temperature").getAsDouble());
        assertEquals(5, b.get("max_tokens").getAsInt());
        JsonArray msgs = b.getAsJsonArray("messages");
        assertEquals(2, msgs.size());
        assertEquals("system", msgs.get(0).getAsJsonObject().get("role").getAsString());
        assertEquals(RewriteJudge.SYSTEM, msgs.get(0).getAsJsonObject().get("content").getAsString());
        assertEquals("user", msgs.get(1).getAsJsonObject().get("role").getAsString());
        assertEquals("Original: You are nice.\nEdited: You are still \"nice\".", msgs.get(1).getAsJsonObject().get("content").getAsString());
    }

    @Test
    void theInstructionIsExact() {
        assertEquals("A line of dialogue was edited by adding a few words. Answer YES only if the edited line is natural, grammatical English that a person would really say, and it still means the same as the original with nothing odd or untrue added. Otherwise answer NO. Answer with one word.", RewriteJudge.SYSTEM);
    }

    @Test
    void onlyAYesApproves() {
        for (String s : new String[] {"YES", "yes", "Yes.", " \"Yes\" ", "**YES**", "\n yes, it is natural", "`yes`"})
            assertTrue(RewriteJudge.approves(s), s);
        for (String s : new String[] {null, "", "  ", "NO", "no", "\"No\"", "Yesterday", "maybe", "Not yes", "..."})
            assertFalse(RewriteJudge.approves(s), String.valueOf(s));
    }
}
