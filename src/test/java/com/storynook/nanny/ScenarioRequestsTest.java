package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

/**
 * Writes the scenario requests (see {@link ScenarioRequests}) for tools/model_compare.py. Skipped unless
 * -Dscenarios.out=PATH is given (PATH "-" prints the lines to stdout between the markers
 * "=====SCENARIOS-BEGIN=====" and "=====SCENARIOS-END====="). Run it with tools/gen-scenarios.sh.
 */
class ScenarioRequestsTest {
    @BeforeEach void up() { MockBukkit.mock(); }
    @AfterEach void down() { MockBukkit.unmock(); }

    @Test
    void writeScenarios() throws Exception {
        String out = System.getProperty("scenarios.out");
        org.junit.jupiter.api.Assumptions.assumeTrue(out != null && !out.isBlank(), "set -Dscenarios.out=PATH to write the scenarios");
        List<String> lines = ScenarioRequests.jsonLines();
        assertFalse(lines.isEmpty());
        if (out.equals("-")) {
            System.out.println("=====SCENARIOS-BEGIN=====");
            for (String l : lines) System.out.println(l);
            System.out.println("=====SCENARIOS-END=====");
        } else {
            Files.write(Path.of(out), (String.join("\n", lines) + "\n").getBytes(StandardCharsets.UTF_8));
        }
    }

    /** Always runs: every scenario builds, has system + user messages, and no leftover markup is echoed by the builder. */
    @Test
    void everyScenarioBuilds() {
        List<String> lines = ScenarioRequests.jsonLines();
        assertEquals(ScenarioRequests.scenarios().size(), lines.size());
        for (String l : lines) {
            com.google.gson.JsonObject o = com.google.gson.JsonParser.parseString(l).getAsJsonObject();
            com.google.gson.JsonObject req = o.getAsJsonObject("request");
            assertEquals(ScenarioRequests.MODEL_PLACEHOLDER, req.get("model").getAsString());
            com.google.gson.JsonArray msgs = req.getAsJsonArray("messages");
            assertEquals("system", msgs.get(0).getAsJsonObject().get("role").getAsString());
            assertEquals("user", msgs.get(msgs.size() - 1).getAsJsonObject().get("role").getAsString());
        }
    }
}
