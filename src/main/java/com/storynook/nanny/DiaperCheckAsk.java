package com.storynook.nanny;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Plain-code detectors for the diaper check (pure, no Bukkit, unit tested): the little asks to be
 * checked, or says something about the potty or an accident that makes a check due sooner.
 */
public final class DiaperCheckAsk {

    private DiaperCheckAsk() {}

    private static final Pattern ASK = Pattern.compile(
            "\\b(check (me|my (diaper|diapers|nappy|nappies|pull ?-?ups?|pants|undies|underwear|bottom|butt))"
            + "|(diaper|nappy) check|can you check (me|my|if i|whether i)|am i (wet|messy|dirty|soggy|soaked|leaking|dry|clean)"
            + "|(am i|is my) (diaper|nappy) (wet|messy|dirty|full|dry|clean))\\b");
    private static final Pattern REFUSAL = Pattern.compile(
            "\\b(not|don'?t|dont|do not|never|stop|without)\\b[^.?!]{0,15}\\bcheck");
    private static final Pattern OTHER = Pattern.compile("\\bcheck me out\\b");
    private static final Pattern POTTY_TALK = Pattern.compile(
            "\\b(potty|toilet|bathroom|pee|peed|peeing|poop|pooped|pooping|wet myself|messed myself|accident|accidents"
            + "|gotta go|need to go|have to go|wet my|messed my|leaked|leaking)\\b");

    private static String norm(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replace('’', '\'');
    }

    /** The little asks her to check them ("check me", "check my diaper", "diaper check", "am I wet"). */
    public static boolean asksForCheck(String message) {
        String m = norm(message);
        if (m.isBlank() || OTHER.matcher(m).find()) return false;
        if (REFUSAL.matcher(m).find()) return false;
        return ASK.matcher(m).find();
    }

    /** The little talks about the potty or an accident (so a check is worth doing soon). */
    public static boolean pottyTalk(String message) {
        String m = norm(message);
        if (m.isBlank()) return false;
        return POTTY_TALK.matcher(m).find() || AccidentAskGuard.isAccidentTalk(m);
    }
}
