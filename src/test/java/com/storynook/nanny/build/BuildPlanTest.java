package com.storynook.nanny.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.Test;

/**
 * Plain-Java coverage for {@link BuildPlan}: stepping through a build and
 * saving and loading it.
 */
public class BuildPlanTest {

    private static final UUID WHO = UUID.fromString("12345678-1234-5678-1234-567812345678");

    @Test
    public void advanceAndDone() {
        BuildPlan plan = new BuildPlan("cane_row", 10, 64, -3, 1, WHO);
        assertEquals("cane_row", plan.getBlueprintId());
        assertEquals(10, plan.getX());
        assertEquals(64, plan.getY());
        assertEquals(-3, plan.getZ());
        assertEquals(1, plan.getTurns());
        assertEquals(0, plan.getNext());
        assertEquals(WHO, plan.getRequester());
        assertFalse(plan.isDone(3));

        plan.advance();
        assertEquals(1, plan.getNext());
        assertFalse(plan.isDone(3));
        plan.advance();
        plan.advance();
        assertEquals(3, plan.getNext());
        assertTrue(plan.isDone(3));
        assertTrue(plan.isDone(0), "a plan with no steps is already done");
    }

    @Test
    public void roundTripWithRequester() {
        BuildPlan plan = new BuildPlan("cane_row", 10, 64, -3, 2, WHO);
        for (int i = 0; i < 7; i++) plan.advance();

        String line = plan.encode();
        assertEquals("cane_row;10,64,-3;2;7;" + WHO, line);

        BuildPlan back = BuildPlan.decode(line);
        assertEquals("cane_row", back.getBlueprintId());
        assertEquals(10, back.getX());
        assertEquals(64, back.getY());
        assertEquals(-3, back.getZ());
        assertEquals(2, back.getTurns());
        assertEquals(7, back.getNext(), "the step it was on is kept");
        assertEquals(WHO, back.getRequester());
    }

    @Test
    public void roundTripWithoutRequester() {
        BuildPlan plan = new BuildPlan("bamboo_row", -100, 70, 200, 0, null);
        plan.advance();
        String line = plan.encode();
        assertEquals("bamboo_row;-100,70,200;0;1;", line);

        BuildPlan back = BuildPlan.decode(line);
        assertEquals("bamboo_row", back.getBlueprintId());
        assertEquals(-100, back.getX());
        assertEquals(70, back.getY());
        assertEquals(200, back.getZ());
        assertEquals(0, back.getTurns());
        assertEquals(1, back.getNext());
        assertNull(back.getRequester());
    }

    @Test
    public void malformedLines() {
        assertNull(BuildPlan.decode(null));
        assertNull(BuildPlan.decode(""));
        assertNull(BuildPlan.decode("   "));
        assertNull(BuildPlan.decode("a;1,2,3"), "too few fields");
        assertNull(BuildPlan.decode("a;1,2;0;0;"), "only two coordinates");
        assertNull(BuildPlan.decode("a;1,2,3;x;0;"), "not a number");
        assertNull(BuildPlan.decode("a;1,2,3;0;x;"), "not a number");
        assertNull(BuildPlan.decode("a;1,2,3;0;0;not-a-uuid"), "not a UUID");
        assertNull(BuildPlan.decode("a;1,2,3;0;0;x;y"), "too many fields");
    }
}