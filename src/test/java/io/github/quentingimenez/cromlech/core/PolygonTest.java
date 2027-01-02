/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.quentingimenez.cromlech.core.Polygon.Problem;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Assume;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import org.junit.jupiter.api.Test;

class PolygonTest {
    private static List<Column> corners(int... numbers) {
        List<Column> corners = new ArrayList<>();
        for (int i = 0; i < numbers.length; i += 2)
            corners.add(new Column(numbers[i], numbers[i + 1]));
        return corners;
    }

    /** Drawn with # where a column is chosen, north above. */
    private static String draw(List<Column> corners, int width, int height) {
        Set<Column> columns = Polygon.columns(corners);
        StringBuilder drawing = new StringBuilder();
        for (int z = 0; z < height; z++) {
            for (int x = 0; x < width; x++)
                drawing.append(columns.contains(new Column(x, z)) ? '#' : '.');
            drawing.append('\n');
        }
        return drawing.toString();
    }

    @Test
    void aRectangleHoldsItsBorders() {
        assertEquals("""
                .....
                .###.
                .###.
                .....
                """, draw(corners(1, 1, 3, 1, 3, 2, 1, 2), 5, 4));
    }

    @Test
    void aHollowCornerStaysOut() {
        assertEquals("""
                ##...
                ##...
                #####
                #####
                """, draw(corners(0, 0, 1, 0, 1, 2, 4, 2, 4, 3, 0, 3), 5, 4));
    }

    @Test
    void aDiagonalTakesOnlyTheColumnsItCrosses() {
        assertEquals("""
                #...
                ##..
                ###.
                ####
                """, draw(corners(0, 0, 3, 3, 0, 3), 4, 4));
        // Half a column is enough: a wall drawn askew is not cut
        assertEquals("""
                ##...
                ####.
                #####
                """, draw(corners(0, 0, 4, 2, 0, 2), 5, 3));
    }

    @Test
    void refusalsAreExplained() {
        assertEquals(Optional.of(Problem.TOO_FEW), Polygon.check(corners()));
        assertEquals(Optional.of(Problem.TOO_FEW), Polygon.check(corners(0, 0, 5, 5)));
        assertEquals(Optional.of(Problem.REPEATED), Polygon.check(corners(0, 0, 5, 0, 5, 5, 0, 0)));
        assertEquals(Optional.of(Problem.FLAT), Polygon.check(corners(0, 0, 2, 2, 5, 5)));
        assertEquals(Optional.of(Problem.CROSSED), Polygon.check(corners(0, 0, 5, 5, 5, 0, 0, 5)));
        // A corner on another side, then a side which goes back over the one before
        assertEquals(Optional.of(Problem.CROSSED), Polygon.check(corners(0, 0, 6, 0, 6, 6, 3, 0, 0, 6)));
        assertEquals(Optional.of(Problem.CROSSED), Polygon.check(corners(0, 0, 6, 0, 3, 0, 3, 5)));
        assertEquals(Optional.empty(), Polygon.check(corners(0, 0, 3, 0, 6, 0, 6, 6)));
        assertThrows(IllegalArgumentException.class, () -> Polygon.columns(corners(0, 0, 5, 5, 5, 0, 0, 5)));
    }

    @Test
    void someWayAroundTheirPlaceMakesPointsAnOutline() {
        assertFalse(Polygon.isDrawnBy(corners()));
        assertFalse(Polygon.isDrawnBy(corners(0, 0)));
        assertFalse(Polygon.isDrawnBy(corners(0, 0, 5, 5)));
        assertFalse(Polygon.isDrawnBy(corners(0, 0, 2, 2, 5, 5)));
        assertTrue(Polygon.isDrawnBy(corners(0, 0, 5, 0, 0, 5)));
        // Crossed, with a corner inside: there are several ways to go around
        assertFalse(Polygon.isDrawnBy(corners(0, 0, 9, 9, 9, 0, 0, 9, 4, 2)));
        // Too large is no reason to take even more
        assertTrue(Polygon.isDrawnBy(corners(0, 0, 1000, 0, 1000, 999)));
    }

    @Test
    void aPointOverAnotherOneIsNoOtherCorner() {
        assertEquals(corners(0, 0, 5, 0, 5, 5), Polygon.corners(corners(0, 0, 5, 0, 0, 0, 5, 5, 5, 0)));
        assertTrue(Polygon.isDrawnBy(corners(0, 0, 5, 0, 5, 5, 0, 0)));
        assertFalse(Polygon.isDrawnBy(corners(0, 0, 5, 0, 0, 0)));
    }

    @Test
    void pointsInNoOrderArePutAroundTheirPlace() {
        assertEquals(Polygon.columns(corners(0, 0, 6, 0, 6, 6, 0, 6)),
                Polygon.columns(Polygon.corners(corners(0, 0, 6, 6, 6, 0, 0, 6))));
        // With others in the middle of the sides
        assertEquals(Polygon.columns(corners(0, 0, 6, 0, 6, 6, 0, 6)),
                Polygon.columns(Polygon.corners(corners(0, 3, 6, 3, 0, 0, 6, 6, 3, 0, 3, 6, 6, 0, 0, 6))));
        // One which is inside could be anywhere on the way: the order stays as it is
        List<Column> unclear = corners(0, 0, 9, 9, 9, 0, 0, 9, 4, 2);
        assertEquals(unclear, Polygon.corners(unclear));
    }

    @Property
    void anOutlineStaysAsItIsDrawn(@ForAll("simplePolygons") List<Column> corners) {
        assertEquals(corners, Polygon.corners(corners));
        assertTrue(Polygon.isDrawnBy(corners));
    }

    /** On a curve without any hollow, there is a single way around. */
    @Property
    void theOrderDoesNotMatterWithoutAHollow(@ForAll("curves") List<Column> corners) {
        List<Column> around = corners.stream().sorted(Comparator.comparingInt(Column::x)).toList();
        assertTrue(Polygon.isDrawnBy(corners));
        assertEquals(Polygon.columns(around), Polygon.columns(Polygon.corners(corners)));
    }

    @Provide
    Arbitrary<List<Column>> curves() {
        return Arbitraries.integers().between(-6, 6).list().uniqueElements().ofMinSize(3).ofMaxSize(9)
                .map(numbers -> numbers.stream().map(x -> new Column(x, x * x)).toList());
    }

    @Test
    void aSideOverACornerIsSeenFromAnyFirstCorner() {
        List<Column> corners = corners(0, 0, 6, 0, 6, 6, 3, 0, 0, 6);
        for (int first = 0; first < corners.size(); first++) {
            Collections.rotate(corners, 1);
            assertEquals(Optional.of(Problem.CROSSED), Polygon.check(corners));
        }
    }

    @Test
    void aPolygonAcrossTheWorldIsRefusedAtOnce() {
        int far = 30_000_000;
        assertEquals(Optional.of(Problem.TOO_LARGE), Polygon.check(corners(-far, -far, far, -far, far, far)));
        assertEquals(Optional.empty(), Polygon.check(corners(0, 0, 999, 0, 999, 999, 0, 999)));
        assertEquals(Optional.of(Problem.TOO_LARGE), Polygon.check(corners(0, 0, 1000, 0, 1000, 999, 0, 999)));
        // Far from the middle of the world, but small
        assertEquals(6, Polygon.columns(corners(far, far, far + 2, far, far + 2, far + 2)).size());
    }

    /** It is worked out again at each step of the wheel. */
    @Test
    void manyCornersAroundALargePlaceTakeNoTime() {
        List<Column> corners = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            double angle = 2 * Math.PI * i / 200;
            corners.add(new Column((int) Math.round(499 * Math.cos(angle)), (int) Math.round(499 * Math.sin(angle))));
        }
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> assertEquals(784_033, Polygon.columns(corners).size()));
        // Enough to know that there are too many
        int found = Polygon.columns(corners, 1000).size();
        assertTrue(found > 1000 && found < 3000, "Found " + found);
        assertEquals(784_033, Polygon.columns(corners, 784_033).size());
        // As many as allowed in the first rows, and others after them
        assertEquals(60, Polygon.columns(corners(0, 0, 9, 0, 9, 9, 0, 9), 50).size());
    }

    @Test
    void itsAreaIsKnownAtOnce() {
        assertEquals(81, Polygon.area(corners(0, 0, 9, 0, 9, 9, 0, 9)));
        assertEquals(81, Polygon.area(corners(5, 14, 14, 14, 14, 5, 5, 5)));
        assertEquals(4, Polygon.area(corners(0, 0, 3, 0, 0, 3)));
        // With a hollow
        assertEquals(75, Polygon.area(corners(0, 0, 10, 0, 10, 10, 5, 5, 0, 10)));
    }

    /** Whatever its corners are, it holds what a drawing of it covers. */
    @Property
    void itIsWhatADrawingCovers(@ForAll("simplePolygons") List<Column> corners) {
        Path2D drawing = new Path2D.Double();
        drawing.moveTo(corners.getFirst().x(), corners.getFirst().z());
        corners.forEach(corner -> drawing.lineTo(corner.x(), corner.z()));
        drawing.closePath();
        Set<Column> covered = new HashSet<>();
        for (int x = -7; x <= 7; x++)
            for (int z = -7; z <= 7; z++) {
                Area common = new Area(drawing);
                common.intersect(new Area(new Rectangle2D.Double(x - 0.5, z - 0.5, 1, 1)));
                // A side which only touches the block leaves a line at most
                if (common.getBounds2D().getWidth() > 1e-6 && common.getBounds2D().getHeight() > 1e-6)
                    covered.add(new Column(x, z));
            }
        assertEquals(covered, Polygon.columns(corners));
        assertTrue(Polygon.area(corners) <= covered.size(), "It would be refused for nothing");
    }

    @Provide
    Arbitrary<List<Column>> simplePolygons() {
        Arbitrary<Integer> number = Arbitraries.integers().between(-6, 6);
        return Combinators.combine(number, number).as(Column::new).list().ofMinSize(3).ofMaxSize(6)
                .filter(corners -> Polygon.check(corners).isEmpty());
    }

    @Property
    void everyCornerIsInside(@ForAll("polygons") List<Column> corners) {
        assertTrue(Polygon.columns(corners).containsAll(corners));
    }

    @Property
    void everythingStaysBetweenTheCorners(@ForAll("polygons") List<Column> corners) {
        for (Column column : Polygon.columns(corners)) {
            assertTrue(corners.stream().anyMatch(corner -> corner.x() <= column.x()));
            assertTrue(corners.stream().anyMatch(corner -> corner.x() >= column.x()));
            assertTrue(corners.stream().anyMatch(corner -> corner.z() <= column.z()));
            assertTrue(corners.stream().anyMatch(corner -> corner.z() >= column.z()));
        }
    }

    @Property
    void theFirstCornerAndTheDirectionDoNotMatter(@ForAll("polygons") List<Column> corners,
            @ForAll @IntRange(max = 7) int first) {
        List<Column> others = new ArrayList<>(corners);
        Collections.rotate(others, first);
        Collections.reverse(others);
        assertEquals(Polygon.columns(corners), Polygon.columns(others));
    }

    @Property
    void turningThePolygonTurnsItsColumns(@ForAll("polygons") List<Column> corners) {
        Set<Column> turned = Polygon.columns(corners).stream().map(PolygonTest::turn).collect(Collectors.toSet());
        assertEquals(turned, Polygon.columns(corners.stream().map(PolygonTest::turn).toList()));
    }

    private static Column turn(Column column) {
        return new Column(-column.z(), column.x());
    }

    @Property
    void itIsInOnePiece(@ForAll("polygons") List<Column> corners) {
        Set<Column> left = new HashSet<>(Polygon.columns(corners));
        List<Column> next = new ArrayList<>(List.of(corners.getFirst()));
        left.remove(corners.getFirst());
        while (!next.isEmpty()) {
            Column column = next.removeLast();
            for (int dx = -1; dx <= 1; dx++)
                for (int dz = -1; dz <= 1; dz++)
                    if (left.remove(column.plus(dx, dz)))
                        next.add(column.plus(dx, dz));
        }
        assertTrue(left.isEmpty(), () -> "Apart: " + left);
    }

    @Property
    void aRectangleIsExactlyItsColumns(@ForAll @IntRange(min = -50, max = 50) int x,
            @ForAll @IntRange(min = -50, max = 50) int z, @ForAll @IntRange(min = 1, max = 20) int width,
            @ForAll @IntRange(min = 1, max = 20) int depth) {
        Set<Column> columns = Polygon.columns(corners(x, z, x + width, z, x + width, z + depth, x, z + depth));
        assertEquals((width + 1) * (depth + 1), columns.size());
        assertFalse(columns.contains(new Column(x - 1, z)));
    }

    @Property
    void anyCornersGiveAnAnswer(@ForAll("anyCorners") List<Column> corners) {
        Assume.that(Polygon.check(corners).isEmpty());
        assertFalse(Polygon.columns(corners).isEmpty());
    }

    @Provide
    Arbitrary<List<Column>> anyCorners() {
        Arbitrary<Integer> number = Arbitraries.integers().between(-12, 12);
        return Combinators.combine(number, number).as(Column::new).list().ofMinSize(3).ofMaxSize(4);
    }

    /** Star shaped around the middle: never crossed, often hollow. */
    @Provide
    Arbitrary<List<Column>> polygons() {
        return Arbitraries.integers().between(3, 24).list().ofMinSize(3).ofMaxSize(8).map(distances -> {
            List<Column> corners = new ArrayList<>();
            for (int i = 0; i < distances.size(); i++) {
                double angle = 2 * Math.PI * i / distances.size();
                corners.add(new Column((int) Math.round(Math.cos(angle) * distances.get(i)),
                        (int) Math.round(Math.sin(angle) * distances.get(i))));
            }
            return corners;
        }).filter(corners -> Polygon.check(corners).isEmpty());
    }
}
