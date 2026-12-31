/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import org.junit.jupiter.api.Test;

class OutlineTest {
    private static Segment line(int x1, int y1, int z1, int x2, int y2, int z2) {
        return new Segment(new Cell(x1, y1, z1), new Cell(x2, y2, z2));
    }

    @Test
    void aBoxHasTwelveEdges() {
        Set<Column> columns = Set.of(new Column(0, 0), new Column(1, 0), new Column(2, 0), new Column(0, 1),
                new Column(1, 1), new Column(2, 1));
        assertEquals(
                Set.of(line(0, 5, 0, 3, 5, 0), line(0, 5, 2, 3, 5, 2), line(0, 5, 0, 0, 5, 2), line(3, 5, 0, 3, 5, 2),
                        line(0, 9, 0, 3, 9, 0), line(0, 9, 2, 3, 9, 2), line(0, 9, 0, 0, 9, 2), line(3, 9, 0, 3, 9, 2),
                        line(0, 5, 0, 0, 9, 0), line(3, 5, 0, 3, 9, 0), line(0, 5, 2, 0, 9, 2), line(3, 5, 2, 3, 9, 2)),
                new HashSet<>(Outline.of(columns, 5, 8)));
        assertEquals(12, Outline.of(columns, 5, 8).size());
    }

    @Property
    void aBoxIsTheOutlineOfItsColumns(@ForAll @IntRange(min = -9, max = 9) int west,
            @ForAll @IntRange(min = -9, max = 9) int north, @ForAll @IntRange(min = 1, max = 5) int width,
            @ForAll @IntRange(min = 1, max = 5) int length, @ForAll @IntRange(min = 1, max = 5) int height) {
        Set<Column> columns = new HashSet<>();
        for (int x = 0; x < width; x++)
            for (int z = 0; z < length; z++)
                columns.add(new Column(west + x, north + z));
        List<Segment> box = Outline.box(new Cell(west, 5, north), new Cell(west + width, 5 + height, north + length));
        assertEquals(new HashSet<>(Outline.of(columns, 5, 4 + height)), new HashSet<>(box));
        assertEquals(12, box.size());
    }

    @Test
    void anLHasEighteen() {
        assertEquals(18, Outline.of(Set.of(new Column(0, 0), new Column(0, 1), new Column(1, 1)), 0, 0).size());
    }

    @Test
    void columnsWhichTouchByACornerKeepTheirOwnSides() {
        // Two boxes which share one vertical edge
        assertEquals(23, Outline.of(Set.of(new Column(0, 0), new Column(1, 1)), 0, 0).size());
    }

    @Test
    void nothingHasNoEdge() {
        assertEquals(List.of(), Outline.of(Set.of(), 0, 0));
    }

    @Property
    void theGroundLinesAreTheBorder(@ForAll("columns") Set<Column> columns) {
        // Each side of a block next to nothing, once
        Map<Segment, Integer> seen = new HashMap<>();
        for (Segment line : Outline.of(columns, 0, 3)) {
            if (line.from().y() != 0 || line.to().y() != 0)
                continue;
            Cell step = line.from().x() == line.to().x() ? new Cell(0, 0, 1) : new Cell(1, 0, 0);
            for (Cell at = line.from(); !at.equals(line.to()); at = at.plus(step))
                seen.merge(new Segment(at, at.plus(step)), 1, Integer::sum);
        }
        Set<Segment> border = new HashSet<>();
        for (Column column : columns) {
            int x = column.x();
            int z = column.z();
            if (!columns.contains(column.plus(-1, 0)))
                border.add(line(x, 0, z, x, 0, z + 1));
            if (!columns.contains(column.plus(1, 0)))
                border.add(line(x + 1, 0, z, x + 1, 0, z + 1));
            if (!columns.contains(column.plus(0, -1)))
                border.add(line(x, 0, z, x + 1, 0, z));
            if (!columns.contains(column.plus(0, 1)))
                border.add(line(x, 0, z + 1, x + 1, 0, z + 1));
        }
        assertEquals(border, seen.keySet());
        assertTrue(seen.values().stream().allMatch(times -> times == 1));
    }

    @Property
    void linesAreAsLongAsPossible(@ForAll("columns") Set<Column> columns) {
        List<Segment> lines = Outline.of(columns, 0, 0);
        Set<Cell> posts = new HashSet<>();
        for (Segment line : lines)
            if (line.from().y() != line.to().y())
                posts.add(line.from());
        // A line only stops where the border turns, which is where a post stands
        for (Segment line : lines)
            if (line.from().y() == 0 && line.to().y() == 0)
                assertTrue(posts.contains(line.from()) && posts.contains(line.to()), line::toString);
    }

    @Provide
    Arbitrary<Set<Column>> columns() {
        Arbitrary<Integer> number = Arbitraries.integers().between(-3, 3);
        return Combinators.combine(number, number).as(Column::new).set().ofMaxSize(30);
    }
}
