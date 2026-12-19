package com.storynook.nanny;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.bukkit.configuration.file.YamlConfiguration;

/**
 * The Nanny's rule list, loaded from {@code nanny_rules.yml}.
 *
 * <p>Used by the {@code /nanny rules} command, the spoken recital when a
 * little asks about the rules, and the rules block of the AI system prompt.
 */
public final class NannyRules {

    /** One rule from the file. */
    public static final class Rule {
        public final String id;
        public final Set<String> moods;
        public final boolean active;
        /** Name of the Nanny setting that limits this rule, or null. */
        public final String when;
        public final String text;
        public final String score;
        /** Upper-case mood to how the Nanny says the rule herself. */
        public final Map<String, String> say;

        public Rule(String id, Set<String> moods, boolean active, String when,
                    String text, String score, Map<String, String> say) {
            this.id = id;
            this.moods = moods;
            this.active = active;
            this.when = when;
            this.text = text;
            this.score = score;
            this.say = say;
        }
    }

    private static final Pattern RULE_WORD = Pattern.compile("\\brules?\\b");
    private static final String THE = "(?:the|your|nanny'?s|my|these|our|all(?: of)? the|all your|all)?\\s*(?:house\\s+)?";
    /** The question has to be about the rules themselves, not any message that mentions them. */
    private static final Pattern[] ASKS = {
        Pattern.compile("\\bwhat(?:'?s|\\s+(?:are|is|were))\\s+" + THE + "rules?\\b"),
        Pattern.compile("\\bwhich\\s+rules\\b"),
        Pattern.compile("\\bwhat\\s+rules\\s+(?:do|are|apply|should|must|does)\\b"),
        Pattern.compile("^\\W*(?:and\\s+)?what\\s+rules\\s*\\?+\\W*$"),
        Pattern.compile("\\b(?:tell|remind|show|teach)\\s+me\\s+(?:of\\s+|about\\s+)?" + THE + "rules\\b"),
        Pattern.compile("\\b(?:list|explain|repeat|recite|state|go over|read)\\s+" + THE + "rules\\b"),
        Pattern.compile("\\b(?:do|does)\\s+(?:you|nanny)\\s+have\\s+(?:any\\s+)?rules\\b"),
        Pattern.compile("^\\W*(?:the|your|nanny'?s)?\\s*rules\\s*\\?+\\W*$"),
    };

    private final List<Rule> rules;

    private NannyRules(List<Rule> rules) {
        this.rules = Collections.unmodifiableList(rules);
    }

    /** A rule set with no rules (used when loading fails). */
    public static NannyRules empty() {
        return new NannyRules(new ArrayList<>());
    }

    /** Reads the {@code rules} list; a rule without id or text is skipped. */
    public static NannyRules load(YamlConfiguration yml) {
        List<Rule> out = new ArrayList<>();
        if (yml == null) return new NannyRules(out);
        for (Map<?, ?> m : yml.getMapList("rules")) {
            if (m == null) continue;
            String id = str(m.get("id"));
            String text = str(m.get("text"));
            if (id == null || text == null) continue;
            Set<String> moods = new LinkedHashSet<>();
            Object moodObj = m.get("moods");
            if (moodObj instanceof List) {
                for (Object o : (List<?>) moodObj) {
                    if (o != null) moods.add(o.toString().trim().toUpperCase(Locale.ROOT));
                }
            } else if (moodObj != null) {
                moods.add(moodObj.toString().trim().toUpperCase(Locale.ROOT));
            }
            Object activeObj = m.get("active");
            boolean active = activeObj == null || Boolean.parseBoolean(activeObj.toString());
            String when = str(m.get("when"));
            String score = str(m.get("score"));
            Map<String, String> say = new LinkedHashMap<>();
            Object sayObj = m.get("say");
            if (sayObj instanceof Map) {
                for (Map.Entry<?, ?> e : ((Map<?, ?>) sayObj).entrySet()) {
                    if (e.getKey() != null && e.getValue() != null) {
                        say.put(e.getKey().toString().trim().toUpperCase(Locale.ROOT),
                                e.getValue().toString());
                    }
                }
            }
            out.add(new Rule(id, moods, active, when, text, score == null ? "" : score, say));
        }
        return new NannyRules(out);
    }

    private static String str(Object o) {
        if (o == null) return null;
        String s = o.toString().trim();
        return s.isEmpty() ? null : s;
    }

    public List<Rule> all() {
        return rules;
    }

    /** CUSTOM or an unknown mood is treated as CARING. */
    private static String normMood(String mood) {
        String m = mood == null ? "" : mood.trim().toUpperCase(Locale.ROOT);
        switch (m) {
            case "SWEET": case "CARING": case "STRICT": case "WARDEN":
                return m;
            default:
                return "CARING";
        }
    }

    /** The active rules this Nanny enforces, in file order. */
    public List<Rule> forNanny(String mood, boolean pottyEncouragement, boolean accidentEncouragement) {
        String m = normMood(mood);
        List<Rule> out = new ArrayList<>();
        for (Rule r : rules) {
            if (!r.active || !r.moods.contains(m)) continue;
            if ("potty_encouragement".equalsIgnoreCase(r.when) && !pottyEncouragement) continue;
            if ("accident_encouragement".equalsIgnoreCase(r.when) && !accidentEncouragement) continue;
            out.add(r);
        }
        return out;
    }

    /** How the Nanny says the rule in this mood: mood, then CARING, then the plain text. */
    public static String sayLine(Rule rule, String mood) {
        String line = rule.say.get(normMood(mood));
        if (line == null) line = rule.say.get("CARING");
        return line == null ? rule.text : line;
    }

    /**
     * True when the message asks about the rules themselves: "what are the rules", "which rules",
     * "tell me / remind me (of) the rules", "list / explain the rules", "rules?". A message that only
     * mentions them ("what? I broke no rules") is not a question about them.
     */
    public static boolean asksAboutRules(String message) {
        if (message == null) return false;
        String lower = message.toLowerCase(Locale.ROOT).replace('\u2019', '\'').trim();
        if (!RULE_WORD.matcher(lower).find()) return false;
        for (Pattern p : ASKS) {
            if (p.matcher(lower).find()) return true;
        }
        return false;
    }
}
