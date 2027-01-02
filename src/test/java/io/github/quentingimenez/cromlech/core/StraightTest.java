/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import org.junit.jupiter.api.Test;

class StraightTest {
    private static List<Column> corners(int... numbers) {
        List<Column> corners = new ArrayList<>();
        for (int i = 0; i < numbers.length; i += 2)
            corners.add(new Column(numbers[i], numbers[i + 1]));
        return corners;
    }

    /** Drawn with # where a column is chosen, north above. */
    private static String draw(List<Column> points, int width, int height) {
        Set<Column> columns = Polygon.columns(Straight.around(points).orElseThrow());
        StringBuilder drawing = new StringBuilder();
        for (int z = 0; z < height; z++) {
            for (int x = 0; x < width; x++)
                drawing.append(columns.contains(new Column(x, z)) ? '#' : '.');
            drawing.append('\n');
        }
        return drawing.toString();
    }

    @Test
    void threePointsMakeAnLInAnyOrder() {
        String wanted = """
                #########
                #########
                #########
                ####.....
                ####.....
                ####.....
                """;
        assertEquals(wanted, draw(corners(0, 0, 8, 2, 3, 5), 9, 6));
        assertEquals(wanted, draw(corners(8, 2, 0, 0, 3, 5), 9, 6));
        assertEquals(wanted, draw(corners(3, 5, 8, 2, 0, 0), 9, 6));
    }

    @Test
    void aPointBetweenTwoCornersIsTheHollow() {
        assertEquals("""
                #########
                #########
                #########
                ...######
                ...######
                ...######
                """, draw(corners(0, 0, 8, 5, 3, 2), 9, 6));
    }

    @Test
    void aRectangleNeedsNoFourthCorner() {
        assertEquals(Optional.of(corners(0, 0, 6, 0, 6, 4, 0, 4)), Straight.around(corners(0, 0, 6, 0, 6, 4)));
        // A third point to make a box larger
        assertEquals(Optional.of(corners(0, 0, 6, 0, 6, 6, 6, 7, 0, 7)), Straight.around(corners(0, 0, 6, 6, 6, 7)));
    }

    @Test
    void aForgottenCornerIsFoundAgain() {
        List<Column> building = corners(0, 0, 6, 0, 6, 3, 3, 3, 3, 6, 0, 6);
        assertEquals(Optional.of(building), Straight.around(building));
        assertEquals(Optional.of(building), Straight.around(building.subList(0, 5)));
    }

    @Test
    void pointsTellWhenTheyAreEnough() {
        assertFalse(Straight.isDrawnBy(corners()));
        assertFalse(Straight.isDrawnBy(corners(0, 0, 5, 5)));
        assertFalse(Straight.isDrawnBy(corners(0, 0, 2, 2, 5, 5)));
        assertTrue(Straight.isDrawnBy(corners(0, 0, 5, 1, 1, 5)));
        // In no order, then in an order which only diagonals can follow
        assertFalse(Straight.isDrawnBy(corners(0, 0, 9, 9, 9, 0, 0, 9, 4, 2)));
        assertFalse(Straight.isDrawnBy(corners(4, 5, 1, 5, 6, 8, 3, 2)));
        // Too large is no reason to take even more
        assertTrue(Straight.isDrawnBy(corners(0, 0, 1000, 0, 1000, 999)));
    }

    /** It is worked out again at each step of the wheel. */
    @Test
    void manyPointsTakeNoTime() {
        for (int count : new int[]{12, 40, 100, 200}) {
            List<Column> points = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                double angle = 2 * Math.PI * (i + 0.5) / count;
                points.add(
                        new Column((int) Math.round(490 * Math.cos(angle)), (int) Math.round(470 * Math.sin(angle))));
            }
            assertTimeoutPreemptively(Duration.ofSeconds(1),
                    () -> assertTrue(Straight.around(points).isPresent(), count + " points"));
        }
    }

    /** Each tooth leaves a doubt: to try them all together would take for ever. */
    @Test
    void manyTeethAreFollowedWithoutTryingAll() {
        for (int count : new int[]{6, 30, 98}) {
            List<Column> teeth = new ArrayList<>();
            for (int i = 0; i <= 2 * count; i++)
                teeth.add(new Column(4 * i, i % 2 == 0 ? 0 : -20 - i % 7));
            teeth.add(new Column(8 * count, 9));
            List<Column> outline = assertTimeoutPreemptively(Duration.ofSeconds(1),
                    () -> Straight.around(teeth).orElseThrow(), count + " teeth");
            assertEquals(Optional.empty(), Polygon.check(outline));
            assertTrue(Polygon.area(outline) < 8L * count * 27, "Hardly better than a box: " + Polygon.area(outline));
        }
    }

    private static boolean isAskew(Column a, Column b) {
        return a.x() != b.x() && a.z() != b.z();
    }

    /** The smallest of all those which turn once where a side is askew, by trying them all. */
    private static long smallest(List<Column> points) {
        long smallest = Long.MAX_VALUE;
        for (int choice = 0; choice < 1 << points.size(); choice++) {
            List<Column> outline = new ArrayList<>();
            for (int i = 0; i < points.size(); i++) {
                Column a = points.get(i);
                Column b = points.get((i + 1) % points.size());
                outline.add(a);
                if (isAskew(a, b))
                    outline.add((choice >> i & 1) == 0 ? new Column(b.x(), a.z()) : new Column(a.x(), b.z()));
            }
            boolean isSameWay = Polygon.twiceArea(outline) > 0 == Polygon.twiceArea(points) > 0;
            if (Polygon.check(outline).isEmpty() && isSameWay)
                smallest = Math.min(smallest, Polygon.area(outline));
        }
        return smallest;
    }

    @Property(tries = 5000)
    void itIsFoundWheneverThereIsOne(@ForAll("outlines") List<Column> points) {
        Optional<Long> found = Straight.around(points).map(Polygon::area);
        long smallest = smallest(points);
        assertEquals(smallest < Long.MAX_VALUE, found.isPresent());
        if (points.size() == 3)
            assertEquals(Optional.of(smallest), found);
    }

    @Property
    void itGoesThroughThePointsAlongTheBlocks(@ForAll("outlines") List<Column> points) {
        Straight.around(points).ifPresent(outline -> {
            assertEquals(Optional.empty(), Polygon.check(outline));
            for (int i = 0; i < outline.size(); i++)
                assertFalse(isAskew(outline.get(i), outline.get((i + 1) % outline.size())), "Askew: " + outline);
            assertEquals(points, outline.stream().filter(points::contains).toList());
            assertEquals(Optional.of(outline), Straight.around(outline), "Not the same with all its corners");
        });
    }

    /** The building is turned with its points: they must still draw the same. */
    @Property
    void itTurnsWithItsPoints(@ForAll("outlines") List<Column> points) {
        List<UnaryOperator<Column>> ways = List.of(point -> new Column(-point.z(), point.x()),
                point -> new Column(-point.x(), point.z()), point -> new Column(point.x() + 1000, point.z() - 77));
        for (UnaryOperator<Column> way : ways)
            assertEquals(Straight.around(points).map(outline -> outline.stream().map(way).toList()),
                    Straight.around(points.stream().map(way).toList()));
    }

    @Provide
    Arbitrary<List<Column>> outlines() {
        Arbitrary<Integer> number = Arbitraries.integers().between(-6, 6);
        return Combinators.combine(number, number).as(Column::new).list().ofMinSize(3).ofMaxSize(7)
                .filter(corners -> Polygon.check(corners).isEmpty());
    }
}
