package com.storynook.nanny;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

/**
 * Prints the prompt-size table (before = frozen old builder, after = PromptAssembler) when run with -Dprompt.report=1,
 * for example: mvn test -Dtest=PromptSizeReportTest -Dprompt.report=1. Silent otherwise.
 */
class PromptSizeReportTest {
    @BeforeEach void up() { MockBukkit.mock(); }
    @AfterEach void down() { MockBukkit.unmock(); }

    static int tok(String s) { return (s.length() + 3) / 4; }

    @Test
    void printReport() {
        org.junit.jupiter.api.Assumptions.assumeTrue(System.getProperty("prompt.report") != null, "set -Dprompt.report=1 to print the table");
        StringBuilder out = new StringBuilder("\n=== PROMPT SIZE REPORT (tokens ~ chars/4) ===\n");
        out.append(String.format("%-20s %8s %8s %8s %8s%n", "scenario", "system", "history", "user", "TOTAL"));
        for (String name : PromptScenarios.NAMES) {
            PromptFacts f = PromptScenarios.scenario(name, true);
            int sys = tok(LegacyPromptBaseline.systemPrompt(f));
            int hist = 0;
            for (String[] t : LegacyPromptBaseline.history(f, 20)) hist += tok(t[1]) + 1;
            int user = tok(f.message);
            out.append(String.format("BEFORE %-13s %8d %8d %8d %8d%n", name, sys, hist, user, sys + hist + user));
        }
        out.append("\n--- BEFORE: size of each part of the old prompt, per scenario (tokens) ---\n");
        java.util.Map<String, int[]> rows = new java.util.LinkedHashMap<>();
        int col = 0;
        for (String name : PromptScenarios.NAMES) {
            java.util.Map<String, Integer> sizes = new java.util.LinkedHashMap<>();
            LegacyPromptBaseline.systemPrompt(PromptScenarios.scenario(name, true), sizes);
            for (java.util.Map.Entry<String, Integer> e : sizes.entrySet())
                rows.computeIfAbsent(e.getKey(), k -> new int[PromptScenarios.NAMES.length])[col] = (e.getValue() + 3) / 4;
            col++;
        }
        for (java.util.Map.Entry<String, int[]> e : rows.entrySet()) {
            out.append(String.format("%-62s", e.getKey()));
            for (int v : e.getValue()) out.append(String.format("%6d", v));
            out.append('\n');
        }
        out.append("\n--- AFTER (budget 1200, history cap 20 lines, voice cap 6) ---\n");
        out.append(String.format("%-20s %8s %8s %8s %8s  %s%n", "scenario", "system", "history", "user", "TOTAL", "sections"));
        for (String name : PromptScenarios.NAMES) {
            PromptAssembler.Result r = PromptAssembler.assemble(PromptScenarios.scenario(name, false), 1200, 20, 6);
            out.append(String.format("AFTER  %-13s %8d %8d %8d %8d  %s%n", name, r.systemTokens, r.historyTokens, r.userTokens,
                    r.totalTokens(), r.codes()));
        }
        out.append("\n--- AFTER, no limit (Prompt_Budget_Tokens: 0) ---\n");
        for (String name : PromptScenarios.NAMES) {
            PromptAssembler.Result r = PromptAssembler.assemble(PromptScenarios.scenario(name, false), 0, 20, 6);
            out.append(String.format("NOLIM  %-13s %8d %8d %8d %8d  %s%n", name, r.systemTokens, r.historyTokens, r.userTokens,
                    r.totalTokens(), r.codes()));
        }
        out.append("\n--- AFTER: size of each section when it is present (tokens) ---\n");
        PromptFacts all = PromptScenarios.scenario("rude message", false);
        all.pottyDecision = "x"; all.changeDelay = "x";
        for (PromptPlan.Sec sec : PromptPlan.Sec.values()) {
            for (String name : PromptScenarios.NAMES) {
                PromptFacts f = PromptScenarios.scenario(name, false);
                if (PromptPlan.relevant(f).contains(sec)) {
                    out.append(String.format("%-10s %-8s %-9s %5d  (first seen in: %s)%n", sec.code, sec.tier, "prio " + sec.priority,
                            tok(PromptText.render(sec, f)), name));
                    break;
                }
            }
        }
        for (String name : new String[]{"greeting", "rude message"}) {
            PromptAssembler.Result r = PromptAssembler.assemble(PromptScenarios.scenario(name, false), 1200, 20, 6);
            out.append("\n--- AFTER prompt text: ").append(name).append(" ---\n").append(r.system).append("\n");
        }
        System.out.println(out);
    }
}
