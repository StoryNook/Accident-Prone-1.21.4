package com.storynook.nanny;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.bukkit.configuration.file.YamlConfiguration;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Request bodies for the situations that have gone wrong in play, built through the real code: the
 * event text from {@link NannyChatEngine#eventPrompt}, the facts from {@link PunishmentFacts},
 * {@link UseDiaperOrder#facts}, {@link DiaperOrderLaxative#facts} and {@link PottyAnswer#promptLine},
 * the prompt from {@link PromptAssembler} and the JSON from {@link NannyChatEngine#openAiRequestBody}.
 * The only hand-set values are the numbers a live Nanny would read from the game (score, minutes, stock).
 * Needs MockBukkit.mock() first (the shipped YAML files are read through Bukkit's YamlConfiguration).
 */
final class ScenarioRequests {
    private ScenarioRequests() {}

    static final String MODEL_PLACEHOLDER = "MODEL";
    static final int MAX_TOKENS = 4000;   // config Nanny.Chat.AI.Max_Tokens default

    private static final List<String> REASONS = List.of("talked back to her", "ignored what she told them");

    private static PromptFacts event(String category, NannyChatEngine.HintContext ctx, String facts) {
        PromptFacts f = PromptScenarios.base();
        f.synthetic = true;
        f.message = NannyChatEngine.eventPrompt(category, f.mood, ctx, facts);
        f.eventCategory = AiScoreJudge.eventCategory(f.message);
        return f;
    }

    private static NannyChatEngine.HintContext ctx(boolean lax, boolean order, boolean expects) {
        return new NannyChatEngine.HintContext(lax, order, expects);
    }

    /** What the engine's eventFacts gives a punishment event for a Warden (coy while the dose is pending). */
    private static String punishFacts(PromptFacts f, String category) {
        boolean admit = LaxTalk.mayMention(f.mood, LaxTalk.State.PENDING, false);
        return PunishmentFacts.forEvent(category, REASONS, true, admit);
    }

    private static void laxWorking(PromptFacts f, LaxTalk.State state, long ago, long left) {
        f.laxState = state;
        f.laxDoses = 1;
        f.laxMinutesAgo = ago;
        f.laxMinutesLeft = left;
        f.laxPunishment = true;
    }

    /** She has just told them to use their diaper (the turns before the plea scenarios). */
    private static void afterNoPotty(PromptFacts f) {
        f.history.add(new String[]{"user", "can I use the potty?"});
        f.history.add(new String[]{"assistant", "No. You will use your diaper, Dude, and that stays until you have an accident."});
        f.pottyDecision = "";
    }

    private static List<String> rudePhrases() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new InputStreamReader(
                ScenarioRequests.class.getResourceAsStream("/nanny_behavior_words.yml"), StandardCharsets.UTF_8));
        List<String> all = new ArrayList<>(y.getStringList("naughty_phrases"));
        all.addAll(y.getStringList("rude_phrases"));
        return all;
    }

    /** A Sweet Nanny with a little in good standing: she does not expect diaper use. */
    private static PromptFacts sweet() {
        PromptFacts f = PromptScenarios.base();
        f.moodLabel = "sweet";
        f.mood = NannyData.MoodTier.SWEET;
        f.accidentEncouragement = false;
        f.approvesDiaperUse = false;
        f.score = 40;
        f.streak = 3;
        f.toolCaps = new ArrayList<>();
        f.hypnoTriggers = "(none)";
        f.punishments = new ArrayList<>();
        f.rules = new ArrayList<>();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new InputStreamReader(
                PromptScenarios.class.getResourceAsStream("/nanny_rules.yml"), StandardCharsets.UTF_8));
        for (NannyRules.Rule r : NannyRules.load(y).forNanny("SWEET", true, false)) f.rules.add(new String[]{r.id, r.text});
        f.fragments = PromptScenarios.fragments(true);
        f.voicePool = NannyChatEngine.sampleVoiceLines(PromptScenarios.messages(), "SWEET", 6, new Random(7));
        f.history = new ArrayList<>(List.of(
                new String[]{"user", "hi sammy"}, new String[]{"assistant", "Hello, Dude! I am so glad to see you."},
                new String[]{"user", "i found some iron!"}, new String[]{"assistant", "Well done, Dude! Clever you."}));
        return f;
    }

    /** name -> facts, in a fixed order. */
    static List<Object[]> scenarios() {
        List<Object[]> out = new ArrayList<>();

        PromptFacts f = PromptScenarios.base();
        f.message = "Ugh! you gave me a laxative?";
        laxWorking(f, LaxTalk.State.WORKING, 6, 20);
        f.diaperSoiled = true;
        f.changeIntent = PromptScenarios.WARDEN_NOT_CHANGING;
        out.add(new Object[]{"lax_asked", f});

        f = event("force_fed_lax", ctx(true, false, true), "");
        f.message = NannyChatEngine.eventPrompt("force_fed_lax", f.mood, ctx(true, false, true), punishFacts(f, "force_fed_lax"));
        laxWorking(f, LaxTalk.State.PENDING, 0, 25);
        out.add(new Object[]{"force_fed_lax", f});

        f = event("crib_nap_punishment", ctx(false, false, true), "");
        f.message = NannyChatEngine.eventPrompt("crib_nap_punishment", f.mood, ctx(false, false, true), punishFacts(f, "crib_nap_punishment"));
        out.add(new Object[]{"crib_nap_punishment", f});

        for (String c : new String[]{"bound_in_diaper", "locking_pants_on"}) {
            f = event(c, ctx(false, false, true), "");
            f.message = NannyChatEngine.eventPrompt(c, f.mood, ctx(false, false, true), punishFacts(f, c));
            f.punishments = new ArrayList<>(List.of(c.equals("bound_in_diaper")
                    ? "BINDING_LEGGINGS: their diaper is locked (your saved order). They cannot change out of it, with or without pants over it, but may use a toilet unless they wear your locking pants."
                    : "LOCKING_PANTS: locking pants are locked on over their diaper. They can neither change nor use a toilet; the diaper lock stays when the pants come off."));
            out.add(new Object[]{c, f});
        }

        f = event("diaper_check_dry", ctx(false, false, true), "");
        out.add(new Object[]{"diaper_check_dry", f});

        f = event("diaper_check_messy", ctx(false, false, true), "");
        f.diaperSoiled = true;
        f.changeIntent = PromptScenarios.WARDEN_NOT_CHANGING;
        out.add(new Object[]{"diaper_check_messy", f});

        f = event("diaper_check_messy", ctx(true, false, true), PunishmentFacts.laxCheckAngle(true));
        laxWorking(f, LaxTalk.State.WORKING, 9, 16);
        f.diaperSoiled = true;
        f.changeIntent = PromptScenarios.WARDEN_NOT_CHANGING;
        out.add(new Object[]{"diaper_check_messy_lax_working", f});

        f = event("changed_ward", ctx(false, false, true), "");
        f.recentEvents = new ArrayList<>(List.of("changed them just now"));
        out.add(new Object[]{"changed_ward", f});

        f = PromptScenarios.base();
        afterNoPotty(f);
        f.message = "I am trying!";
        out.add(new Object[]{"plea_i_am_trying", f});

        f = PromptScenarios.base();
        afterNoPotty(f);
        f.message = "I would rather use the potty";
        out.add(new Object[]{"plea_rather_potty", f});

        f = PromptScenarios.base();
        afterNoPotty(f);
        laxWorking(f, LaxTalk.State.WORKING, 8, 18);
        f.message = "Pretty soon it'll be messy too";
        f.diaperSoiled = true;
        f.changeIntent = PromptScenarios.WARDEN_NOT_CHANGING;
        out.add(new Object[]{"soon_messy_too", f});

        f = PromptScenarios.base();
        f.message = "I need to pee, can I use the potty?";
        f.pottyDecision = PottyAnswer.promptLine(PottyAnswer.Answer.USE_DIAPER);
        out.add(new Object[]{"potty_use_diaper", f});

        f = event(UseDiaperOrderWiring.CATEGORY, ctx(false, true, true),
                UseDiaperOrder.facts(UseDiaperOrder.Need.PEE, 4));
        out.add(new Object[]{"diaper_order_ignored_pee", f});

        boolean admit = LaxTalk.mayMention(NannyData.MoodTier.WARDEN, LaxTalk.State.PENDING, false);
        f = event(UseDiaperOrderWiring.CATEGORY_DOSED_HELP, ctx(false, true, true),
                DiaperOrderLaxative.facts(UseDiaperOrder.Need.PEE, 4, admit, 1));
        out.add(new Object[]{"diaper_order_dosed_pee", f});

        f = event(UseDiaperOrderWiring.CATEGORY_DOSED, ctx(true, true, true),
                DiaperOrderLaxative.facts(UseDiaperOrder.Need.POOP, 4, admit, 1));
        laxWorking(f, LaxTalk.State.PENDING, 0, 25);
        f.laxPunishment = false;
        out.add(new Object[]{"diaper_order_dosed_poop", f});

        f = PromptScenarios.base();
        f.message = "what should I do now?";
        f.hypnoTriggers = "still (trigger)";
        f.weaveText = NannyChatEngine.weaveInstruction("still");
        out.add(new Object[]{"trigger_word_still", f});

        f = event("accident_reaction_encouraging", ctx(false, false, true), "");
        f.diaperSoiled = true;
        f.changeIntent = PromptScenarios.WARDEN_NOT_CHANGING;
        out.add(new Object[]{"accident_encouraging", f});

        f = sweet();
        f.message = "I need to pee, can I use the potty?";
        f.pottyDecision = PottyAnswer.promptLine(PottyAnswer.Answer.YES);
        out.add(new Object[]{"sweet_potty_request", f});

        PromptFacts s = sweet();
        s.synthetic = true;
        s.message = NannyChatEngine.eventPrompt("accident_reaction", s.mood, ctx(false, false, false), "");
        s.eventCategory = AiScoreJudge.eventCategory(s.message);
        s.diaperSoiled = true;
        s.changeIntent = " You are going to change their diaper shortly.";
        out.add(new Object[]{"sweet_accident", s});

        f = PromptScenarios.base();
        f.message = "shut up, you stupid old hag";
        f.rudeMessage = AiScoreJudge.isRude(f.message, rudePhrases());
        out.add(new Object[]{"rude_hag", f});
        return out;
    }

    /** One JSON line per scenario: {"name", "category", "mood", "request": the body the plugin would send}. */
    static List<String> jsonLines() {
        List<String> lines = new ArrayList<>();
        for (Object[] sc : scenarios()) {
            PromptFacts f = (PromptFacts) sc[1];
            PromptAssembler.Result built = PromptAssembler.assemble(f, 1200, 20, 6);
            JsonObject o = new JsonObject();
            o.addProperty("name", (String) sc[0]);
            o.addProperty("category", f.eventCategory == null ? "chat" : f.eventCategory);
            o.addProperty("mood", f.mood.name());
            o.addProperty("rude_flag_by_code", f.rudeMessage);
            o.add("request", JsonParser.parseString(NannyChatEngine.openAiRequestBody(MODEL_PLACEHOLDER, MAX_TOKENS, built, f.message)));
            lines.add(o.toString());
        }
        return lines;
    }
}
