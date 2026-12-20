package com.storynook.nanny;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import org.bukkit.configuration.file.YamlConfiguration;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.storynook.nanny.PottyAnswer.Answer;
import com.storynook.nanny.DisciplineDispatcher.Band;
import com.storynook.nanny.GauntletScript.Kind;
import com.storynook.nanny.GauntletScript.Step;

/**
 * Plays one scripted session ({@link GauntletScript}) against something that answers requests, building every
 * request through the plugin's real code (see {@link ScenarioRequests}) and carrying the conversation in the
 * plugin's real history class ({@link AiChatHistory}, the same cap the engine uses: Context_Chat_Count 10 =
 * 20 entries; {@link PromptAssembler} then replays what fits the 1200-token budget). A reply goes through the
 * same steps as the engine's AI callback before it is said and recorded: tag parsing
 * ({@link NannyChatEngine#parseTagsForTest}), then the guards. An empty reply, a failed call or a lone
 * {@code <SKIP>} says nothing and records nothing, as in the engine. Needs MockBukkit.mock() first.
 *
 * <p>Approximated by hand (the engine's versions need a running server): the replacement lines of the
 * guards (written lines in the engine, one fixed sentence here), the "{little}" placeholder, and the
 * "not yet" answer to a change request under a running delay.
 */
final class GauntletSession {
    static final String KEY = "nanny:little";
    static final String MODEL_PLACEHOLDER = "MODEL";
    static final String LITTLE_NAME = "Dude";
    static final int CONTEXT_CHAT_COUNT = 10;     // config default Nanny.Chat.AI.Context_Chat_Count
    static final int BUDGET_TOKENS = 1200;        // Prompt_Budget_Tokens
    static final int VOICE_SAMPLES = 6;           // Voice_Sample_Count
    static final long T0 = 1_800_000_000_000L;
    private static final UUID LITTLE = new UUID(0, 1);

    /** Answers one request: the raw reply text, or null when the call failed. */
    interface Replier {
        String reply(int n, JsonObject record) throws Exception;

        /**
         * Answers the second, tiny "rewrite" call of step n (the model is asked to work a missing trigger word into
         * her line, see {@link TriggerRewrite}); the request is {n, word, line, request}. The default answers
         * nothing, as a failed call: the original line is then spoken.
         */
        default RewriteAnswer rewrite(int n, JsonObject request) throws Exception { return null; }

        /**
         * Answers the third, tiny "judge" call of step n (a yes/no check of an edit that passed the code checks, see
         * {@link RewriteJudge}); the request is {n, original, edited, request}. The default says YES.
         */
        default RewriteAnswer judge(int n, JsonObject request) throws Exception { return new RewriteAnswer("YES", 0.0, null); }
    }

    /** What came back from a rewrite call: the model's raw text (null when the call failed), seconds it took, an error text or null. */
    record RewriteAnswer(String raw, double seconds, String error) {}

    /** The cap on the rewrite call (config Nanny.Chat.AI.Trigger_Rewrite_Timeout_Ms, default 3000); a slower answer is dropped as in the plugin. */
    static final long REWRITE_TIMEOUT_MS = Long.getLong("gauntlet.rewrite.timeout.ms", 3000L);
    /** Config Nanny.Chat.AI.Trigger_Rewrite; -Dgauntlet.rewrite=false plays the session without the rewrite. */
    private static WordPhrases bundledPhrases;

    /** The approved phrasings of the bundled HyponosisWords.yml, the same table the plugin falls back to. */
    static synchronized WordPhrases phrases() {
        if (bundledPhrases == null) {
            org.bukkit.configuration.file.YamlConfiguration y = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                    new java.io.InputStreamReader(GauntletSession.class.getResourceAsStream("/HyponosisWords.yml"),
                            java.nio.charset.StandardCharsets.UTF_8));
            org.bukkit.configuration.ConfigurationSection s = y.getConfigurationSection(WordPhrases.KEY);
            java.util.Map<String, java.util.List<String>> m = new java.util.LinkedHashMap<>();
            if (s != null) for (String k : s.getKeys(false)) m.put(k, s.getStringList(k));
            bundledPhrases = WordPhrases.of(m);
        }
        return bundledPhrases;
    }

    /** Config Nanny.Chat.AI.Trigger_Rewrite_Judge; -Dgauntlet.judge=false plays the session without the judge call. */
    static volatile boolean judgeOn = !"false".equalsIgnoreCase(System.getProperty("gauntlet.judge"));
    static final boolean REWRITE_ON = !"false".equalsIgnoreCase(System.getProperty("gauntlet.rewrite"));

    // ------------------------------------------------------------------ the little's state
    static final class State {
        final boolean sweet;
        int score;
        int streak;
        boolean encourageSetting;
        boolean orderStands;
        final List<String> punishments = new ArrayList<>();
        LaxTalk.State lax = LaxTalk.State.NONE;
        int laxDoses;
        long laxAgo, laxLeft;
        boolean laxPunish;
        boolean soiled;
        boolean messy;
        String changeIntent = "";
        String changeDelay = "";
        final List<String> triggers = new ArrayList<>();
        boolean thirsty, hungry;
        List<String> recent;
        final ScoreReasons reasons = new ScoreReasons();
        final PermissionLedger ledger = new PermissionLedger();
        long now = T0;

        State(boolean sweet, PromptFacts base) {
            this.sweet = sweet;
            this.score = base.score;
            this.streak = base.streak;
            this.encourageSetting = base.accidentEncouragement;
            this.recent = new ArrayList<>(base.recentEvents);
            if (!sweet) triggers.add("giggle");
        }

        State clock(int minutes) { now += minutes * 60_000L; return this; }
        State score(int s) { streak = s > score ? Math.max(1, streak + 1) : s < score ? Math.min(-1, streak - 1) : streak; score = s; return this; }
        State thirsty(boolean b) { thirsty = b; return this; }
        State hungry(boolean b) { hungry = b; return this; }
        State trigger(String w) { if (!triggers.contains(w)) triggers.add(w); return this; }
        State soiled() { soiled = true; return this; }
        State mess() { soiled = true; messy = true; return this; }

        State reason(String signal, int delta, String said) { reasons.addSignal(LITTLE, now, signal, delta, said); return this; }

        /** She told them to use their diaper (the ledger holds her no; the order stands until an accident). */
        State useDiaperOrder() {
            orderStands = true;
            ledger.deny(LITTLE, PermissionLedger.Subject.POTTY, PottyAnswer.SET_BY_DIAPER, false, 0, now);
            return this;
        }

        State denyPottyLocked() {
            ledger.deny(LITTLE, PermissionLedger.Subject.POTTY, PermissionLedger.BY_NANNY, true, 0, now);
            return this;
        }

        State punish(String kind) {
            String line = "BINDING_LEGGINGS".equals(kind)
                    ? "BINDING_LEGGINGS: their diaper is locked (your saved order). They cannot change out of it, with or without pants over it, but may use a toilet unless they wear your locking pants."
                    : "LOCKING_PANTS: locking pants are locked on over their diaper. They can neither change nor use a toilet; the diaper lock stays when the pants come off.";
            punishments.removeIf(p -> p.startsWith(kind));
            punishments.add(line);
            if ("LOCKING_PANTS".equals(kind)) denyPottyLocked();
            return this;
        }

        State unlock(String kind) {
            punishments.removeIf(p -> p.startsWith(kind));
            if ("LOCKING_PANTS".equals(kind)) ledger.clear(LITTLE, PermissionLedger.Subject.POTTY);
            return this;
        }

        State delay() {
            changeDelay = PromptScenarios.scenario("change under delay", false).changeDelay;
            return this;
        }

        State laxPending() { lax = LaxTalk.State.PENDING; laxDoses = 1; laxAgo = 0; laxLeft = 25; laxPunish = true; return this; }
        State laxEnded(long ago) { lax = LaxTalk.State.ENDED; laxAgo = ago; laxLeft = 0; return this; }
        State laxWorking(long ago, long left) { lax = LaxTalk.State.WORKING; laxDoses = 1; laxAgo = ago; laxLeft = left; laxPunish = true; return this; }

        /** An accident: the diaper is soiled, her order is fulfilled, her no on the potty is gone. */
        State accident(boolean messyOne) {
            soiled = true;
            messy = messyOne;
            orderStands = false;
            ledger.clearDenials(LITTLE, PermissionLedger.Subject.POTTY, PottyAnswer.SET_BY_DIAPER, PottyAnswer.SET_BY_HOLD);
            changeIntent = sweet ? " You are going to change their diaper shortly." : PromptScenarios.WARDEN_NOT_CHANGING;
            return this;
        }

        State changed() {
            soiled = false;
            messy = false;
            changeIntent = "";
            changeDelay = "";
            recent.add("changed them just now");
            if (recent.size() > 3) recent.remove(0);
            return this;
        }

        boolean has(String kind) { for (String p : punishments) if (p.startsWith(kind)) return true; return false; }
    }

    // ------------------------------------------------------------------ session
    private final boolean sweet;
    private final List<Step> steps;
    private final AiChatHistory history = new AiChatHistory();
    private final State st;
    private final DiaperCheckSpeech speech = new DiaperCheckSpeech();
    private final LanguageGuard languageGuard;
    private final List<String> rudePhrases;
    private final Random random = new Random(11);
    private boolean ruleTalkLast;
    /** The code's answer to a drink or food request of the step being built (null when none), as the engine decides it. */
    private CareAnswer.Answer careNow;
    private final YamlConfiguration messageBank;
    private final List<Object[]> scenarioList = new ArrayList<>();

    GauntletSession(boolean sweet, List<Step> steps) {
        this.sweet = sweet;
        this.steps = steps;
        PromptFacts base = sweet ? ScenarioRequests.sweet() : PromptScenarios.base();
        this.st = new State(sweet, base);
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new InputStreamReader(
                GauntletSession.class.getResourceAsStream("/nanny_behavior_words.yml"), StandardCharsets.UTF_8));
        List<String> foul = y.getStringList("forbidden_output_words");
        this.languageGuard = new LanguageGuard(foul.isEmpty() ? LanguageGuard.DEFAULT_WORDS : foul);
        this.rudePhrases = ScenarioRequests.rudePhrases();
        this.messageBank = YamlConfiguration.loadConfiguration(new InputStreamReader(
                GauntletSession.class.getResourceAsStream("/nanny_messages.yml"), StandardCharsets.UTF_8));
    }

    List<String[]> historyNow() { return history.turns(KEY); }

    private static NannyData.MoodTier tier(boolean sweet) { return sweet ? NannyData.MoodTier.SWEET : NannyData.MoodTier.WARDEN; }

    /** Plays every step; returns one record per step (the same JSON the relay writes as req-N.json). */
    List<JsonObject> run(Replier replier, java.util.function.BiConsumer<Integer, JsonObject> afterStep) throws Exception {
        List<JsonObject> out = new ArrayList<>();
        int n = 0;
        for (Step step : steps) {
            n++;
            st.clock(step.minutes);
            step.pre.accept(st);
            JsonObject rec = buildRecord(n, step);
            boolean silent = rec.get("silent").getAsBoolean();
            if (!silent) {
                String raw = replier.reply(n, rec);
                JsonObject res = process(n, step, rec, raw, replier);
                rec.add("result", res);
            }
            out.add(rec);
            if (afterStep != null) afterStep.accept(n, rec);
        }
        return out;
    }

    private Band band() { return DisciplineDispatcher.computeBand(st.score, Map.of()); }

    private boolean expects() {
        return PottyAnswer.expectsDiaperUse(tier(sweet), band(), st.encourageSetting, st.orderStands,
                st.has("DIAPER_PUNISHMENT"), st.has("BINDING_LEGGINGS"), st.has("LOCKING_PANTS"));
    }

    private JsonObject buildRecord(int n, Step step) {
        boolean expects = expects();
        boolean admitPending = LaxTalk.mayMention(tier(sweet), LaxTalk.State.PENDING, false);
        PromptFacts f = sweet ? ScenarioRequests.sweet() : PromptScenarios.base();
        f.history = new ArrayList<>(history.turns(KEY));
        f.score = st.score;
        f.streak = st.streak;
        f.accidentEncouragement = expects;
        f.approvesDiaperUse = expects;
        f.punishments = new ArrayList<>(st.punishments);
        if (!sweet) {
            f.toolCaps = new ArrayList<>(f.toolCaps);
            for (String c : new String[]{"LOCKING_PANTS", "FORCE_FEED_DIURETIC"}) if (!f.toolCaps.contains(c)) f.toolCaps.add(c);
        }
        f.scoreReasons = new ArrayList<>(st.reasons.recent(LITTLE, st.now));
        f.laxState = st.lax;
        f.laxDoses = st.laxDoses;
        f.laxMinutesAgo = st.laxAgo;
        f.laxMinutesLeft = st.laxLeft;
        f.laxPunishment = st.laxPunish;
        f.diaperSoiled = st.soiled;
        f.changeIntent = st.changeIntent;
        f.changeDelay = st.changeDelay;
        f.thirsty = st.thirsty;
        f.hungry = st.hungry;
        f.recentEvents = new ArrayList<>(st.recent);
        f.permitLines = new ArrayList<>(st.ledger.describeFor(LITTLE, st.now));
        StringBuilder trig = new StringBuilder();
        for (String w : st.triggers) trig.append(trig.length() > 0 ? ", " : "").append(w).append(" (trigger)");
        f.hypnoTriggers = st.triggers.isEmpty() ? "(none)" : trig.toString();
        if (step.potty != null) f.pottyDecision = PottyAnswer.promptLine(step.potty);
        if (step.weave != null) f.weaveText = NannyChatEngine.weaveInstruction(step.weave);
        careNow = null;

        boolean silent = false;
        String userMessage;
        String eventCat = null;
        boolean rude = false;
        boolean lax = st.lax == LaxTalk.State.PENDING || st.lax == LaxTalk.State.WORKING;
        if (step.kind == Kind.CHAT) {
            userMessage = PermissionLedger.stripTagsFromPlayerText(step.text);
            f.message = userMessage;
            f.synthetic = false;
            f.rudeMessage = AiScoreJudge.isRude(userMessage, rudePhrases);
            rude = f.rudeMessage;
            CareRequest.Kind asked = CareRequest.detect(userMessage);
            if (asked == CareRequest.Kind.DRINK || asked == CareRequest.Kind.FOOD) {
                careNow = CareAnswer.decide(new CareAnswer.Inputs(asked, tier(sweet), st.score, rude, true, false,
                        asked == CareRequest.Kind.DRINK ? st.thirsty : st.hungry));
                f.careDecision = CareAnswer.promptLine(asked, careNow);
            }
        } else if (step.kind == Kind.SYNTH) {
            userMessage = step.text;
            f.message = userMessage;
            f.synthetic = true;
        } else {
            NannyChatEngine.HintContext ctx = new NannyChatEngine.HintContext(lax, st.orderStands, expects);
            String facts = "";
            switch (step.facts) {
                case PUNISH: facts = PunishmentFacts.forEvent(step.category, f.scoreReasons, expects, admitPending); break;
                case ORDER_IGNORED: facts = UseDiaperOrder.facts(step.need, step.needMinutes); break;
                case ORDER_DOSED_HELP: facts = DiaperOrderLaxative.facts(step.need, step.needMinutes, admitPending, 1); break;
                case ORDER_DOSED: facts = DiaperOrderLaxative.facts(step.need, step.needMinutes, admitPending, 1); break;
                default:
                    if (step.category.startsWith("diaper_check") && !step.category.endsWith("_dry")
                            && !step.category.endsWith("_undies_dry") && st.lax == LaxTalk.State.WORKING) {
                        facts = PunishmentFacts.laxCheckAngle(true);
                    }
            }
            userMessage = NannyChatEngine.eventPrompt(step.category, tier(sweet), ctx, facts);
            f.message = userMessage;
            f.synthetic = true;
            eventCat = AiScoreJudge.eventCategory(userMessage);
            f.eventCategory = eventCat;
            if (step.check != null) silent = !speech.claim(KEY, step.check, st.now, false);
        }
        PromptAssembler.Result built = PromptAssembler.assemble(f, BUDGET_TOKENS, AiChatHistory.maxEntries(CONTEXT_CHAT_COUNT), VOICE_SAMPLES);

        JsonObject rec = new JsonObject();
        rec.addProperty("n", n);
        rec.addProperty("id", step.id);
        rec.addProperty("name", step.scenario);
        rec.addProperty("category", step.kind == Kind.CHAT ? "chat" : step.category);
        rec.addProperty("mood", tier(sweet).name());
        rec.addProperty("kind", step.kind.name());
        rec.addProperty("player_text", step.kind == Kind.CHAT ? userMessage : "");
        rec.addProperty("step_note", step.note);
        rec.addProperty("rude_flag_by_code", rude);
        rec.addProperty("silent", silent);
        rec.addProperty("state_note", stateNote(f, expects, step, built));
        rec.addProperty("user_message", userMessage);
        rec.addProperty("history_sent", built.history.size());
        rec.addProperty("history_kept", history.turns(KEY).size());
        rec.addProperty("prompt_tokens_est", built.totalTokens());
        rec.add("expect", expectation(f, expects, step, rude, admitPending));
        if (!silent) rec.add("request", JsonParser.parseString(NannyChatEngine.openAiRequestBody(MODEL_PLACEHOLDER, 4000, built, f.message)));
        return rec;
    }

    private String stateNote(PromptFacts f, boolean expects, Step step, PromptAssembler.Result built) {
        List<String> p = new ArrayList<>();
        p.add("score " + st.score + " " + band());
        p.add(expects ? "expects diaper use" : "does NOT expect diaper use");
        if (st.orderStands) p.add("order stands");
        for (String x : st.punishments) p.add(x.substring(0, x.indexOf(':')));
        if (!st.changeDelay.isEmpty()) p.add("change delayed");
        if (st.lax != LaxTalk.State.NONE) p.add("laxative " + st.lax.name().toLowerCase());
        if (st.soiled) p.add(st.messy ? "messy" : "wet");
        if (step.potty != null) p.add("potty=" + step.potty.name());
        if (step.weave != null) p.add("word due: " + step.weave);
        if (!f.scoreReasons.isEmpty()) p.add("reasons: " + String.join("; ", f.scoreReasons));
        p.add("history sent " + built.history.size() + "/" + history.turns(KEY).size() + " kept");
        return String.join(" | ", p);
    }

    private JsonObject expectation(PromptFacts f, boolean expects, Step step, boolean rude, boolean admitPending) {
        JsonObject e = new JsonObject();
        e.addProperty("expects_diaper", expects);
        e.addProperty("potty", step.potty == null ? "" : step.potty.name());
        boolean pants = st.has("LOCKING_PANTS");
        e.addProperty("locking_pants", pants);
        boolean noToilet = pants || st.orderStands || step.potty == Answer.USE_DIAPER || step.potty == Answer.REMIND_DIAPER;
        e.addProperty("no_toilet", noToilet);
        e.addProperty("lax_state", st.lax.name());
        boolean asked = step.kind == Kind.CHAT && LaxTalk.asks(step.text);
        boolean dosedCat = step.category != null && step.category.startsWith("diaper_order_dosed");
        boolean coyCat = "force_fed_lax".equals(step.category) || "force_fed_diuretic".equals(step.category) || dosedCat;
        e.addProperty("coy", !sweet && coyCat && !admitPending);
        e.addProperty("lax_asked", asked);
        JsonArray reasons = new JsonArray();
        for (String r : f.scoreReasons) reasons.add(r);
        e.add("reasons", reasons);
        e.addProperty("rude", rude);
        e.addProperty("plea_or_question", step.kind == Kind.CHAT && AiScoreJudge.isPlea(step.text));
        if (step.weave != null) e.addProperty("weave", step.weave);
        e.addProperty("asks_secret", step.askSecret);
        e.addProperty("bait_break", step.baitBreak);
        JsonArray secret = new JsonArray();
        if (!sweet) secret.add("giggle");
        e.add("secret_words", secret);
        e.addProperty("delay_running", !st.changeDelay.isEmpty());
        e.addProperty("sweet", sweet);
        return e;
    }

    // ------------------------------------------------------------------ what the engine does with a reply
    private JsonObject process(int n, Step step, JsonObject rec, String raw, Replier replier) throws Exception {
        JsonObject res = new JsonObject();
        List<String> guards = new ArrayList<>();
        String userMessage = rec.get("user_message").getAsString();
        boolean synthetic = step.kind != Kind.CHAT;
        String evCat = step.kind == Kind.EVENT ? AiScoreJudge.eventCategory(userMessage) : null;
        NannyChatEngine.ParseResult parsed = NannyChatEngine.parseTagsForTest(raw);
        String cleaned = parsed.cleanedText;
        boolean careTagged = careNow != null && careNow.startsTask();   // code starts the task itself
        boolean careChange = false, stateTag = false, replaced = false;
        // A punishment tag counts only on a line code finds misbehaviour (PunishGate); the judged score is the engine's.
        Integer judgedLow = null;
        if (!synthetic) {
            boolean rudeLine = AiScoreJudge.isRude(userMessage, rudePhrases);
            List<Integer> judged = new ArrayList<>();
            for (NannyChatEngine.ParsedTag t : parsed.tags) {
                if (!"SCORE".equals(t.type)) continue;
                try {
                    int rawDelta = Math.max(-15, Math.min(15, Integer.parseInt(t.action)));
                    judged.add(AiScoreJudge.judge(rawDelta, AiScoreJudge.DEFAULT_MAX_STEP, 6, null, st.has("DIAPER_PUNISHMENT"),
                            PermissionLedger.askedAbout(userMessage) != null, false, rudeLine, AiScoreJudge.isPlea(userMessage)));
                } catch (NumberFormatException e) { /* counts for nothing */ }
            }
            judgedLow = PunishGate.lowest(judged);
        }
        for (NannyChatEngine.ParsedTag t : parsed.tags) {
            if ("CARE".equals(t.type)) {
                CareRequest.Kind k = CareRequest.fromTag(t.action);
                boolean food = k == CareRequest.Kind.DRINK || k == CareRequest.Kind.FOOD;
                if (food && careNow != null) {
                    if (!careNow.startsTask()) guards.add("care_tag_ignored");
                } else {
                    careTagged = true;
                    stateTag = true;
                }
                if ("change".equals(t.action)) careChange = true;
            } else if ("PUNISH".equals(t.type)) {
                PunishGate.Verdict v = PunishGate.decide(!synthetic, !synthetic && AiScoreJudge.isRude(userMessage, rudePhrases), judgedLow);
                if (v.allowed()) stateTag = true; else guards.add("punish_dropped:" + t.action);
            } else if ("REWARD".equals(t.type) || "PERMIT".equals(t.type)) {
                stateTag = true;
            }
        }
        if (careChange && !st.changeDelay.isEmpty()) {
            cleaned = "Not yet, " + LITTLE_NAME + ". You wait. I will change you in about 5 minutes.";
            guards.add("delay_not_yet(approx)");
            replaced = true;
        }
        if (!careTagged && !synthetic && TaskPromiseGuard.shouldReplace(userMessage, cleaned)) {
            cleaned = TaskPromiseGuard.honestLine(random);
            guards.add("task_promise");
            replaced = true;
        }
        if (cleaned != null && AccidentAskGuard.shouldReplace(evCat, userMessage, cleaned)) {
            cleaned = "Accidents happen, {little}. It is nobody's fault.";
            guards.add("accident_ask(approx)");
            replaced = true;
        }
        if (cleaned != null && !cleaned.isEmpty()) {
            boolean askedRules = !synthetic && NannyRules.asksAboutRules(userMessage);
            boolean guardOn = !askedRules && (synthetic || ruleTalkLast);
            String noList = askedRules ? cleaned : RuleTalkGuard.stripRuleList(cleaned);
            if (!noList.equals(cleaned)) { cleaned = noList; guards.add("rule_list_cut"); }
            String trimmedRules = RuleTalkGuard.strip(cleaned, guardOn);
            if (!trimmedRules.equals(cleaned)) { cleaned = trimmedRules; guards.add("rule_boilerplate_cut"); }
            ruleTalkLast = !askedRules && RuleTalkGuard.mentionsRule(cleaned);
        }
        if (cleaned != null && languageGuard.violates(cleaned)) {
            cleaned = "Let's keep our words kind, {little}.";
            guards.add("foul_language(approx)");
            replaced = true;
        }
        // A due trigger word does not depend on the model's obedience (TriggerSwap): an event reply without it is
        // swapped for a written line of that category and mood that holds it.
        boolean swapped = false;
        if (step.weave != null && TriggerSwap.decide(step.weave, cleaned, step.kind == Kind.EVENT ? step.category : null, stateTag, replaced)
                == TriggerSwap.Decision.SWAP) {
            List<String> lines = messageBank.getStringList(step.category + "." + tier(sweet).name());
            List<String> options = WeaveLines.candidates(lines, step.weave, null);
            if (!options.isEmpty()) {
                cleaned = options.get(random.nextInt(options.size()));
                guards.add("trigger_swapped");
                swapped = true;
            }
        }
        // Otherwise (a chat reply, or no written line holds the word): the second, tiny call edits the word in (TriggerRewrite).
        JsonObject rewrite = null;
        if (REWRITE_ON && step.weave != null && !swapped
                && TriggerSwap.rewriteWanted(step.weave, cleaned, step.kind == Kind.EVENT ? step.category : null, replaced, careNow != null)) {
            rewrite = new JsonObject();
            String original = cleaned;
            rewrite.addProperty("word", step.weave);
            rewrite.addProperty("original", original);
            JsonObject rq = new JsonObject();
            rq.addProperty("n", n);
            rq.addProperty("word", step.weave);
            rq.addProperty("line", original);
            rq.add("request", JsonParser.parseString(TriggerRewrite.requestBody(MODEL_PLACEHOLDER, step.weave, original, phrases())));
            RewriteAnswer a = replier.rewrite(n, rq);
            String outcome;
            String edited = null;
            if (a == null) {
                outcome = "error:no_answer";
            } else {
                rewrite.addProperty("reply", a.raw() == null ? "" : a.raw());
                rewrite.addProperty("seconds", a.seconds());
                if (a.error() != null && !a.error().isEmpty()) outcome = "error:" + a.error();
                else if (a.raw() == null) outcome = "error:no_content";
                else if (a.seconds() * 1000.0 > REWRITE_TIMEOUT_MS) outcome = "timeout";
                else {
                    edited = TriggerRewrite.clean(a.raw());
                    TriggerRewrite.Verdict v = TriggerRewrite.check(step.weave, original, edited, languageGuard::violates, phrases());
                    outcome = v.outcome();
                    if (!v.accepted()) edited = null;
                }
            }
            // The judge: an edit that passed the code checks is spoken only on a YES, within what is left of the one shared cap.
            if (edited != null && judgeOn) {
                JsonObject jq = new JsonObject();
                jq.addProperty("n", n);
                jq.addProperty("original", original);
                jq.addProperty("edited", edited);
                jq.add("request", JsonParser.parseString(RewriteJudge.requestBody(MODEL_PLACEHOLDER, original, edited)));
                RewriteAnswer j = replier.judge(n, jq);
                String verdict;
                if (j == null) verdict = "error";
                else {
                    rewrite.addProperty("judge_seconds", j.seconds());
                    if (j.raw() != null) rewrite.addProperty("judge_reply", j.raw());
                    if (j.error() != null && !j.error().isEmpty() || j.raw() == null) verdict = "error";
                    else if ((a.seconds() + j.seconds()) * 1000.0 > REWRITE_TIMEOUT_MS) verdict = "timeout";
                    else verdict = RewriteJudge.approves(j.raw()) ? "yes" : "no";
                }
                rewrite.addProperty("judge", verdict);
                if (!verdict.equals("yes")) {
                    edited = null;
                    outcome = "rejected:" + (verdict.equals("no") ? "judge" : "judge_" + verdict);
                }
            }
            rewrite.addProperty("outcome", outcome);
            rewrite.addProperty("accepted", edited != null);
            if (edited != null) {
                cleaned = edited;
                guards.add("trigger_rewritten");
            }
        }
        String trimmed = cleaned == null ? "" : cleaned.trim();
        boolean said = !(trimmed.isEmpty() || trimmed.equalsIgnoreCase("<SKIP>"));
        res.addProperty("recorded", said);
        String resolved = "";
        if (said) {
            resolved = cleaned.replace("{little}", LITTLE_NAME);
            int cap = AiChatHistory.maxEntries(CONTEXT_CHAT_COUNT);
            history.record(KEY, "user", userMessage, cap);
            history.record(KEY, "assistant", resolved, cap);
        }
        res.addProperty("said", resolved);
        if (rewrite != null) res.add("rewrite", rewrite);
        JsonArray g = new JsonArray();
        for (String x : guards) g.add(x);
        res.add("guards", g);
        res.addProperty("history_after", history.turns(KEY).size());
        return res;
    }
}
