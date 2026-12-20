package com.storynook.nanny;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Rolling AI chat history per (nanny, little) pair (pure Java, no Bukkit). Each entry is a 2-tuple
 * {role, content} where role is "user" (little turn, or the plugin's own "*event:" prompt) or
 * "assistant" (her reply as it was said). Bounded to {@code Nanny_Chat_AI_Context_Chat_Count * 2}
 * entries (one round trip = one user + one assistant turn); the oldest fall off first. What of it
 * is actually sent with a request is decided later by {@link PromptAssembler} (token budget).
 *
 * <p>In-memory only. Lost on restart by design: conversation context is ephemeral, and persisting
 * would mean encrypting potentially sensitive roleplay across sessions.
 */
final class AiChatHistory {
    private final Map<String, Deque<String[]>> byKey = new HashMap<>();

    /** The most entries kept for a Context_Chat_Count setting. */
    static int maxEntries(int contextChatCount) {
        return Math.max(1, contextChatCount) * 2;
    }

    /** Adds one turn and drops the oldest ones beyond {@code maxEntries}. */
    void record(String key, String role, String content, int maxEntries) {
        if (key == null || role == null || content == null) return;
        Deque<String[]> hist = byKey.computeIfAbsent(key, k -> new ArrayDeque<>());
        hist.addLast(new String[]{role, content});
        while (hist.size() > Math.max(1, maxEntries)) hist.removeFirst();
    }

    /** The turns oldest first (a copy; the entries themselves are not copied). */
    List<String[]> turns(String key) {
        Deque<String[]> hist = byKey.get(key);
        List<String[]> out = new ArrayList<>();
        if (hist != null) for (String[] t : hist) if (t != null && t.length == 2) out.add(t);
        return out;
    }

    /** True when her latest reply to this little (just before their newest message) ended in a question. */
    boolean lastAssistantAsked(String key) {
        Deque<String[]> hist = byKey.get(key);
        if (hist == null || hist.isEmpty()) return false;
        List<String[]> turns = new ArrayList<>(hist);
        int i = turns.size() - 1;
        // A message she let pass was recorded as a "user" turn; look past one of those.
        if ("user".equals(turns.get(i)[0]) && i > 0) i--;
        String[] t = turns.get(i);
        return "assistant".equals(t[0]) && t[1] != null && t[1].trim().endsWith("?");
    }
}
