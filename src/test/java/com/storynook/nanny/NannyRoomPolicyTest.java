package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.storynook.nanny.NannyRoomPolicy.Availability;
import com.storynook.nanny.NannyRoomPolicy.Candidate;
import com.storynook.nanny.NannyRoomPolicy.Route;

class NannyRoomPolicyTest {

    private static UUID id() { return UUID.randomUUID(); }

    // ---- availability ------------------------------------------------------

    @Test
    void roomNeedsVentureChat() {
        assertEquals(Availability.NO_VENTURECHAT, NannyRoomPolicy.availability(false, "Nanny", true, "Local"));
    }

    @Test
    void roomNeedsTheChannelToExist() {
        assertEquals(Availability.CHANNEL_MISSING, NannyRoomPolicy.availability(true, "Nanny", false, "Local"));
        assertEquals(Availability.AVAILABLE, NannyRoomPolicy.availability(true, "Nanny", true, "Local"));
    }

    @Test
    void roomChannelMayNotBeTheLocalChannel() {
        assertEquals(Availability.SAME_AS_LOCAL, NannyRoomPolicy.availability(true, "Local", true, "Local"));
        assertEquals(Availability.SAME_AS_LOCAL, NannyRoomPolicy.availability(true, " local ", true, "Local"));
    }

    @Test
    void emptyRoomNameIsOff() {
        assertEquals(Availability.NAME_EMPTY, NannyRoomPolicy.availability(true, "  ", true, "Local"));
        assertEquals(Availability.NAME_EMPTY, NannyRoomPolicy.availability(true, null, true, "Local"));
    }

    @Test
    void messagesSayWhatToDo() {
        assertTrue(NannyRoomPolicy.describe(Availability.CHANNEL_MISSING, "Nanny").contains("'Nanny'"));
        assertTrue(NannyRoomPolicy.describe(Availability.SAME_AS_LOCAL, "Local").contains("own channel"));
        assertEquals("Unavailable — needs VentureChat with a 'Nanny' channel",
                NannyRoomPolicy.unavailableMenuText("Nanny"));
    }

    // ---- which Nanny's room ------------------------------------------------

    @Test
    void noNannyMeansNoRoom() {
        assertNull(NannyRoomPolicy.roomNanny(null, new ArrayList<>(), null));
        assertNull(NannyRoomPolicy.roomNanny(id(), null, null));
    }

    @Test
    void chosenNannyWinsWhenStillTheirs() {
        UUID a = id(), b = id();
        Map<UUID, Double> d = new HashMap<>();
        d.put(a, 3.0);
        d.put(b, 90.0);
        assertEquals(b, NannyRoomPolicy.roomNanny(b, List.of(a, b), d));
    }

    @Test
    void chosenNannyThatIsNoLongerTheirsIsIgnored() {
        UUID a = id(), b = id(), gone = id();
        Map<UUID, Double> d = new HashMap<>();
        d.put(b, 5.0);
        d.put(a, 40.0);
        assertEquals(b, NannyRoomPolicy.roomNanny(gone, List.of(a, b), d));
    }

    @Test
    void nearestWhenNothingChosen() {
        UUID a = id(), b = id();
        Map<UUID, Double> d = new HashMap<>();
        d.put(a, 40.0);
        d.put(b, 6.0);
        assertEquals(b, NannyRoomPolicy.roomNanny(null, List.of(a, b), d));
    }

    @Test
    void firstWhenNothingChosenAndNoneNear() {
        UUID a = id(), b = id();
        assertEquals(a, NannyRoomPolicy.roomNanny(null, List.of(a, b), new HashMap<>()));
        assertEquals(a, NannyRoomPolicy.roomNanny(null, List.of(a, b), null));
    }

    // ---- who hears: the owner's five-player example ---------------------------

    /**
     * Players 1+2 belong to Nanny X, players 3+4 to Nanny Y, player 5 to nobody. All five listen to the
     * room channel. Whatever is said in a room reaches only that pair.
     */
    @Test
    void twoPairsAndAStranger() {
        UUID nannyX = id(), nannyY = id();
        UUID p1 = id(), p2 = id(), p3 = id(), p4 = id(), p5 = id();
        List<Candidate> all = List.of(
                new Candidate(p1, true, nannyX), new Candidate(p2, true, nannyX),
                new Candidate(p3, true, nannyY), new Candidate(p4, true, nannyY),
                new Candidate(p5, true, null));

        // p1 speaks: p1 and p2 hear it, nobody else
        assertEquals(Set.of(p1, p2), NannyRoomPolicy.narrow(nannyX, p1, all));
        // p3 speaks: p3 and p4
        assertEquals(Set.of(p3, p4), NannyRoomPolicy.narrow(nannyY, p3, all));
        // the stranger has no Nanny: the line goes nowhere, not even back to them
        assertTrue(NannyRoomPolicy.narrow(null, p5, all).isEmpty());
        // her own lines go to her pair, and the stranger hears neither group
        assertEquals(Set.of(p1, p2), NannyRoomPolicy.audience(nannyX, null, all));
        assertFalse(NannyRoomPolicy.audience(nannyX, null, all).contains(p5));
        assertFalse(NannyRoomPolicy.audience(nannyY, null, all).contains(p5));
    }

    @Test
    void aLittleWhoStoppedListeningHearsNothing() {
        UUID n = id(), p1 = id(), p2 = id();
        List<Candidate> all = List.of(new Candidate(p1, true, n), new Candidate(p2, false, n));
        assertEquals(Set.of(p1), NannyRoomPolicy.narrow(n, p1, all));
    }

    @Test
    void aSpeakerOutsideTheRecipientsIsNotAddedBack() {
        UUID n = id(), p1 = id(), p2 = id();
        // VentureChat dropped p1 (for example muted in the channel): they do not get their own line either
        List<Candidate> all = List.of(new Candidate(p2, true, n));
        assertEquals(Set.of(p2), NannyRoomPolicy.narrow(n, p1, all));
    }

    @Test
    void aLittleOfTwoNanniesIsInOnlyTheRoomTheyPicked() {
        UUID x = id(), y = id();
        UUID both = id(), onlyX = id(), onlyY = id();
        // 'both' belongs to X and Y and picked Y
        UUID bothRoom = NannyRoomPolicy.roomNanny(y, List.of(x, y), null);
        assertEquals(y, bothRoom);
        List<Candidate> all = List.of(
                new Candidate(both, true, bothRoom),
                new Candidate(onlyX, true, x),
                new Candidate(onlyY, true, y));
        assertEquals(Set.of(onlyX), NannyRoomPolicy.audience(x, null, all));
        assertEquals(Set.of(both, onlyY), NannyRoomPolicy.audience(y, null, all));
        // when 'both' speaks they talk into Y's room only
        assertEquals(Set.of(both, onlyY), NannyRoomPolicy.narrow(bothRoom, both, all));
    }

    @Test
    void nannyHearsByRadius() {
        assertTrue(NannyRoomPolicy.nannyHears(true, 500, 0));      // 0 = no limit in her world
        assertTrue(NannyRoomPolicy.nannyHears(true, 20, 30));
        assertFalse(NannyRoomPolicy.nannyHears(true, 31, 30));
        assertFalse(NannyRoomPolicy.nannyHears(false, 1, 0));      // other world: never
    }

    // ---- where her line goes --------------------------------------------------

    @Test
    void defaultsKeepTodaysBehaviour() {
        // room unavailable, Local on, Global off: everything goes out as before
        assertEquals(Route.LOCAL, NannyRoomPolicy.route(false, true, false, false, false, false));
        assertEquals(Route.LOCAL, NannyRoomPolicy.route(false, true, false, true, false, false));
    }

    @Test
    void aLittleInTheRoomGetsHerLinesThere() {
        assertEquals(Route.ROOM, NannyRoomPolicy.route(true, true, false, false, true, true));
        assertEquals(Route.ROOM, NannyRoomPolicy.route(true, false, true, true, true, true));
    }

    @Test
    void aLittleNotInTheRoomGetsLocalLines() {
        assertEquals(Route.LOCAL, NannyRoomPolicy.route(true, true, false, false, false, true));
    }

    @Test
    void localOffUsesTheRoomOnlyForSomeoneWhoHearsIt() {
        assertEquals(Route.ROOM, NannyRoomPolicy.route(true, false, false, false, false, true));
        assertEquals(Route.SILENT, NannyRoomPolicy.route(true, false, false, false, false, false));
        // no room at all: silent
        assertEquals(Route.SILENT, NannyRoomPolicy.route(false, false, false, false, false, false));
    }

    @Test
    void globalOnAnswersInTheChannelItWasSaidIn() {
        assertEquals(Route.GLOBAL_CHANNEL, NannyRoomPolicy.route(true, true, true, true, false, false));
        assertEquals(Route.GLOBAL_CHANNEL, NannyRoomPolicy.route(false, false, true, true, false, false));
        // Global off: a pending global reply is not used
        assertEquals(Route.LOCAL, NannyRoomPolicy.route(false, true, false, true, false, false));
    }

    // ---- does she take part at all ---------------------------------------------

    @Test
    void takingPartFollowsTheOwnersToggles() {
        assertTrue(NannyRoomPolicy.mayTakePart(true, false, false, false, false));   // room: always
        assertTrue(NannyRoomPolicy.mayTakePart(false, false, true, false, false));   // nearby, Local on
        assertFalse(NannyRoomPolicy.mayTakePart(false, false, false, true, false));  // nearby, Local off
        assertTrue(NannyRoomPolicy.mayTakePart(false, false, false, false, true));   // own prompt via room
    }

    /** Global chat from someone near her, all four toggle combinations. */
    @Test
    void globalChatFromANearSpeaker() {
        // Local on, Global off: today's behaviour, she answers; reply the Local way
        assertTrue(NannyRoomPolicy.mayTakePart(false, true, true, false, false));
        assertFalse(NannyRoomPolicy.repliesToChannel(false, true, false));
        // Local on, Global on: she answers; reply to the channel
        assertTrue(NannyRoomPolicy.mayTakePart(false, true, true, true, false));
        assertTrue(NannyRoomPolicy.repliesToChannel(false, true, true));
        // Local off, Global on: she answers; reply to the channel
        assertTrue(NannyRoomPolicy.mayTakePart(false, true, false, true, false));
        assertTrue(NannyRoomPolicy.repliesToChannel(false, true, true));
        // both off: she ignores it
        assertFalse(NannyRoomPolicy.mayTakePart(false, true, false, false, false));
        assertFalse(NannyRoomPolicy.repliesToChannel(false, true, false));
        // room lines and nearby lines never go to a channel
        assertFalse(NannyRoomPolicy.repliesToChannel(true, true, true));
        assertFalse(NannyRoomPolicy.repliesToChannel(false, false, true));
    }
}
