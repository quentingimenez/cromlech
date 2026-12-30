/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import org.junit.jupiter.api.Test;

class MotionTest {
    private static final Cell PIVOT = new Cell(10, 64, 20);
    // Two blocks east, one up and five south of the pivot
    private static final Cell BLOCK = new Cell(12, 65, 25);

    @Test
    void aQuarterTurnIsClockwise() {
        // East goes to the south, south goes to the west
        assertEquals(new Cell(5, 65, 22), Motion.NONE.turned(1).apply(BLOCK, PIVOT));
    }

    @Test
    void aMirrorSwapsTwoSides() {
        assertEquals(new Cell(8, 65, 25), Motion.NONE.mirroredEastWest().apply(BLOCK, PIVOT));
        assertEquals(new Cell(12, 65, 15), Motion.NONE.mirroredNorthSouth().apply(BLOCK, PIVOT));
    }

    @Test
    void aShiftDoesNotTurnWithTheBuilding() {
        Motion motion = Motion.NONE.moved(new Cell(0, 2, -5)).turned(1);
        assertEquals(new Cell(5, 67, 17), motion.apply(BLOCK, PIVOT));
        assertEquals(new Cell(0, 2, -4), motion.moved(new Cell(0, 0, 1)).shift());
    }

    @Property
    void eachStepComesAfterTheOthers(@ForAll("motions") Motion motion, @ForAll("cells") Cell cell,
            @ForAll @IntRange(min = -5, max = 5) int quarters) {
        Cell still = new Motion(motion.turns(), motion.isMirrored(), Cell.ZERO).apply(cell, PIVOT);
        assertEquals(Motion.NONE.turned(quarters).apply(still, PIVOT).plus(motion.shift()),
                motion.turned(quarters).apply(cell, PIVOT));
        assertEquals(Motion.NONE.mirroredEastWest().apply(still, PIVOT).plus(motion.shift()),
                motion.mirroredEastWest().apply(cell, PIVOT));
        assertEquals(Motion.NONE.mirroredNorthSouth().apply(still, PIVOT).plus(motion.shift()),
                motion.mirroredNorthSouth().apply(cell, PIVOT));
    }

    @Property
    void goingAroundChangesNothing(@ForAll("motions") Motion motion) {
        assertEquals(motion, motion.turned(4));
        assertEquals(motion, motion.turned(1).turned(-1));
        assertEquals(motion, motion.mirroredEastWest().mirroredEastWest());
        assertEquals(motion, motion.mirroredNorthSouth().mirroredNorthSouth());
        assertEquals(motion.turned(2), motion.mirroredEastWest().mirroredNorthSouth());
    }

    @Provide
    Arbitrary<Cell> cells() {
        Arbitrary<Integer> number = Arbitraries.integers().between(-40, 40);
        return Combinators.combine(number, number, number).as(Cell::new);
    }

    @Provide
    Arbitrary<Motion> motions() {
        return Combinators.combine(Arbitraries.integers().between(0, 3), Arbitraries.of(true, false), cells())
                .as(Motion::new);
    }

    @Test
    void columnOfACellForgetsItsHeight() {
        assertEquals(new Column(4, -6), new Cell(4, 5, -6).column());
    }
}
