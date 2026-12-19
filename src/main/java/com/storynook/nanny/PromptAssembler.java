package com.storynook.nanny;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the system prompt and the replayed chat history for one AI request, inside a token budget
 * (pure code, no Bukkit, unit tested).
 *
 * Order of keeping: the core and the server's own text are never dropped; then the sections
 * {@link PromptPlan} found relevant, most important first, until the next one would not fit (it and
 * everything after it are dropped, so a smaller budget only ever removes the least important sections);
 * then recent chat history, then a few example lines of her voice, with what is left.
 *
 * Budget 0 means no limit: every relevant section, and the history and voice lines up to their caps.
 * The budget counts the system prompt, the replayed history and the new message (not the model's reply).
 * Tokens are estimated as characters / 4.
 */
public final class PromptAssembler {
    private PromptAssembler() {}

    /** A history line is cut to this many characters when a budget is set. */
    static final int HISTORY_LINE_CHARS = 220;
    /** Without a budget, a history line is still cut to this. */
    static final int HISTORY_LINE_CHARS_UNLIMITED = 600;
    static final int SAMPLE_CHARS = 160;

    public static final class Result {
        public final String system;
        public final List<String[]> history;
        public final List<String> samples;
        public final List<PromptPlan.Sec> included;
        public final List<PromptPlan.Sec> dropped;
        public final int systemTokens;
        public final int historyTokens;
        public final int userTokens;

        Result(String system, List<String[]> history, List<String> samples, List<PromptPlan.Sec> included,
               List<PromptPlan.Sec> dropped, int systemTokens, int historyTokens, int userTokens) {
            this.system = system;
            this.history = history;
            this.samples = samples;
            this.included = included;
            this.dropped = dropped;
            this.systemTokens = systemTokens;
            this.historyTokens = historyTokens;
            this.userTokens = userTokens;
        }

        public int totalTokens() { return systemTokens + historyTokens + userTokens; }

        /** Short codes for the log, e.g. "core,sco,pot v2 h6". */
        public String codes() {
            StringBuilder sb = new StringBuilder();
            for (PromptPlan.Sec s : included) {
                if (sb.length() > 0) sb.append(',');
                sb.append(s.code);
            }
            return sb + " v" + samples.size() + " h" + history.size();
        }
    }

    public static int tokens(String s) {
        return s == null ? 0 : (s.length() + 3) / 4;
    }

    static String clip(String s, int max) {
        if (s == null) return "";
        String t = s.trim();
        return t.length() <= max ? t : t.substring(0, Math.max(1, max - 3)).trim() + "...";
    }

    /** How many history lines and voice lines a budget allows by default; bigger budgets allow more, up to the caps. */
    static int historyLines(int budget, int cap) { return Math.min(cap, Math.max(4, budget / 200)); }
    static int sampleLines(int budget, int cap) { return Math.min(cap, Math.max(2, budget / 600)); }

    /**
     * @param budget        Nanny.Chat.AI.Prompt_Budget_Tokens (0 = no limit)
     * @param maxHistory    most history lines to replay (Context_Chat_Count * 2)
     * @param maxSamples    most voice lines to show (Voice_Sample_Count)
     */
    public static Result assemble(PromptFacts f, int budget, int maxHistory, int maxSamples) {
        boolean unlimited = budget <= 0;
        List<PromptPlan.Sec> wanted = PromptPlan.relevant(f);
        Map<PromptPlan.Sec, String> text = new EnumMap<>(PromptPlan.Sec.class);
        int userTokens = tokens(f.message) + 1;
        int used = userTokens;
        List<PromptPlan.Sec> kept = new ArrayList<>();
        List<PromptPlan.Sec> dropped = new ArrayList<>();
        boolean full = false;
        for (PromptPlan.Sec sec : wanted) {
            String t = PromptText.render(sec, f);
            if (t == null || t.isBlank()) continue;
            int cost = tokens(t) + 1;
            if (sec.tier == PromptPlan.Tier.ALWAYS) {
                text.put(sec, t);
                kept.add(sec);
                used += cost;
                continue;
            }
            if (full || (!unlimited && used + cost > budget)) {
                full = true;
                dropped.add(sec);
                continue;
            }
            text.put(sec, t);
            kept.add(sec);
            used += cost;
        }

        // Recent history, newest first, cut short and kept to what fits.
        int histCap = Math.max(0, maxHistory);
        int histWant = unlimited ? histCap : historyLines(budget, histCap);
        int lineChars = unlimited ? HISTORY_LINE_CHARS_UNLIMITED : HISTORY_LINE_CHARS;
        List<String[]> chosen = new ArrayList<>();
        int histTokens = 0;
        for (int i = f.history.size() - 1; i >= 0 && chosen.size() < histWant; i--) {
            String[] turn = f.history.get(i);
            if (turn == null || turn.length != 2 || turn[1] == null) continue;
            String c = clip(turn[1], lineChars);
            int cost = tokens(c) + 1;
            if (!unlimited && used + histTokens + cost > budget) break;
            chosen.add(0, new String[]{turn[0], c});
            histTokens += cost;
        }
        // A replay should open with the little's turn, not with one of her answers.
        while (!chosen.isEmpty() && "assistant".equals(chosen.get(0)[0])) {
            histTokens -= tokens(chosen.get(0)[1]) + 1;
            chosen.remove(0);
        }
        used += histTokens;

        // Her voice, with what is left.
        int sampWant = unlimited ? Math.max(0, maxSamples) : sampleLines(budget, Math.max(0, maxSamples));
        List<String> samples = new ArrayList<>();
        int sampTokens = 0;
        int headerCost = tokens(PromptText.joinSamples(List.of())) + 1;
        for (String line : f.voicePool) {
            if (samples.size() >= sampWant) break;
            String c = clip(line, SAMPLE_CHARS);
            int cost = tokens(c) + 3 + (samples.isEmpty() ? headerCost : 0);
            if (!unlimited && used + sampTokens + cost > budget) break;
            samples.add(c);
            sampTokens += cost;
        }

        StringBuilder sb = new StringBuilder();
        for (PromptPlan.Sec sec : PromptPlan.Sec.values()) {
            String t = text.get(sec);
            if (t == null) continue;
            if (sb.length() > 0) sb.append("\n\n");
            sb.append(t);
            if (sec == PromptPlan.Sec.CORE && !samples.isEmpty()) {
                sb.append("\n\n").append(PromptText.joinSamples(samples));
            }
        }
        int sysTokens = tokens(sb.toString());
        return new Result(sb.toString(), chosen, samples, kept, dropped, sysTokens, histTokens, userTokens);
    }
}
