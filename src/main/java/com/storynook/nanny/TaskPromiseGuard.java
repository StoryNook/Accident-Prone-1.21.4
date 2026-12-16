package com.storynook.nanny;

import java.util.Random;
import java.util.regex.Pattern;

/**
 * Keeps the Nanny from promising work she has no code for (pure, no Bukkit, unit tested).
 *
 * Everything she can really do in the world is handled by code before the AI is asked (house work,
 * farms, diapers, the work bag, care). So when a message that asks for a concrete task reaches the
 * AI anyway, and the AI's reply promises to do it, the promise is empty: nothing would ever happen.
 * That reply is swapped for an honest line.
 *
 * Requests about feelings or behaviour ("always love me", "be nicer") are not tasks and are never
 * touched: she can do those just by how she speaks.
 */
public final class TaskPromiseGuard {
    private TaskPromiseGuard() {}

    /** The player asks for something to be made, fetched or done in the world. */
    private static final Pattern TASK = Pattern.compile(
            "\\b(make|craft|brew|smelt|cook|bake|build|construct|enchant|forge|mine|dig|farm|grow|plant|harvest"
            + "|breed|tame|fish|trade|fetch|bring|collect|gather|chop|kill|hunt|fight|repair|fix|sell|buy"
            + "|teleport|tp|find|get|give|go get|go find)\\b");

    /** "make me happy", "make it better": about feelings, not a thing to produce. */
    private static final Pattern FEELING_MAKE = Pattern.compile(
            "\\bmake\\s+(me|us|you|it|this|that|things?|everything|my day|today)\\b[^.?!]{0,12}\\b(feel|happy|sad|smile|laugh"
            + "|giggle|proud|better|worse|cry|blush|safe|calm|comfy|comfortable|loved|special|sleepy|okay|ok|right|up|sure|time|go)\\b");

    /** Things she gives by talking or that the care system already handles: never a missing skill. */
    private static final Pattern SOFT_OBJECT = Pattern.compile(
            "\\b(get|give|find|bring|fetch|make)\\b[^.?!]{0,25}\\b(hug|hugs|kiss|kisses|cuddle|cuddles|snuggle|snuggles|love"
            + "|attention|pat|pats|headpat|headpats|praise|chance|break|minute|second|moment|time|story|lullaby|song|name"
            + "|nickname|answer|hint|advice|drink|water|milk|bottle|juice|food|snack|something to eat|something to drink"
            + "|change|changed|diaper|diapers|nappy|pull-?up|pacifier|paci|ready|dressed|up|down|out|in|over|it|along|better"
            + "|mad|angry|upset|sleepy|tired|lost|wet|messy|clean|cleaned)\\b");

    /** The reply says she will do it, is doing it, or will try. */
    private static final Pattern PROMISE = Pattern.compile(
            "\\b(i'?ll|i will|i'?m going to|i am going to|i'?m gonna|let me|nanny will|nanny'?ll|nana will|nana'?ll)\\b[^.?!]{0,45}"
            + "\\b(make|craft|brew|smelt|cook|bake|build|enchant|forge|get|fetch|bring|find|gather|collect|whip|fix|repair"
            + "|work on|get started|start|begin|see what i can do|look into|try|have (it|that|them|those|one|some)|sort (it|that)"
            + "|take care of (it|that)|get (right )?(on|to))\\b"
            + "|\\b(coming right up|right away|on it|consider it done|working on it|it'?ll be ready|they'?ll be ready"
            + "|give me a (moment|minute|bit|little while|while)|as soon as i can|when i (get|have) (a|the) (chance|time|moment))\\b");

    private static final String[] HONEST = {
        "I'd be fibbing if I said yes, {pet}. That one is beyond what I know how to do.",
        "That isn't something I know how to do, {pet}, so I won't promise it.",
        "I don't know how to do that one, {pet}. Ask me what I can do and I'll tell you."
    };

    static String norm(String s) {
        return s == null ? "" : s.toLowerCase(java.util.Locale.ROOT).replace('’', '\'');
    }

    /** True when the player's message asks for a concrete task (not a feeling, not basic care). */
    public static boolean asksForTask(String message) {
        String m = norm(message);
        if (m.isBlank() || !TASK.matcher(m).find()) return false;
        if (FEELING_MAKE.matcher(m).find()) return false;
        // A soft object excuses only the verbs it belongs to; a clear making verb still counts.
        if (SOFT_OBJECT.matcher(m).find()
                && !Pattern.compile("\\b(craft|brew|smelt|bake|build|construct|enchant|forge|mine|dig|farm|harvest|breed"
                        + "|tame|trade|chop|kill|hunt|repair|sell|buy|teleport)\\b").matcher(m).find()) {
            return false;
        }
        return true;
    }

    /** True when the reply promises to do, start or try something. */
    public static boolean promisesTask(String reply) {
        return PROMISE.matcher(norm(reply)).find();
    }

    /** True when an AI reply to this message must be replaced by an honest line. */
    public static boolean shouldReplace(String message, String reply) {
        return asksForTask(message) && promisesTask(reply);
    }

    /** One honest line (contains the {pet} placeholder). */
    public static String honestLine(Random random) {
        return HONEST[random.nextInt(HONEST.length)];
    }

    /** The part of the AI instructions that says what she can and cannot do in the world. */
    public static String promptSection(boolean farms) {
        return "\n\nWhat you can really do in the world (this list is complete; some of it only when your owner has switched it on):"
             + "\n- give a drink, food or a change (with the CARE tag)"
             + "\n- restock your supplies from chests, tidy items away into chests, and do the laundry"
             + "\n- smelt and cook in a furnace"
             + "\n- make diapers, and their parts, at a crafting table"
             + (farms ? "\n- build a sugar cane farm or a bamboo farm, and run a farm you know" : "")
             + "\n- while the little mines (also in the Nether): carry things in your bag, place torches, and point out ore "
             + "that is in plain view nearby. The game makes you say that by itself when you really see some; you cannot go "
             + "and look for ore, and you never claim to see any yourself"
             + "\n- follow the little, give potty permission, and use the discipline listed above"
             + "\nAny other task is something you do NOT know how to do: brewing potions, enchanting, crafting other items, "
             + "building things" + (farms ? " other than those farms" : " (farms included)") + ", fighting, trading, finding or fetching other things. When asked for one, say plainly and "
             + "kindly, in your own voice, that you don't know how, and offer something from the list if it fits. Never say you "
             + "will try, work on it, look into it, or do it later: nothing would happen and the player would be left waiting."
             + "\nThis is only about tasks and items. Requests about feelings, manners or how you treat someone (\"always love me\", "
             + "\"be nicer\", \"be proud of me\") are not tasks. Answer those warmly and naturally in character; never answer them "
             + "with \"I can't do that\".";
    }
}
