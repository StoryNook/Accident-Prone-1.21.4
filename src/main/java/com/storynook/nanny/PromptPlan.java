package com.storynook.nanny;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Which parts of the AI system prompt matter for THIS message (pure code, no Bukkit, unit tested).
 *
 * The prompt is split into named sections. Each has a tier (how often it is needed), a priority (the
 * order sections are kept in when the budget is tight) and a cheap relevance test on the message, the
 * event name and her state. {@link PromptAssembler} turns the relevant sections into text within the
 * token budget.
 *
 * ALWAYS: a small core, kept whatever happens. SOMETIMES: only when a check says it matters now
 * (the little asked for the potty, an accident, a care request, a punishment is running...).
 * RARE: only when directly asked about (the rule list, what she can do in the world, her past).
 */
public final class PromptPlan {
    private PromptPlan() {}

    public enum Tier { ALWAYS, SOMETIMES, RARE }

    /** The sections, declared in the order they appear in the prompt. The second number is the keep-priority (lower = kept longer). */
    public enum Sec {
        CORE("core", Tier.ALWAYS, 0),
        POTTY("pot", Tier.SOMETIMES, 10),
        ACCIDENT("acc", Tier.SOMETIMES, 20),
        STATE("stt", Tier.SOMETIMES, 31),
        DELAY("dly", Tier.SOMETIMES, 21),
        PUNISH("pun", Tier.SOMETIMES, 22),
        LAX("lax", Tier.SOMETIMES, 25),
        PERMIT("prm", Tier.SOMETIMES, 24),
        CARE("car", Tier.SOMETIMES, 23),
        NEEDS("nee", Tier.SOMETIMES, 32),
        SUPPLIES("sup", Tier.SOMETIMES, 40),
        SCORE("sco", Tier.SOMETIMES, 30),
        STANDING("std", Tier.SOMETIMES, 33),
        DISCIPLINE("dsc", Tier.SOMETIMES, 34),
        RULES("rul", Tier.RARE, 50),
        CANDO("can", Tier.RARE, 51),
        POWERS("pow", Tier.RARE, 54),
        EVENTS("evt", Tier.RARE, 53),
        SCENE("scn", Tier.RARE, 52),
        NEARBY("nby", Tier.SOMETIMES, 41),
        WEAVE("wev", Tier.SOMETIMES, 11),
        ADMIN("adm", Tier.ALWAYS, 1);

        public final String code;
        public final Tier tier;
        public final int priority;

        Sec(String code, Tier tier, int priority) {
            this.code = code;
            this.tier = tier;
            this.priority = priority;
        }
    }

    // ---- cheap checks on the little's words ----

    private static final Pattern ACCIDENT_WORDS = Pattern.compile(
            "\\b(accidents?|wet (myself|the bed|my|again)|wetted|peed|pooped|messed|leaked|leaking|oops|bedwet\\w*|soaked|went in my)\\b");
    private static final Pattern DIAPER_WORDS = Pattern.compile(
            "\\b(diapers?|nappy|nappies|pull-?ups?|underwear|pants|change|changed|changing|dry|wet|soiled|messy|potty|pee|poop|"
          + "bathroom|toilet|rash|sore|leak\\w*|padded|thick|thin|bedwet\\w*|accidents?)\\b");
    private static final Pattern SUPPLY_WORDS = Pattern.compile(
            "\\b(supplies|stock|do you have|have you got|got any|how many|diapers?|bottles?|laxatives?|out of|running low|restock)\\b");
    private static final Pattern TIME_WORDS = Pattern.compile(
            "\\b(night|morning|evening|afternoon|dark|sunset|dusk|sleep|sleepy|bed|bedtime|nap|rain|raining|storm|weather|tonight|late)\\b");
    private static final Pattern ABILITY_WORDS = Pattern.compile(
            "\\b(abilities|what (can|do) you (do|know)|what are you (able|good)|your (job|powers|skills)|chores?|housework|laundry"
          + "|farms?|farming|sugar ?cane|bamboo|crafting|smelting|furnace|restock|tidy up|clean up)\\b");
    private static final Pattern POWER_WORDS = Pattern.compile(
            "\\b(abilities|what (can|do) you (do|know)|what are you (able|good)|your (job|powers|skills))\\b");
    private static final Pattern PAST_WORDS = Pattern.compile(
            "\\b(did you|have you|earlier|last time|how many times|how often|what happened|when did|yesterday|how long ago|remember)\\b");
    private static final Pattern DISCIPLINE_WORDS = Pattern.compile(
            "\\b(punish\\w*|forgive\\w*|sorry|unbind|unlock|let me out|take (it|this) off|release me|set me free|mercy|naughty|"
          + "laxatives?|leash\\w*|hypno\\w*|trap|time ?out|cursed|binding)\\b");
    private static final Pattern HIT_WORDS = Pattern.compile("\\b(hit|punch\\w*|kick\\w*|slap\\w*|bite|smack\\w*|shove\\w*)\\b");
    private static final Pattern RESIST_WORDS = Pattern.compile(
            "\\b(don'?t want|do not want|won'?t|refuse|stop it|get off|let go|put me down|no no)\\b");
    private static final Pattern PUNISH_TALK = Pattern.compile("\\b(punish\\w*|take (it|this) off|thick diaper)\\b");

    private static final String[] ACCIDENT_EVENTS = {"accident_reaction", "bedwetting_reaction"};
    private static final String[] DIAPER_EVENTS = {"accident_reaction", "bedwetting_reaction", "changed_", "equipped_", "change_",
            "pants_", "toilet_", "potty_", "keyword_wet", "keyword_messy", "care_reminder", "bound_in_diaper", "locking_pants", "check_up", "diaper_check"};
    private static final String[] PUNISH_EVENTS = {"punishment_", "bound_in_diaper", "locking_pants", "force_fed", "leashed", "leash_", "hypnotized",
            "toilet_blocked", "pants_", "crib_nap", "mercy_", "binding_removed", "check_up", "change_delay", "change_refused",
            "accident_reaction", "bedwetting_reaction", "potty_disobeyed", "changed_self"};
    private static final String[] DELAY_EVENTS = {"change_delay", "change_refused", "change_interrupted", "changed_ward", "accident_reaction",
            "bedwetting_reaction", "keyword_wet", "keyword_messy"};
    private static final String[] NEED_EVENTS = {"fed_ward", "hydrated_ward", "care_reminder", "keyword_hungry", "keyword_thirsty",
            "low_supplies", "ate_bad_food"};
    private static final String[] SUPPLY_EVENTS = {"low_supplies", "supply_run"};
    private static final String[] SCENE_EVENTS = {"rain_started", "night_warning", "tucked_in", "carried_to_crib", "crib_nap",
            "no_crib_for_bed", "keyword_sleep", "keyword_tired", "idle_night", "idle_raining"};

    static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replace('’', '\'');
    }

    static boolean startsWithAny(String s, String[] prefixes) {
        if (s == null) return false;
        for (String p : prefixes) if (s.startsWith(p)) return true;
        return false;
    }

    // ---- individual tests (public so they can be unit tested on their own) ----

    public static boolean isAccidentTalk(PromptFacts f) {
        return startsWithAny(f.eventCategory, ACCIDENT_EVENTS) || (!f.synthetic && ACCIDENT_WORDS.matcher(lower(f.message)).find());
    }

    public static boolean isDiaperTalk(PromptFacts f) {
        if (startsWithAny(f.eventCategory, DIAPER_EVENTS)) return true;
        if (f.synthetic) return false;
        return CareRequest.detect(f.message) == CareRequest.Kind.CHANGE || DIAPER_WORDS.matcher(lower(f.message)).find();
    }

    public static boolean asksAbilities(PromptFacts f) {
        return !f.synthetic && (TaskPromiseGuard.asksForTask(f.message) || ABILITY_WORDS.matcher(lower(f.message)).find());
    }

    /** The one rule (by id) the message or event is about, or null. Only ids she really has are returned. */
    public static String ruleInvolved(PromptFacts f) {
        String id = null;
        String ev = f.eventCategory;
        String m = lower(f.message);
        if (ev != null) {
            if (ev.startsWith("potty_disobeyed")) id = "ask_potty";
            else if (ev.startsWith("pants_swapped") || ev.startsWith("changed_self") || ev.startsWith("pants_off")
                    || ev.startsWith("pants_dropped")) id = "nanny_changes";
            else if (ev.startsWith("toilet_blocked") || ev.startsWith("binding_removed") || ev.startsWith("locking_pants")) id = "punishments_stand";
            else if (ev.startsWith("change_refused")) id = "accept_care";
        } else if (!f.synthetic) {
            if (f.rudeMessage) id = "manners";
            else if (HIT_WORDS.matcher(m).find()) id = "gentle";
            else if (RESIST_WORDS.matcher(m).find() && DIAPER_WORDS.matcher(m).find()) id = "accept_care";
            else if (PermissionLedger.askedAbout(f.message) == PermissionLedger.Subject.CHANGE_SELF) id = "nanny_changes";
            else if (PUNISH_TALK.matcher(m).find() && DIAPER_WORDS.matcher(m).find()) id = "punishments_stand";
        }
        if (id == null) return null;
        for (String[] r : f.rules) if (r[0].equals(id)) return id;
        return null;
    }

    /** true when she should be shown the whole list of what she expects (the little asks about the rules). */
    public static boolean wantsFullRules(PromptFacts f) {
        return !f.synthetic && NannyRules.asksAboutRules(f.message);
    }

    // ---- the plan ----

    /** The sections that matter for this request, most important first (core always first). */
    public static List<Sec> relevant(PromptFacts f) {
        List<Sec> out = new ArrayList<>();
        boolean little = f.relationship == SpeakerRelationship.LITTLE;
        boolean real = !f.synthetic;
        String ev = f.eventCategory;
        String m = lower(f.message);
        CareRequest.Kind care = real ? CareRequest.detect(f.message) : null;
        PermissionLedger.Subject asked = real ? PermissionLedger.askedAbout(f.message) : null;
        boolean punished = !f.punishments.isEmpty();
        boolean disciplineTalk = real && DISCIPLINE_WORDS.matcher(m).find();

        out.add(Sec.CORE);
        if (!f.adminOverride.isBlank()) out.add(Sec.ADMIN);
        if (real && little && !f.pottyDecision.isBlank()) out.add(Sec.POTTY);
        if (!f.weaveText.isBlank()) out.add(Sec.WEAVE);
        if (little && isAccidentTalk(f)) out.add(Sec.ACCIDENT);
        if (little && !f.changeDelay.isBlank() && (real || startsWithAny(ev, DELAY_EVENTS))) out.add(Sec.DELAY);
        if (little && punished && (real || startsWithAny(ev, PUNISH_EVENTS))) out.add(Sec.PUNISH);
        if (little && LaxTalk.speak(f.mood, f.laxState, real && LaxTalk.asks(f.message), ev, !f.pottyDecision.isBlank())) out.add(Sec.LAX);
        if (little && real && care != null) out.add(Sec.CARE);
        if (little && real && asked != null && asked != PermissionLedger.Subject.POTTY) out.add(Sec.PERMIT);
        if (little && real) out.add(Sec.SCORE);
        if (little && isDiaperTalk(f)) out.add(Sec.STATE);
        if (little && (f.hungry || f.thirsty) && (real || startsWithAny(ev, NEED_EVENTS))) out.add(Sec.NEEDS);
        if (little && real && (Math.abs(f.score) >= 30 || disciplineTalk)) out.add(Sec.STANDING);
        if (little && real && (!f.toolCaps.isEmpty() || punished)
                && (f.score <= f.warnThreshold || f.rudeMessage || punished || disciplineTalk)) out.add(Sec.DISCIPLINE);
        if (!f.supplies.isBlank() && ((real && (care != null || SUPPLY_WORDS.matcher(m).find())) || startsWithAny(ev, SUPPLY_EVENTS))) {
            out.add(Sec.SUPPLIES);
        }
        if (real && !f.nearby.isEmpty()) out.add(Sec.NEARBY);
        if (little && !f.rules.isEmpty() && (wantsFullRules(f) || ruleInvolved(f) != null)) out.add(Sec.RULES);
        if (real && !f.canDoText.isBlank() && asksAbilities(f)) out.add(Sec.CANDO);
        if (real && !f.fragments.isEmpty() && POWER_WORDS.matcher(m).find()) out.add(Sec.POWERS);
        if (real && !f.recentEvents.isEmpty() && PAST_WORDS.matcher(m).find()) out.add(Sec.EVENTS);
        if (!f.timeOfDay.isBlank() && ((real && TIME_WORDS.matcher(m).find()) || startsWithAny(ev, SCENE_EVENTS))) out.add(Sec.SCENE);

        // Most important first; the sort is stable so equal priorities keep their order.
        out.sort((a, b) -> Integer.compare(a.priority, b.priority));
        return out;
    }
}
