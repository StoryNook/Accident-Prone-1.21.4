package com.storynook.nanny;

import java.util.List;
import java.util.Locale;

/**
 * The words of each prompt section (pure code, no Bukkit). Short on purpose: a small local model follows
 * a short prompt much better than a long one, and a section is only written when {@link PromptPlan}
 * says it matters for the message.
 */
public final class PromptText {
    private PromptText() {}

    /** The content rule, one sentence in the core. The same rule is also enforced in code by {@link LanguageGuard}. */
    public static final String CONTENT_RULE = "Never use cursing or foul language, in any mood.";

    /** The text of one section for these facts; "" when it has nothing to say. */
    public static String render(PromptPlan.Sec sec, PromptFacts f) {
        switch (sec) {
            case CORE: return core(f);
            case POTTY: return f.pottyDecision;
            case ACCIDENT: return accident(f);
            case STATE: return state(f);
            case DELAY: return f.changeDelay.trim();
            case PUNISH: return punish(f);
            case LAX: return lax(f);
            case PERMIT: return permit(f);
            case CARE: return care(f);
            case NEEDS: return needs(f);
            case SUPPLIES: return "Your supplies right now:" + f.supplies;
            case SCORE: return score(f);
            case STANDING: return "Their record with you: " + f.score + " (" + scoreGloss(f.score) + "), recent trend "
                    + (f.streak > 0 ? "+" : "") + f.streak + ".";
            case DISCIPLINE: return discipline(f);
            case RULES: return rules(f);
            case CANDO: return f.canDoText.trim();
            case POWERS: return powers(f);
            case EVENTS: return events(f);
            case SCENE: return "It is " + f.timeOfDay + (f.raining ? ", and it is raining." : ".");
            case NEARBY: return "Also nearby: " + String.join(", ", f.nearby) + ".";
            case WEAVE: return f.weaveText.trim();
            case ADMIN: return f.adminOverride.trim();
            default: return "";
        }
    }

    static String core(PromptFacts f) {
        StringBuilder sb = new StringBuilder();
        sb.append("You are ").append(f.nannyName).append(", a ").append(f.moodLabel)
          .append(" caregiver NPC in a Minecraft roleplay server. ");
        sb.append(f.replyGateOn
                ? "Normally answer; if a message is clearly not meant for you, reply with just <SKIP>."
                : "Most messages are not meant for you: reply with just <SKIP> unless one uses your name, asks you something, or answers what you just said.");
        sb.append("\nSpeak to ").append(f.speakerName).append(" directly, in first person: \"I\" and \"me\", sometimes your own name, ")
          .append("\"Nanny\" only rarely. Reply in one or two short sentences: no *actions*, no emoji, no repeating back what they said, ")
          .append("never break character. ").append(CONTENT_RULE);
        sb.append("\nYou can only talk here (the plugin does the care): never say an action is happening right now (\"here you go\", ")
          .append("\"eat up\", \"hold still\"), and never promise work you cannot do.");
        switch (f.relationship) {
            case LITTLE:
                sb.append("\n").append(f.speakerName).append(" is your little: react as their caregiver and call them by name.");
                if (!f.petNameLine.isBlank()) sb.append(" ").append(f.petNameLine);
                if (!f.synthetic) {
                    sb.append("\nStart every reply with a tag like <SCORE:+0> (a whole number), even before <SKIP>.");
                }
                break;
            case OWNER:
                sb.append("\n").append(f.speakerName).append(" is your owner, who placed you here: answer respectfully with a touch more detail, ")
                  .append("and consider their words as instructions. No discipline or score tags for them.");
                break;
            default:
                sb.append("\n").append(f.speakerName).append(" is a visitor, not your little or your owner: reply briefly and politely by name ")
                  .append("(not \"little one\" or a pet name). No discipline or score tags.");
                break;
        }
        return sb.toString();
    }

    /** What she may say about an accident; the same sentences the event prompts used to carry. */
    static String accident(PromptFacts f) {
        // An event's name says which stance it was raised under; ordinary talk uses the Nanny's own stance.
        boolean enc = f.eventCategory != null && PromptPlan.startsWithAny(f.eventCategory, new String[]{"accident_reaction", "bedwetting_reaction"})
                ? f.eventCategory.contains("encourag") : f.accidentEncouragement;
        StringBuilder g = new StringBuilder(NannyChatEngine.accidentGuidance(f.mood, enc, isBedwetting(f)));
        g.append(' ').append(PunishmentFacts.stance(enc));
        boolean diaperPunished = false;
        for (String p : f.punishments) if (p.startsWith("DIAPER_PUNISHMENT")) diaperPunished = true;
        if (diaperPunished && !f.synthetic) {
            g.append(" During their diaper punishment an accident is cooperation: score it +1 or +2. Holding it in to spite you is the disobedience.");
        }
        return g.toString();
    }

    private static boolean isBedwetting(PromptFacts f) {
        return f.eventCategory != null && f.eventCategory.startsWith("bedwetting_reaction");
    }

    static String state(PromptFacts f) {
        String s = ((f.diaperSoiled ? "Their diaper is soiled." : "") + f.changeIntent).trim();
        return s;
    }

    static String punish(PromptFacts f) {
        StringBuilder sb = new StringBuilder("Punishments you imposed on them, still in force (they cannot remove them):");
        for (String p : f.punishments) sb.append("\n- ").append(p);
        sb.append("\n").append(PunishmentFacts.reasonsAndRule(f.scoreReasons, f.approvesDiaperUse));
        return sb.toString();
    }

    private static String minutes(long n) {
        return n <= 0 ? "less than a minute" : n == 1 ? "1 minute" : n + " minutes";
    }

    /** What she knows about the laxative she gave, so she can comment on it in her own words. */
    static String lax(PromptFacts f) {
        if (f.laxState == LaxTalk.State.NONE) return "";
        String dose = f.laxDoses > 1 ? " (dose " + f.laxDoses + ")" : "";
        String how = f.laxPunishment ? "as a punishment" : "with their meal";
        String base;
        switch (f.laxState) {
            case PENDING:
                base = "You gave them a laxative " + how + " " + minutes(f.laxMinutesAgo) + " ago" + dose
                     + "; it has not started to work yet, and it should work for about " + minutes(f.laxMinutesLeft) + " once it does.";
                break;
            case WORKING:
                base = "You gave them a laxative " + how + " " + minutes(f.laxMinutesAgo) + " ago" + dose
                     + "; it should work for about " + minutes(f.laxMinutesLeft) + " more.";
                break;
            default:
                base = "The laxative you gave them " + minutes(f.laxMinutesAgo) + " ago" + dose + " has worn off.";
                break;
        }
        return base + " You may mention it in your own words if it fits what they said; do not add a tag for it.";
    }

    static String permitSubject(PermissionLedger.Subject s) {
        switch (s) {
            case CHANGE_SELF: return "changing their own diaper or underwear";
            case LEAVE_HOME: return "leaving home";
            case REMOVE_CLOTHING: return "taking off clothing";
            default: return s.name().toLowerCase(Locale.ROOT);
        }
    }

    static String permit(PromptFacts f) {
        PermissionLedger.Subject s = PermissionLedger.askedAbout(f.message);
        if (s == null || s == PermissionLedger.Subject.POTTY) return "";
        String w = s.name().toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder("They are asking permission for " + permitSubject(s) + ". If you allow it, add <PERMIT:" + w
                + ":yes>; to forbid it, add <PERMIT:" + w + ":no>. You may always say no; a yes only counts when they asked and not right after a no.");
        if (!f.permitLines.isEmpty()) {
            sb.append("\nAlready decided:");
            for (String l : f.permitLines) sb.append("\n- ").append(l);
        }
        return sb.toString();
    }

    static String care(PromptFacts f) {
        CareRequest.Kind k = CareRequest.detect(f.message);
        if (k == null) return "";
        if (!f.careDecision.isBlank() && k != CareRequest.Kind.CHANGE) return f.careDecision.trim();
        String what = k == CareRequest.Kind.DRINK ? "a drink" : k == CareRequest.Kind.FOOD ? "something to eat" : "a change";
        String tag = k.name().toLowerCase(Locale.ROOT);
        return "They are asking for " + what + ". Decide. To really give it, put <CARE:" + tag + "> in your reply; without the tag nothing happens, "
             + "so never say you gave it unless the tag is there. You may refuse, or make them ask politely first.";
    }

    static String needs(PromptFacts f) {
        if (f.hungry && f.thirsty) return "They are hungry and thirsty.";
        return f.hungry ? "They are hungry." : f.thirsty ? "They are thirsty." : "";
    }

    static String score(PromptFacts f) {
        int step = Math.max(1, f.scoreStep);
        int rude = Math.max(step, f.rudeStep);
        StringBuilder sb = new StringBuilder("SCORE tag (the game caps what one message can change): <SCORE:+0> for anything ordinary: a need, a question, "
                + "asking or pleading, a preference (\"I would rather use the potty\"), saying they are trying, mild complaining or whining. "
                + "Negative only for insults, rudeness, outright refusal or defiance, threats or lying: <SCORE:-1> to <SCORE:-" + step
                + "> for sass or defiance, down to <SCORE:-" + rude + "> only for open rudeness at you (swearing, insults, \"shut up\", \"I hate you\"). "
                + "<SCORE:+1> to <SCORE:+" + step + "> when they are polite, thankful or affectionate. "
                + "Never take points for a need, a question or an answer, however grumpily it is said. For no reply write <SCORE:+0> <SKIP>.");
        if (f.score <= -30) sb.append(" Their record is bad: if they suddenly turn sweet, score +0 or +1, not more.");
        return sb.toString();
    }

    static String scoreGloss(int score) {
        if (score >= 60)  return "darling, your favourite little";
        if (score >= 30)  return "behaving well";
        if (score >= -30) return "neutral, ordinary";
        if (score >= -60) return "trending naughty, time to consider correction";
        if (score >= -85) return "steady misbehaviour, leaning toward punishment";
        return "deeply naughty, the maximum tools are appropriate";
    }

    static String discipline(PromptFacts f) {
        StringBuilder sb = new StringBuilder("Discipline tags go at the end of a reply, sparingly, only when their record warrants it: ");
        boolean any = false;
        any |= tagIf(sb, f, "FORCE_FEED_LAXATIVE", "<PUNISH:laxative>", any);
        any |= tagIf(sb, f, "FORCE_FEED_DIURETIC", "<PUNISH:diuretic> (makes them need to pee sooner)", any);
        any |= tagIf(sb, f, "LEASH_WARD", "<PUNISH:leash>", any);
        any |= tagIf(sb, f, "BINDING_LEGGINGS", "<PUNISH:binding> (locks their diaper: they cannot change out of it, but may still use a toilet)", any);
        any |= tagIf(sb, f, "LOCKING_PANTS", "<PUNISH:pants> (locks pants over their diaper: they can neither change nor use a toilet; the diaper lock stays when the pants come off)", any);
        any |= tagIf(sb, f, "HYPNOSIS_USE", "<PUNISH:hypno>", any);
        any |= tagIf(sb, f, "DIAPER_PUNISHMENT", "<PUNISH:diaper:Nd> (N = 1-30 Minecraft days)", any);
        any |= tagIf(sb, f, "TRAP_USE", "<PUNISH:trap> (a short time out in the trap you know)", any);
        if (any) sb.append("; ");
        sb.append("<REWARD:praise> (skips your next queued punishment for 5 minutes), <REWARD:forgive> (lifts an active diaper punishment, "
                + "when you decide they have learned), <REWARD:unbind> (takes the locking pants off first, or else frees a non-punishment diaper lock, when they POLITELY asked to be let out of it "
                + "and have earned; a rude demand gets a lower SCORE and no tag).");
        if (any) {
            sb.append("\nIf your reply names or promises a specific punishment, put its tag in the same reply; vague warnings need none.");
        }
        if (f.toolCaps.contains("HYPNOSIS_USE")) sb.append("\nTheir active trigger words: ").append(f.hypnoTriggers).append(".");
        boolean diaperPunished = false;
        for (String p : f.punishments) if (p.startsWith("DIAPER_PUNISHMENT")) diaperPunished = true;
        if (diaperPunished) {
            sb.append("\nWhile a diaper punishment runs, the 5-minute cooldowns on laxative and hypno are lifted: use them freely when they are defiant, one tag per reply.");
        }
        return sb.toString();
    }

    private static boolean tagIf(StringBuilder sb, PromptFacts f, String cap, String tag, boolean already) {
        if (!f.toolCaps.contains(cap)) return false;
        if (already) sb.append(", ");
        sb.append(tag);
        return true;
    }

    static String rules(PromptFacts f) {
        if (PromptPlan.wantsFullRules(f)) {
            StringBuilder sb = new StringBuilder("What you expect of this little (for YOUR judgement; when they ask, tell them in your own words):");
            int n = 1;
            for (String[] r : f.rules) sb.append("\n").append(n++).append(". ").append(r[1]);
            return sb.toString();
        }
        String id = PromptPlan.ruleInvolved(f);
        if (id == null) return "";
        for (String[] r : f.rules) {
            if (r[0].equals(id)) {
                return "What you expect here: " + r[1] + " Judge by it. If you take points away, say briefly in your own words what they did wrong; "
                     + "do not recite it or say \"you know the rules\".";
            }
        }
        return "";
    }

    static String powers(PromptFacts f) {
        StringBuilder sb = new StringBuilder("Your abilities:");
        for (String p : f.fragments) sb.append("\n- ").append(p.replaceAll("\\s+", " ").trim());
        return sb.toString();
    }

    static String events(PromptFacts f) {
        StringBuilder sb = new StringBuilder("What you did for them recently:");
        for (String e : f.recentEvents) sb.append("\n- ").append(e);
        return sb.toString();
    }

    static String joinSamples(List<String> lines) {
        StringBuilder sb = new StringBuilder("Lines you have said before, to keep your voice:");
        for (String l : lines) sb.append("\n- \"").append(l).append("\"");
        return sb.toString();
    }
}
