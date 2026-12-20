package com.storynook.nanny;

import java.util.ArrayList;
import java.util.List;

/**
 * Everything the AI system prompt may need to know for ONE request, as plain data (no Bukkit).
 * {@link NannyChatEngine} fills it from the game; {@link PromptPlan} decides which parts matter for
 * this message and {@link PromptAssembler} builds the prompt from them. Unit tests fill it by hand.
 */
public final class PromptFacts {
    // --- her and the speaker ---
    public String nannyName = "Nanny";
    /** Her voice as a lower-case word ("caring"); for CUSTOM it is the custom tone. */
    public String moodLabel = "caring";
    public NannyData.MoodTier mood = NannyData.MoodTier.CARING;
    public boolean accidentEncouragement;
    public SpeakerRelationship relationship = SpeakerRelationship.LITTLE;
    public String speakerName = "someone";
    /** PetNames.promptLine(...) for a little; empty otherwise. */
    public String petNameLine = "";
    public boolean replyGateOn = true;

    // --- the message ---
    /** The text of the user turn this prompt is for (a player's words, or the plugin's own "*event:" prompt). */
    public String message = "";
    /** True for the plugin's own prompts (events, log-in greeting, being punched): nobody typed it. */
    public boolean synthetic;
    /** The event name of an "*event: name" prompt, else null. */
    public String eventCategory;
    /** The little's own words matched a rude phrase (decided by code before asking). */
    public boolean rudeMessage;

    // --- scoring and discipline ---
    public int score;
    public int streak;
    public int scoreStep = AiScoreJudge.DEFAULT_MAX_STEP;
    public int rudeStep = 6;
    /** The score below which the little counts as trending naughty (config Nanny_Behavior_Score_Threshold_Warn). */
    public int warnThreshold = -20;
    /** Capability names she may use as discipline (allowed for her mood and switched on in the config). */
    public List<String> toolCaps = new ArrayList<>();
    public String hypnoTriggers = "(none)";
    /** One line per punishment that is really in force on this little. */
    public List<String> punishments = new ArrayList<>();
    /** The laxative she gave (LaxWiring.fill): NONE when she has no dose to speak of. */
    public LaxTalk.State laxState = LaxTalk.State.NONE;
    public int laxDoses;
    /** Minutes since the first dose of this run, and minutes the effect should still work. */
    public long laxMinutesAgo;
    public long laxMinutesLeft;
    public boolean laxPunishment;
    /** Why the score fell lately (ScoreReasons.recent), newest first; empty when nothing is known. */
    public List<String> scoreReasons = new ArrayList<>();
    /** Her stance is that diaper use is wanted (PunishmentFacts.approvesDiaperUse). */
    public boolean approvesDiaperUse;

    // --- decisions made by code for this turn ---
    /** PottyAnswer's sentence for this turn, "" when the little did not ask for the potty. */
    public String pottyDecision = "";
    /** The quiet suggestion block for this turn ("" most of the time). */
    public String weaveText = "";
    /** CareAnswer's sentence for this turn (a drink or food request), "" when none. */
    public String careDecision = "";
    /** Her yes/no decisions on permissions (PermissionLedger.describeFor). */
    public List<String> permitLines = new ArrayList<>();
    /** "" when no delay is running. */
    public String changeDelay = "";

    // --- the little right now ---
    public boolean diaperSoiled;
    /** changeIntent(): whether she is about to change them ("" when the diaper is dry). */
    public String changeIntent = "";
    public boolean hungry;
    public boolean thirsty;
    public String supplies = "";
    public List<String> nearby = new ArrayList<>();
    public String timeOfDay = "";
    public boolean raining;

    // --- things she knows ---
    /** Active rules for her mood as {id, text}. */
    public List<String[]> rules = new ArrayList<>();
    /** Prose of every capability she has (nanny_personalities.yml), placeholders filled. */
    public List<String> fragments = new ArrayList<>();
    /** TaskPromiseGuard.promptSection(farms): what she can really do in the world. */
    public String canDoText = "";
    /** Short lines about the last things she did for this little (newest last). */
    public List<String> recentEvents = new ArrayList<>();
    /** The server's own extra instructions (Nanny.Chat.AI.System_Prompt). */
    public String adminOverride = "";

    // --- history and voice (candidates; the assembler decides how many fit) ---
    /** Past turns {role, content}, oldest first. */
    public List<String[]> history = new ArrayList<>();
    /** Example lines in her voice, already in random order and with placeholders filled. */
    public List<String> voicePool = new ArrayList<>();
}
