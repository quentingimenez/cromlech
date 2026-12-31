/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import org.junit.jupiter.api.Test;

class SpaceTest {
    /** A floor and a roof with a room between them, at x 3 and z -2. */
    private final Space room = new Space(List.of(List.of(new Cell(3, 4, -2), new Cell(3, 0, -2))));

    /** As wide and as high as a player. */
    private static boolean isIn(Space space, double x, double y, double z) {
        return space.holds(new Spot(x - 0.3, y, z - 0.3), new Spot(x + 0.3, y + 1.8, z + 0.3));
    }

    @Test
    void somebodyInTheRoomIsInTheWay() {
        assertTrue(isIn(room, 3.5, 1, -1.5));
        assertTrue(isIn(room, 3.5, 2.5, -1.5));
    }

    @Test
    void somebodyOnTheRoofIsInTheWay() {
        assertTrue(isIn(room, 3.5, 5, -1.5));
        assertFalse(isIn(room, 3.5, 5.01, -1.5));
    }

    @Test
    void somebodyUnderTheFloorIsNot() {
        assertFalse(isIn(room, 3.5, -1.8, -1.5));
        assertTrue(isIn(room, 3.5, -1.79, -1.5));
    }

    @Test
    void somebodyAgainstTheWallIsNot() {
        assertFalse(isIn(room, 2.7, 1, -1.5));
        assertTrue(isIn(room, 2.71, 1, -1.5));
        assertFalse(isIn(room, 4.3, 1, -1.5));
        assertTrue(isIn(room, 4.29, 1, -1.5));
        assertFalse(isIn(room, 3.5, 1, -2.31));
        assertTrue(isIn(room, 3.5, 1, -2.29));
        assertFalse(isIn(room, 3.5, 1, -0.7));
        assertTrue(isIn(room, 3.5, 1, -0.71));
    }

    @Test
    void touchingIsNotBeingInside() {
        assertFalse(room.holds(new Spot(2, 1, -2), new Spot(3, 2, -1)));
        assertFalse(room.holds(new Spot(4, 1, -2), new Spot(5, 2, -1)));
        assertFalse(room.holds(new Spot(3, 1, -3), new Spot(4, 2, -2)));
        assertFalse(room.holds(new Spot(3, 1, -1), new Spot(4, 2, 0)));
        assertTrue(room.holds(new Spot(3, 1, -2), new Spot(4, 2, -1)));
    }

    @Test
    void betweenTwoPlacesNobodyIsInTheWay() {
        Space space = new Space(List.of(List.of(new Cell(3, 0, -2)), List.of(new Cell(3, 10, -2))));
        assertFalse(isIn(space, 3.5, 5, -1.5));
        assertTrue(isIn(space, 3.5, 0, -1.5));
        assertTrue(isIn(space, 3.5, 10, -1.5));
    }

    @Property
    void whatIsWrittenDownIsTheSame(@ForAll @IntRange(min = -3, max = 3) int x,
            @ForAll @IntRange(min = -9, max = 9) int y, @ForAll @IntRange(min = -3, max = 3) int z) {
        Space space = new Space(List.of(List.of(new Cell(0, 5, 1), new Cell(0, 7, 1), new Cell(2, 0, -1)),
                List.of(new Cell(0, -6, 1), new Cell(-3, 0, 0))));
        Space read = new Space(space.numbers());
        assertEquals(isIn(space, x + 0.5, y, z + 0.5), isIn(read, x + 0.5, y, z + 0.5));
        assertEquals(16, space.numbers().length);
    }

    @Test
    void aCutColumnIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> new Space(new int[]{1, 2, 3}));
    }

    @Property
    void insideABlockIsAlwaysInTheWay(@ForAll @IntRange(min = -40, max = 40) int x,
            @ForAll @IntRange(min = -40, max = 40) int y, @ForAll @IntRange(min = -40, max = 40) int z) {
        Space space = new Space(List.of(Set.of(new Cell(x, y, z))));
        assertTrue(isIn(space, x + 0.5, y, z + 0.5));
        assertEquals(false, isIn(space, x + 2.5, y, z + 0.5));
        assertEquals(false, isIn(space, x + 0.5, y, z + 2.5));
    }
}
