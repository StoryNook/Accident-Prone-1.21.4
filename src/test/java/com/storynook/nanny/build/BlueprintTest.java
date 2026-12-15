package com.storynook.nanny.build;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * Plain-Java coverage for {@link Blueprint}: the item a step uses up, what a
 * plan needs, and turning a plan round.
 */
public class BlueprintTest {

    private static Blueprint sample() {
        return new Blueprint("cane_row", "sugar cane farm",
                List.of(new Blueprint.Step(1, 0, 0, "SUGAR_CANE", "WEST")),
                2, 1, 0, true, List.of("SUGAR_CANE"));
    }

    @Test
    public void itemFor() {
        assertEquals("WATER_BUCKET", Blueprint.itemFor("WATER"));
        assertEquals("REDSTONE", Blueprint.itemFor("REDSTONE_WIRE"));
        assertEquals("DIRT", Blueprint.itemFor("FARMLAND"));
        assertEquals("WHEAT_SEEDS", Blueprint.itemFor("WHEAT"));
        assertEquals("CARROT", Blueprint.itemFor("CARROTS"));
        assertEquals("POTATO", Blueprint.itemFor("POTATOES"));
        assertEquals("BEETROOT_SEEDS", Blueprint.itemFor("BEETROOTS"));
        assertEquals("FILLER", Blueprint.itemFor("FILLER"));
        assertEquals("STICKY_PISTON", Blueprint.itemFor("STICKY_PISTON"));
        assertEquals("LEVER", Blueprint.itemFor("LEVER"));
        assertNull(Blueprint.itemFor(null));
    }

    @Test
    public void materialsCountsAndOrder() {
        Blueprint b = new Blueprint("test", "test farm",
                List.of(
                        new Blueprint.Step(0, 0, 0, "STICKY_PISTON", null),
                        new Blueprint.Step(1, 0, 0, "STICKY_PISTON", null),
                        new Blueprint.Step(0, 1, 0, "WATER", null),
                        new Blueprint.Step(1, 1, 0, "FILLER", null),
                        new Blueprint.Step(2, 1, 0, "FILLER", null),
                        new Blueprint.Step(3, 1, 0, "FILLER", null),
                        new Blueprint.Step(0, 2, 0, "REDSTONE_WIRE", null),
                        new Blueprint.Step(1, 2, 0, "REDSTONE_WIRE", null)),
                0, 0, 0, true, List.of("SUGAR_CANE"));

        Map<String, Integer> materials = b.materials();
        assertEquals(4, materials.size());
        assertEquals(List.of("STICKY_PISTON", "WATER_BUCKET", "FILLER", "REDSTONE"),
                List.copyOf(materials.keySet()), "first-use order");
        assertEquals(2, materials.get("STICKY_PISTON"));
        assertEquals(1, materials.get("WATER_BUCKET"));
        assertEquals(3, materials.get("FILLER"));
        assertEquals(2, materials.get("REDSTONE"));
        assertThrows(UnsupportedOperationException.class,
                () -> b.getSteps().add(new Blueprint.Step(0, 0, 0, "LEVER", null)),
                "the steps are unmodifiable");
        assertThrows(UnsupportedOperationException.class,
                () -> b.getProduce().add("WHEAT"),
                "the produce is unmodifiable");
    }

    @Test
    public void materialsFromLeavesOutEarlierSteps() {
        Blueprint b = new Blueprint("test", "test farm",
                List.of(
                        new Blueprint.Step(0, 0, 0, "STICKY_PISTON", null),
                        new Blueprint.Step(1, 0, 0, "STICKY_PISTON", null),
                        new Blueprint.Step(0, 1, 0, "WATER", null),
                        new Blueprint.Step(1, 1, 0, "FILLER", null),
                        new Blueprint.Step(2, 1, 0, "FILLER", null),
                        new Blueprint.Step(3, 1, 0, "FILLER", null),
                        new Blueprint.Step(0, 2, 0, "REDSTONE_WIRE", null),
                        new Blueprint.Step(1, 2, 0, "REDSTONE_WIRE", null)),
                0, 0, 0, true, List.of("SUGAR_CANE"));

        Map<String, Integer> rest = b.materialsFrom(2);
        assertEquals(List.of("WATER_BUCKET", "FILLER", "REDSTONE"),
                List.copyOf(rest.keySet()));
        assertEquals(1, rest.get("WATER_BUCKET"));
        assertEquals(3, rest.get("FILLER"));
        assertEquals(2, rest.get("REDSTONE"));
        assertNull(rest.get("STICKY_PISTON"), "the first two steps are left out");
    }

    @Test
    public void rotateFacing() {
        assertEquals("SOUTH", Blueprint.rotateFacing("EAST", 1));
        assertEquals("EAST", Blueprint.rotateFacing("EAST", 4));
        assertEquals("SOUTH", Blueprint.rotateFacing("WEST", -1));
        assertEquals("UP", Blueprint.rotateFacing("UP", 3));
        assertEquals("DOWN", Blueprint.rotateFacing("DOWN", 1));
        assertNull(Blueprint.rotateFacing(null, 2));
    }

    @Test
    public void rotate() {
        assertArrayEquals(new int[] {0, 1}, Blueprint.rotate(1, 0, 1));
        assertArrayEquals(new int[] {-1, 0}, Blueprint.rotate(1, 0, 2));
        assertArrayEquals(new int[] {0, -1}, Blueprint.rotate(1, 0, 3));
        assertArrayEquals(new int[] {1, 0}, Blueprint.rotate(1, 0, 0));
        assertArrayEquals(new int[] {-3, 2}, Blueprint.rotate(2, 3, 1));
        assertArrayEquals(new int[] {0, 1}, Blueprint.rotate(1, 0, 5));
    }

    @Test
    public void rotated() {
        Blueprint turned = sample().rotated(1);
        Blueprint.Step step = turned.getSteps().get(0);
        assertEquals(0, step.dx());
        assertEquals(0, step.dy());
        assertEquals(1, step.dz());
        assertEquals("NORTH", step.facing());
        assertEquals(0, turned.getSwitchDx());
        assertEquals(1, turned.getSwitchDy());
        assertEquals(2, turned.getSwitchDz());
        assertEquals("cane_row", turned.getId());
        assertEquals(List.of("SUGAR_CANE"), turned.getProduce());
        assertEquals(1, sample().getSteps().get(0).dx(), "the original is untouched");
    }

    @Test
    public void bounds() {
        Blueprint b = new Blueprint("test", "test farm",
                List.of(
                        new Blueprint.Step(0, 0, 0, "FILLER", null),
                        new Blueprint.Step(3, 2, -1, "FILLER", null),
                        new Blueprint.Step(-2, 1, 4, "FILLER", null)),
                0, 0, 0, true, List.of("SUGAR_CANE"));
        assertArrayEquals(new int[] {-2, 0, -1, 3, 2, 4}, b.bounds());

        Blueprint empty = new Blueprint("test", "test farm", List.of(),
                0, 0, 0, true, List.of());
        assertArrayEquals(new int[] {0, 0, 0, 0, 0, 0}, empty.bounds());
    }

    @Test
    public void getters() {
        Blueprint b = sample();
        assertEquals("cane_row", b.getId());
        assertEquals("sugar cane farm", b.getName());
        assertEquals(1, b.getSteps().size());
        assertEquals(2, b.getSwitchDx());
        assertEquals(1, b.getSwitchDy());
        assertEquals(0, b.getSwitchDz());
        assertEquals(true, b.isLever());
        assertEquals(List.of("SUGAR_CANE"), b.getProduce());

        Blueprint button = new Blueprint("b", "bamboo farm", null,
                0, 0, 0, false, null);
        assertEquals(List.of(), button.getSteps());
        assertEquals(List.of(), button.getProduce());
        assertEquals(false, button.isLever());

        Map<String, Integer> none = new LinkedHashMap<>();
        assertEquals(none, new Blueprint("b", "b", List.of(), 0, 0, 0, true, null)
                .materials());
    }
}