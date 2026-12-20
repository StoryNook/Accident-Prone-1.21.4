package com.storynook.nanny;

import java.util.Locale;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * AI tier, last check of the trigger-word rewrite (pure Java, unit tested). After an edit has passed
 * {@link TriggerRewrite#check}, ONE more tiny yes/no call asks the model whether the edited line is natural and
 * still means the same. Only a YES lets the edit be spoken. This class holds the prompt, the request body and the
 * reading of the answer; the engine does the calling.
 */
public final class RewriteJudge {
    private RewriteJudge() {}

    /** The instruction of the judge call (no persona, no history). */
    public static final String SYSTEM =
            "A line of dialogue was edited by adding a few words. Answer YES only if the edited line is natural, "
          + "grammatical English that a person would really say, and it still means the same as the original with "
          + "nothing odd or untrue added. Otherwise answer NO. Answer with one word.";

    public static final int MAX_TOKENS = 5;
    public static final double TEMPERATURE = 0;

    /** The user message of the judge call. */
    public static String userMessage(String original, String edited) {
        return "Original: " + original + "\nEdited: " + edited;
    }

    /** The request body (model, two messages, tiny max_tokens, temperature 0); the caller adds the reasoning effort. */
    public static String requestBody(String model, String original, String edited) {
        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        body.addProperty("temperature", TEMPERATURE);
        body.addProperty("max_tokens", MAX_TOKENS);
        JsonArray messages = new JsonArray();
        messages.add(message("system", SYSTEM));
        messages.add(message("user", userMessage(original, edited)));
        body.add("messages", messages);
        return body.toString();
    }

    private static JsonObject message(String role, String content) {
        JsonObject m = new JsonObject();
        m.addProperty("role", role);
        m.addProperty("content", content);
        return m;
    }

    /** True only when the reply, trimmed of blanks, quotes and markup, starts with the word "yes" (any case). */
    public static boolean approves(String raw) {
        if (raw == null) return false;
        int i = 0, n = raw.length();
        while (i < n && !Character.isLetterOrDigit(raw.charAt(i))) i++;
        String t = raw.substring(i).toLowerCase(Locale.ROOT);
        return t.startsWith("yes") && (t.length() == 3 || !Character.isLetter(t.charAt(3)));   // "yes", not "yesterday"
    }
}
