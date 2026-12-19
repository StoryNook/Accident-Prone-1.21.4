package com.storynook.nanny;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.junit.jupiter.api.Test;

public class LeashGroundTest {
    @Test
    public void dropsUpToThreeBlocksAreFineMoreAreHeldAtTheEdge() {
        for (int d = 0; d <= 3; d++) assertFalse(LeashGround.holdAtEdge(d, false), "drop " + d);
        assertTrue(LeashGround.holdAtEdge(4, false));
        assertTrue(LeashGround.holdAtEdge(6, false));
    }

    @Test
    public void lavaFireOrVoidHoldsEvenForASmallDrop() {
        assertTrue(LeashGround.holdAtEdge(0, true));
        assertTrue(LeashGround.holdAtEdge(2, true));
    }

    @Test
    public void heldAtAnEdgeForAboutTwoSecondsThenPlacedBesideHer() {
        LeashPull.Stuck s = new LeashPull.Stuck();
        boolean placed = false;
        int ticks = 0;
        while (!placed && ticks < 200) { placed = s.heldAtEdge(2); ticks += 2; }
        assertTrue(placed);
        assertEquals(LeashGround.DROP_HOLD_TICKS, ticks);
        assertTrue(LeashGround.DROP_HOLD_TICKS < LeashPull.STUCK_TICKS, "shorter than the normal stuck wait");
    }

    @Test
    public void edgeClearOrResetRestartsTheHoldClock() {
        LeashPull.Stuck s = new LeashPull.Stuck();
        for (int i = 0; i < 15; i++) assertFalse(s.heldAtEdge(2));
        s.edgeClear();
        for (int i = 0; i < 15; i++) assertFalse(s.heldAtEdge(2));
        s.reset();
        assertFalse(s.heldAtEdge(2));
    }

    @Test
    public void walkingDownStairsIsCappedAtAWalkingPaceButFlatAndUpIsNot() {
        assertEquals(LeashGround.WALK_CAP, LeashGround.strength(0.5, 60, 64), 1e-9);
        assertEquals(0.1, LeashGround.strength(0.1, 60, 64), 1e-9);
        assertEquals(0.5, LeashGround.strength(0.5, 64, 64), 1e-9);
        assertEquals(0.5, LeashGround.strength(0.5, 66, 64), 1e-9);
    }

    @Test
    public void onlyARealStepOnTheGroundAddsUpwardSpeed() {
        assertEquals(-0.0784, LeashGround.vertical(-0.0784, true, false), 1e-9);
        assertEquals(-0.5, LeashGround.vertical(-0.5, false, true), 1e-9);
        assertEquals(LeashGround.HOP_VY, LeashGround.vertical(-0.0784, true, true), 1e-9);
        assertEquals(0.6, LeashGround.vertical(0.6, true, true), 1e-9, "never lowers an upward speed");
    }

    @Test
    public void stepRuleIgnoresSlabsAndWallsAndNeedsRoom() {
        assertFalse(LeashGround.isStep(0.5, true));   // slab: walked up by itself
        assertTrue(LeashGround.isStep(1.0, true));    // full block or stair
        assertFalse(LeashGround.isStep(1.0, false));  // no room above
        assertFalse(LeashGround.isStep(1.5, true));   // a fence or wall
    }

    @Test
    public void fallDamageIsCancelledOnlyInsideTheWindowAfterATugOrSnap() {
        LeashFallGuard g = new LeashFallGuard();
        UUID id = UUID.randomUUID();
        assertFalse(g.covers(id, 1_000));
        g.pulled(id, 1_000);
        assertTrue(g.covers(id, 1_000));
        assertTrue(g.covers(id, 1_000 + LeashFallGuard.WINDOW_MS - 1));
        assertFalse(g.covers(id, 1_000 + LeashFallGuard.WINDOW_MS));
        assertEquals(0, g.size(), "expired mark dropped");
        g.pulled(id, 5_000);
        g.pulled(id, 7_000);  // a new tug extends the window
        assertTrue(g.covers(id, 9_500));
        g.forget(id);
        assertFalse(g.covers(id, 7_500));
    }

    @Test
    public void guardCancelsFallOnlyNotOtherDamage() {
        assertTrue(LeashFallGuard.cancels(DamageCause.FALL, true));
        assertFalse(LeashFallGuard.cancels(DamageCause.FALL, false));
        assertFalse(LeashFallGuard.cancels(DamageCause.LAVA, true));
        assertFalse(LeashFallGuard.cancels(DamageCause.ENTITY_ATTACK, true));
        assertFalse(LeashFallGuard.cancels(DamageCause.VOID, true));
        assertFalse(LeashFallGuard.cancels(null, true));
    }

    @Test
    public void snapSpotPrefersTheFirstGoodOneThenTheFirstEdgeThenNone() {
        LeashSpot.Quality B = LeashSpot.Quality.BAD, E = LeashSpot.Quality.EDGE, G = LeashSpot.Quality.GOOD;
        LeashSpot.Quality[] q = {B, E, G, G};
        assertEquals(2, LeashSpot.choose(q.length, i -> q[i]), "a later good spot beats an earlier ledge");
        LeashSpot.Quality[] onlyEdge = {B, E, E};
        assertEquals(1, LeashSpot.choose(onlyEdge.length, i -> onlyEdge[i]));
        LeashSpot.Quality[] none = {B, B};
        assertEquals(-1, LeashSpot.choose(none.length, i -> none[i]));
        assertEquals(-1, LeashSpot.choose(0, i -> G));
    }

    @Test
    public void snapSpotChecksLazilyAndStopsAtTheFirstGood() {
        int[] asked = {0};
        int pick = LeashSpot.choose(30, i -> { asked[0]++; return i == 0 ? LeashSpot.Quality.GOOD : LeashSpot.Quality.BAD; });
        assertEquals(0, pick);
        assertEquals(1, asked[0]);
    }

    @Test
    public void pathDistanceDecidesTugAndSnapWhenOutOfSight() {
        double len = 6;
        // straight 3 blocks through a wall, but the way round is 9: tugged, not "close"
        assertEquals(LeashPull.Action.TUG, LeashPull.decide(false, true, 3, 9, len).action());
        // a bend that adds a little (straight 5, path 6) is still inside the length
        assertEquals(LeashPull.Action.NONE, LeashPull.decide(false, true, 5, 6, len).action());
        // the path may be up to 3 lengths before she snaps, the straight line only 2
        assertEquals(LeashPull.Action.TUG, LeashPull.decide(false, true, 8, 17.9, len).action());
        assertEquals(LeashPull.Action.SNAP_BACK, LeashPull.decide(false, true, 8, 18.1, len).action());
        assertEquals(LeashPull.Action.SNAP_BACK, LeashPull.decide(false, true, 12.1, 12.1, len).action());
        // in view: same as before
        assertEquals(LeashPull.decide(false, true, 7, len), LeashPull.decide(false, true, 7, 7, len));
        assertEquals(LeashPull.Action.NONE, LeashPull.decide(true, true, 7, 20, len).action());
    }
}
