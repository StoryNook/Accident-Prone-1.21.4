package com.storynook.Event_Listeners;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

public class HypnoAudienceTest {

    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();
    private static final UUID C = UUID.randomUUID();

    @Test
    public void onlyWhoReceivedTheLineCanBeReached() {
        Set<UUID> heard = Set.of(A, B);
        assertTrue(HypnoAudience.hears(B, A, heard, false));
        assertFalse(HypnoAudience.hears(C, A, heard, false), "left the channel or out of range: not in the recipients");
    }

    @Test
    public void nobodyWhenTheRecipientSetIsMissingOrEmpty() {
        assertFalse(HypnoAudience.hears(B, A, null, false));
        assertFalse(HypnoAudience.hears(B, A, Set.of(), false));
        assertFalse(HypnoAudience.hears(null, A, Set.of(B), false));
    }

    @Test
    public void ownLineDoesNotFireOwnWordUnlessAllowed() {
        Set<UUID> heard = Set.of(A, B);
        assertFalse(HypnoAudience.hears(A, A, heard, false));
        assertTrue(HypnoAudience.hears(A, A, heard, true));
        assertTrue(HypnoAudience.hears(B, A, heard, false), "somebody else's line still fires");
    }

    @Test
    public void aNannyLineHasNoSpeakerAndReachesEveryoneItWasDeliveredTo() {
        Set<UUID> delivered = Set.of(A);
        assertTrue(HypnoAudience.hears(A, null, delivered, false));
        assertFalse(HypnoAudience.hears(B, null, delivered, false));
    }

    @Test
    public void messingNeedsTheServerFeatureAndThePlayersOwnSwitch() {
        assertTrue(HypnoAudience.typeAllowed("messing", true, true));
        assertFalse(HypnoAudience.typeAllowed("messing", true, false), "the player switched messing off");
        assertFalse(HypnoAudience.typeAllowed("messing", false, true));
        assertTrue(HypnoAudience.typeAllowed("wetting", false, false), "wetting has no switch of its own");
    }

    @Test
    public void aNannyAndPermissionLevelOne() {
        assertFalse(HypnoAudience.nannyMayHypnotize(0, true));
        assertFalse(HypnoAudience.nannyMayHypnotize(1, false), "caregivers only: her owner is not one of them");
        assertTrue(HypnoAudience.nannyMayHypnotize(1, true));
        assertTrue(HypnoAudience.nannyMayHypnotize(2, false));
    }
}
