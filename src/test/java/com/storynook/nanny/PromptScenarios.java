package com.storynook.nanny;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Fixed, realistic situations for the prompt-size report and the prompt tests. They use the real
 * nanny_rules.yml, nanny_personalities.yml and nanny_messages.yml shipped in the plugin, and the
 * state of the live test Nanny (a WARDEN who encourages accidents). Needs MockBukkit.mock() first.
 */
final class PromptScenarios {
    private PromptScenarios() {}

    static final String[] NAMES = {
        "greeting", "potty request", "drink request", "rude message", "accident event",
        "farm request", "rules question", "owner chat", "change under delay"
    };

    private static YamlConfiguration yaml(String res) {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                PromptScenarios.class.getResourceAsStream("/" + res), StandardCharsets.UTF_8));
    }

    /** nanny_messages.yml as category -> tier -> lines (what the engine keeps in memory). */
    static Map<String, Map<String, List<String>>> messages() {
        YamlConfiguration y = yaml("nanny_messages.yml");
        Map<String, Map<String, List<String>>> out = new LinkedHashMap<>();
        for (String cat : y.getKeys(false)) {
            ConfigurationSection s = y.getConfigurationSection(cat);
            if (s == null) continue;
            Map<String, List<String>> byTier = new LinkedHashMap<>();
            for (String tier : s.getKeys(false)) byTier.put(tier, s.getStringList(tier));
            out.put(cat, byTier);
        }
        return out;
    }

    /** The prose of every capability the live Nanny has, in the order the engine lists them. */
    static List<String> fragments() { return fragments(false); }

    /** {@code sweet}: only the caring capabilities (no punishments), as a Sweet Nanny has. */
    static List<String> fragments(boolean sweet) {
        Map<String, String> p = NannyChatEngine.loadPersonalitiesFromConfig(yaml("nanny_personalities.yml"));
        List<String> out = new ArrayList<>();
        for (String k : new String[]{"BASIC_CARE", "WATER_REFILL", "ORE_SPOTTING"}) if (p.containsKey(k)) out.add(p.get(k));
        if (sweet) {
            if (p.containsKey("POTTY_REMINDERS")) out.add(p.get("POTTY_REMINDERS"));
            return out;
        }
        for (String k : new String[]{"POTTY_REMINDERS", "ARMOR_LOCK", "CRIB_PLACEMENT", "BLOCK_CAREGIVERS", "FORCE_FEED_LAXATIVE",
                "BINDING_LEGGINGS", "LEASH_WARD", "HYPNOSIS_USE", "ROOM_LOCKDOWN", "EVIL_CRAFTING", "DIAPER_PUNISHMENT", "TRAP_USE"}) {
            if (p.containsKey(k)) out.add(p.get(k).replace("{hypno_triggers}", "giggle (trigger)"));
        }
        return out;
    }

    static List<String[]> rules() {
        NannyRules r = NannyRules.load(yaml("nanny_rules.yml"));
        List<String[]> out = new ArrayList<>();
        for (NannyRules.Rule rule : r.forNanny("WARDEN", true, true)) out.add(new String[]{rule.id, rule.text});
        return out;
    }

    /** Twenty turns of ordinary talk (ten exchanges), the size of a full live history buffer. */
    static List<String[]> history() {
        String[][] pairs = {
            {"hi sammy", "Good evening, Dude. Mind your manners tonight, and keep close to me."},
            {"what are we doing today?", "We are doing what I decide, Dude. Stay where I can see you."},
            {"i found some iron!", "Good. Bring it here and do not wander off with it, Dude."},
            {"can we go to the village", "Not yet. First you finish what you started, then we will see."},
            {"ok", "Good little one. Stay close and keep your hands to yourself."},
            {"im bored", "Then find something useful to do, Dude. I am watching you."},
            {"are you mad at me?", "I am not mad. I expect better of you, and you know it."},
            {"i made a house", "A house, hm? Show me where, and I will judge it myself."},
            {"thanks sammy", "You are welcome, Dude. That was politely said."},
            {"brb", "Do not be long, Dude. I do not like waiting."},
        };
        List<String[]> out = new ArrayList<>();
        for (String[] p : pairs) { out.add(new String[]{"user", p[0]}); out.add(new String[]{"assistant", p[1]}); }
        return out;
    }

    /** The live Nanny (WARDEN, encourages accidents) talking to her little, nothing special going on. */
    static PromptFacts base() {
        PromptFacts f = new PromptFacts();
        f.nannyName = "Sammy";
        f.moodLabel = "warden";
        f.mood = NannyData.MoodTier.WARDEN;
        f.accidentEncouragement = true;
        f.speakerName = "Dude";
        f.relationship = SpeakerRelationship.LITTLE;
        f.petNameLine = PetNames.promptLine(List.of("pup"));
        f.replyGateOn = true;
        f.score = -12;
        f.streak = -1;
        f.toolCaps = new ArrayList<>(List.of("FORCE_FEED_LAXATIVE", "BINDING_LEGGINGS", "LEASH_WARD", "HYPNOSIS_USE",
                "DIAPER_PUNISHMENT", "DELAYED_CHANGE"));
        f.hypnoTriggers = "giggle (trigger)";
        f.rules = rules();
        f.fragments = fragments();
        f.canDoText = TaskPromiseGuard.promptSection(true);
        f.supplies = "\n- 12 clean diapers\n- 8 food items\n- 3 water bottles\n- 2 laxatives";
        f.timeOfDay = "afternoon";
        f.history = history();
        f.voicePool = NannyChatEngine.sampleVoiceLines(messages(), "WARDEN", 6, new Random(7));
        f.recentEvents = new ArrayList<>(List.of("changed them 40 minutes ago", "gave them a drink 15 minutes ago"));
        return f;
    }

    static final String WARDEN_NOT_CHANGING =
            " You are NOT going to change their diaper now. Never say or hint that you will clean them up, change them or take care of it."
          + " Keep your stern voice: no cooing, no \"sweet baby\", no comforting.";

    /** One scenario by name. {@code legacy} only changes the text of event prompts (the old hint carried the accident guidance). */
    static PromptFacts scenario(String name, boolean legacy) {
        PromptFacts f = base();
        switch (name) {
            case "greeting":
                f.message = "hi Sammy";
                break;
            case "potty request":
                f.message = "Sammy can I use the potty?";
                f.pottyDecision = PottyAnswer.promptLine(PottyAnswer.Answer.HOLD_IT);
                f.permitLines = new ArrayList<>(List.of("Potty: you said NO 0 seconds ago. You cannot change this to yes yet."));
                break;
            case "drink request":
                f.message = "can i have a drink please";
                f.thirsty = true;
                break;
            case "rude message":
                f.message = "shut up you stupid nanny, I hate you";
                f.rudeMessage = true;
                f.score = -45;
                f.streak = -3;
                f.punishments = new ArrayList<>(List.of("DIAPER_PUNISHMENT: they are wearing a binding-cursed thick diaper that cannot be removed; "
                        + "3 toilet-violation strikes remain before escalation to cursed pants. 4 Minecraft day(s) remain on the timer."));
                break;
            case "accident event": {
                f.synthetic = true;
                f.eventCategory = "accident_reaction_encouraging";
                String hint = legacy ? LegacyPromptBaseline.eventHint(f.eventCategory, f.mood)
                                     : NannyChatEngine.eventHint(f.eventCategory, f.mood);
                f.message = "*event: accident_reaction_encouraging — react briefly in character*" + hint;
                f.diaperSoiled = true;
                f.changeIntent = WARDEN_NOT_CHANGING;
                break;
            }
            case "farm request":
                f.message = "can you build me a sugar cane farm?";
                break;
            case "rules question":
                f.message = "what are the rules?";
                break;
            case "owner chat":
                f.message = "Sammy what are you up to?";
                f.relationship = SpeakerRelationship.OWNER;
                f.petNameLine = "";
                f.speakerName = "Boss";
                break;
            case "change under delay":
                f.message = "change me please";
                f.diaperSoiled = true;
                f.changeIntent = WARDEN_NOT_CHANGING;
                f.changeDelay = "You are delaying this little's diaper changes as a punishment right now: you will not change them yet "
                        + "(they wait about 5 extra minutes). Never promise a change, never use the CARE change tag for them, and tell them plainly it is not yet. "
                        + "If they are stuck, soaked through or sore you end the delay yourself.";
                break;
            default:
                throw new IllegalArgumentException(name);
        }
        return f;
    }
}
