/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import org.junit.jupiter.api.Test;

class MotionTest {
    /** In half blocks: the middle of the block 10 20. */
    private static final Cell PIVOT = new Cell(20, 0, 40);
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

    /** Applied for real, one after the other: the building is chosen again where it is each time. */
    @Property
    void turnsAndMirrorsForRealGiveThePlaceBack(@ForAll @IntRange(min = -9, max = 9) int west,
            @ForAll @IntRange(min = -9, max = 9) int north, @ForAll @IntRange(min = 1, max = 6) int width,
            @ForAll @IntRange(min = 1, max = 6) int depth) {
        List<Cell> before = new ArrayList<>();
        for (int x = west; x < west + width; x++)
            for (int z = north; z < north + depth; z++)
                before.add(new Cell(x, 5, z));
        for (Motion half : List.of(Motion.NONE.turned(2), Motion.NONE.mirroredEastWest(),
                Motion.NONE.mirroredNorthSouth())) {
            assertEquals(Set.copyOf(before), Set.copyOf(goes(before, half)));
            assertEquals(before, goes(goes(before, half), half));
        }
        List<Cell> now = goes(before, Motion.NONE.turned(1));
        // On the same place when both sides are even or odd, otherwise half a block further
        if ((width + depth) % 2 == 0)
            assertEquals(pivot(before), pivot(now));
        assertEquals(before, goes(now, Motion.NONE.turned(3)));
        assertEquals(goes(before, Motion.NONE.turned(2)), goes(now, Motion.NONE.turned(1)));
        assertEquals(goes(before, Motion.NONE.turned(1).mirroredEastWest()), goes(now, Motion.NONE.mirroredEastWest()));
        assertEquals(goes(before, Motion.NONE.turned(1).mirroredNorthSouth()),
                goes(now, Motion.NONE.mirroredNorthSouth()));
    }

    private static Cell pivot(List<Cell> cells) {
        return Motion.pivot(cells.stream().map(Cell::column).collect(Collectors.toSet()));
    }

    private static List<Cell> goes(List<Cell> cells, Motion motion) {
        return cells.stream().map(cell -> motion.apply(cell, pivot(cells))).toList();
    }

    /** Three by two, from -2 to 0 and from 0 to 1: then two by three, from -1 to 0 and from -1 to 1. */
    @Test
    void aBuildingOnItsSideGoesHalfABlockAway() {
        Cell pivot = new Cell(-2, 0, 1);
        assertEquals(new Cell(0, 0, -1), Motion.NONE.turned(1).apply(new Cell(-2, 0, 0), pivot));
        assertEquals(new Cell(-1, 0, 1), Motion.NONE.turned(1).apply(new Cell(0, 0, 1), pivot));
        assertEquals(new Spot(0.5, 0, -0.5), Motion.NONE.turned(1).apply(new Spot(-1.5, 0, 0.5), pivot));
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

    /** The middle of a block goes to the middle of the block it goes to, and a corner to a corner. */
    @Property
    void spotsGoWithTheirBlock(@ForAll @IntRange(min = 0, max = 3) int turns, @ForAll boolean isMirrored,
            @ForAll @IntRange(min = -20, max = 20) int x, @ForAll @IntRange(min = -20, max = 20) int z,
            @ForAll @IntRange(min = -20, max = 20) int pivot, @ForAll boolean isAlongX) {
        Motion motion = new Motion(turns, isMirrored, new Cell(3, -4, 5));
        // Of even and odd sides
        Cell around = new Cell(pivot, 0, isAlongX ? pivot + 1 : -pivot);
        Cell to = motion.apply(new Cell(x, 2, z), around);
        assertEquals(new Spot(to.x() + 0.5, to.y() + 0.25, to.z() + 0.5),
                motion.apply(new Spot(x + 0.5, 2.25, z + 0.5), around));
    }

    @Test
    void aSpotTurnsClockwise() {
        // A little to the east of the middle: then to the south, to the west and to the north
        Spot spot = new Spot(0.75, 0, 0.5);
        assertEquals(new Spot(0.5, 0, 0.75), Motion.NONE.turned(1).apply(spot, Cell.ZERO));
        assertEquals(new Spot(0.25, 0, 0.5), Motion.NONE.turned(2).apply(spot, Cell.ZERO));
        assertEquals(new Spot(0.5, 0, 0.25), Motion.NONE.turned(3).apply(spot, Cell.ZERO));
        assertEquals(new Spot(0.25, 0, 0.5), Motion.NONE.mirroredEastWest().apply(spot, Cell.ZERO));
    }
}
