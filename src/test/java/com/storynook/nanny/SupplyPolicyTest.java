package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Set;
import org.junit.jupiter.api.Test;

import com.storynook.nanny.SupplyPolicy.HarshDiaper;
import com.storynook.nanny.SupplyPolicy.Source;

class SupplyPolicyTest {

    private static final Set<String> MOODS = Set.of("STRICT", "WARDEN");

    private static Source pick(String mood, boolean enabled, boolean own, int score, boolean harsh) {
        return SupplyPolicy.choose(mood, enabled, MOODS, own, score, -10, harsh);
    }

    @Test void caringNoOwnIsNone() { assertEquals(Source.NONE, pick("CARING", true, false, 0, true)); }
    @Test void caringOwnIsOwn() { assertEquals(Source.OWN, pick("CARING", true, true, 0, true)); }
    @Test void caringOwnLowScoreStillOwn() { assertEquals(Source.OWN, pick("CARING", true, true, -50, true)); }

    @Test void strictOwnIsOwn() { assertEquals(Source.OWN, pick("STRICT", true, true, 0, true)); }
    @Test void strictNoOwnIsProvided() { assertEquals(Source.PROVIDED, pick("STRICT", true, false, 0, true)); }
    @Test void strictOwnLowScoreHarsh() { assertEquals(Source.PROVIDED_HARSH, pick("STRICT", true, true, -11, true)); }
    @Test void strictOwnLowScoreHarshNotAllowed() { assertEquals(Source.OWN, pick("STRICT", true, true, -11, false)); }
    @Test void strictNoOwnLowScoreHarshNotAllowed() { assertEquals(Source.PROVIDED, pick("STRICT", true, false, -11, false)); }
    @Test void scoreExactlyAtLimitIsNotHarsh() { assertEquals(Source.PROVIDED, pick("STRICT", true, false, -10, true)); }

    @Test void wardenNoOwnHarsh() { assertEquals(Source.PROVIDED_HARSH, pick("WARDEN", true, false, 50, true)); }
    @Test void wardenNoOwnHarshNotAllowed() { assertEquals(Source.PROVIDED, pick("WARDEN", true, false, 50, false)); }
    @Test void wardenOwnIsOwn() { assertEquals(Source.OWN, pick("WARDEN", true, true, 50, true)); }

    @Test void disabledIsNone() { assertEquals(Source.NONE, pick("STRICT", false, false, 0, true)); }
    @Test void nullMoodLikeNonProviding() {
        assertEquals(Source.NONE, pick(null, true, false, -50, true));
        assertEquals(Source.OWN, pick(null, true, true, -50, true));
    }
    @Test void lowerCaseMood() { assertEquals(Source.PROVIDED_HARSH, pick("warden", true, false, 0, true)); }

    @Test void harshDiaperChoice() {
        assertEquals(HarshDiaper.BINDING, SupplyPolicy.harshDiaper("binding", true, true));
        assertEquals(HarshDiaper.CURSED, SupplyPolicy.harshDiaper("cursed", true, false));
        assertEquals(HarshDiaper.CURSED, SupplyPolicy.harshDiaper("CURSED", true, false));
        assertEquals(HarshDiaper.BINDING, SupplyPolicy.harshDiaper("cursed", false, true));
        assertEquals(HarshDiaper.CURSED, SupplyPolicy.harshDiaper("Random", true, true));
        assertEquals(HarshDiaper.BINDING, SupplyPolicy.harshDiaper("random", true, false));
        assertEquals(HarshDiaper.BINDING, SupplyPolicy.harshDiaper("random", false, true));
        assertEquals(HarshDiaper.BINDING, SupplyPolicy.harshDiaper("nonsense", true, true));
        assertEquals(HarshDiaper.BINDING, SupplyPolicy.harshDiaper(null, true, true));
    }
}
