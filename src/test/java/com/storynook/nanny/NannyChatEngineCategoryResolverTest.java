package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.UUID;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

/**
 * Pure-logic test of the per-Nanny category resolver lambdas used by
 * HandleAccident and Toilet to swap encouraging/discouraging line categories
 * based on each Nanny's encouragement flags. Does not boot MockBukkit's full
 * server — we just exercise the Function against a {@link NannyData} stub.
 */
public class NannyChatEngineCategoryResolverTest {

    private static NannyData nannyWith(boolean accidentEnc, boolean pottyEnc) {
        NannyData d = new NannyData(UUID.randomUUID(), UUID.randomUUID(), "T", null);
        d.setAccidentEncouragement(accidentEnc);
        d.setPottyEncouragement(pottyEnc);
        return d;
    }

    /**
     * The resolver shape used by HandleAccident for awake accidents.
     */
    private static Function<NannyData, String> awakeAccidentResolver() {
        return d -> d.isAccidentEncouragement()
                ? "accident_reaction_encouraging"
                : "accident_reaction";
    }

    private static Function<NannyData, String> bedwettingResolver() {
        return d -> d.isAccidentEncouragement()
                ? "bedwetting_reaction_encouraging"
                : "bedwetting_reaction";
    }

    private static Function<NannyData, String> toiletResolver() {
        return d -> d.isPottyEncouragement()
                ? "toilet_reaction_encouraging"
                : "toilet_reaction_discouraging";
    }

    @Test
    public void awakeAccidentPicksDiscouragingByDefault() {
        assertEquals("accident_reaction",
                awakeAccidentResolver().apply(nannyWith(false, true)));
    }

    @Test
    public void awakeAccidentPicksEncouragingWhenFlagOn() {
        assertEquals("accident_reaction_encouraging",
                awakeAccidentResolver().apply(nannyWith(true, true)));
    }

    @Test
    public void bedwettingFollowsAccidentFlag() {
        assertEquals("bedwetting_reaction",
                bedwettingResolver().apply(nannyWith(false, false)));
        assertEquals("bedwetting_reaction_encouraging",
                bedwettingResolver().apply(nannyWith(true, false)));
    }

    @Test
    public void toiletPicksEncouragingByDefault() {
        assertEquals("toilet_reaction_encouraging",
                toiletResolver().apply(nannyWith(false, true)));
    }

    @Test
    public void toiletPicksDiscouragingWhenFlagOff() {
        assertEquals("toilet_reaction_discouraging",
                toiletResolver().apply(nannyWith(false, false)));
    }

    @Test
    public void resolversAreIndependent() {
        // accident=on, potty=off should give the "pro-diaper, anti-potty" stance
        NannyData proDiaper = nannyWith(true, false);
        assertEquals("accident_reaction_encouraging", awakeAccidentResolver().apply(proDiaper));
        assertEquals("toilet_reaction_discouraging", toiletResolver().apply(proDiaper));

        // accident=off, potty=on is the default — closest to today's behavior
        NannyData defaultStance = nannyWith(false, true);
        assertEquals("accident_reaction", awakeAccidentResolver().apply(defaultStance));
        assertEquals("toilet_reaction_encouraging", toiletResolver().apply(defaultStance));
    }
}
