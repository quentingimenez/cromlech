/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.quentingimenez.cromlech.core.ChangeSet.Change;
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
import org.junit.jupiter.api.Test;

/** What keeps many blocks does the same as the sets and the maps of Java, in less room. */
class CellsTest {
    private record Step(Cell cell, int what) {
    }

    @Provide
    Arbitrary<Cell> cells() {
        // Close to each other, on both sides of zero, and as far as the world goes
        Arbitrary<Integer> flat = Arbitraries.oneOf(Arbitraries.integers().between(-9, 9),
                Arbitraries.of(-30_000_000, -29_999_993, 29_999_992, 30_000_000));
        Arbitrary<Integer> high = Arbitraries.oneOf(Arbitraries.integers().between(-9, 9), Arbitraries.of(-2032, 2031));
        return Combinators.combine(flat, high, flat).as(Cell::new);
    }

    @Provide
    Arbitrary<List<Step>> steps() {
        return Combinators.combine(this.cells(), Arbitraries.integers().between(0, 5)).as(Step::new).list()
                .ofMaxSize(200);
    }

    @Property
    void aSetOfCellsIsASet(@ForAll("steps") List<Step> steps) {
        Set<Cell> expected = new HashSet<>();
        CellSet set = new CellSet();
        for (Step step : steps) {
            Cell cell = step.cell();
            if (step.what() == 0)
                assertEquals(expected.remove(cell), set.remove(cell));
            else
                assertEquals(expected.add(cell), set.add(cell));
            assertEquals(expected.size(), set.size());
            assertEquals(expected.contains(cell), set.contains(cell.x(), cell.y(), cell.z()));
        }
        assertEquals(expected, set);
        assertEquals(expected, new HashSet<>(set));
        for (Step step : steps)
            assertEquals(expected.contains(step.cell().plus(new Cell(1, 0, 0))),
                    set.contains(step.cell().plus(new Cell(1, 0, 0))));
        assertEquals(expected.removeIf(cell -> cell.x() % 2 == 0), set.removeIf(cell -> cell.x() % 2 == 0));
        assertEquals(expected, new HashSet<>(set));
        assertEquals(expected.size(), set.size());
    }

    @Property
    void aSetOfColumnsIsASet(@ForAll("steps") List<Step> steps) {
        Set<Column> expected = new HashSet<>();
        ColumnSet set = new ColumnSet();
        for (Step step : steps) {
            Column column = step.cell().column();
            if (step.what() == 0)
                assertEquals(expected.remove(column), set.remove(column));
            else
                assertEquals(expected.add(column), set.add(column));
            assertEquals(expected.contains(column), set.contains(column));
        }
        assertEquals(expected, new HashSet<>(set));
        assertEquals(new ColumnSet(expected), set);
        assertEquals(expected.removeIf(column -> column.x() % 2 == 0), set.removeIf(column -> column.x() % 2 == 0));
        assertEquals(expected, set);
        assertFalse(set.contains("a column"));
    }

    @Property
    void changesAreAMap(@ForAll("steps") List<Step> steps, @ForAll("cells") Cell source) {
        Map<Cell, Change<String>> expected = new HashMap<>();
        Changes<String> changes = new Changes<>();
        for (Step step : steps) {
            Cell cell = step.cell();
            Change<String> change = new Change<>("before" + step.what(), "after", step.what() % 2 == 0 ? source : null);
            if (step.what() == 0)
                assertEquals(expected.remove(cell), changes.remove(cell));
            else
                assertEquals(expected.put(cell, change), changes.put(cell, change));
            assertEquals(expected.size(), changes.size());
            assertEquals(expected.get(cell), changes.get(cell));
        }
        assertEquals(expected, changes);
        assertEquals(expected, new HashMap<>(changes));
        assertEquals(expected.keySet(), new HashSet<>(changes.keySet()));
        assertEquals(new Changes<>(expected), changes);
        Map<Cell, Change<String>> visited = new HashMap<>();
        changes.forEach(visited::put);
        assertEquals(expected, visited);
        assertEquals(expected.size(), changes.entrySet().size());
        Set<Cell> boxes = new HashSet<>();
        changes.visitBoxes((x, y, z) -> assertTrue(boxes.add(new Cell(x >> 3, y >> 3, z >> 3)), "Told twice"));
        Set<Cell> expectedBoxes = new HashSet<>();
        expected.keySet().forEach(cell -> expectedBoxes.add(new Cell(cell.x() >> 3, cell.y() >> 3, cell.z() >> 3)));
        assertEquals(expectedBoxes, boxes);
        for (Step step : steps)
            assertEquals(expected.containsKey(step.cell()), changes.keySet().contains(step.cell()));
        changes.entrySet().removeIf(entry -> entry.getValue().from() == null);
        expected.entrySet().removeIf(entry -> entry.getValue().from() == null);
        assertEquals(expected, new HashMap<>(changes));
        assertEquals(expected.size(), changes.size());
    }

    @Test
    void theWorldEndsWhereItsPlacesDo() {
        int far = 1 << 25;
        int high = 1 << 11;
        for (Cell last : List.of(new Cell(far - 1, 0, 0), new Cell(1 - far, 0, 0), new Cell(0, high - 1, 0),
                new Cell(0, -high, 0), new Cell(0, 0, far - 1), new Cell(0, 0, 1 - far))) {
            assertEquals(last, Boxes.unpack(Boxes.pack(last.x(), last.y(), last.z())));
            assertEquals(Set.of(last), new CellSet(Set.of(last)));
        }
        for (Cell beyond : List.of(new Cell(far, 0, 0), new Cell(-far, 0, 0), new Cell(0, high, 0),
                new Cell(0, -high - 1, 0), new Cell(0, 0, far), new Cell(0, 0, -far)))
            assertThrows(IllegalArgumentException.class, () -> Boxes.pack(beyond.x(), beyond.y(), beyond.z()));
    }

    /** What is that far is nowhere: it must not be taken for a place in the world. */
    @Test
    void nothingIsBeyondTheWorld() {
        CellSet set = new CellSet();
        set.add(Cell.ZERO);
        Changes<String> changes = new Changes<>();
        changes.put(Cell.ZERO, new Change<>("before", "after", null));
        for (Cell far : List.of(new Cell(1 << 26, 0, 0), new Cell(0, 1 << 21, 0), new Cell(0, 0, 1 << 26),
                new Cell(Integer.MIN_VALUE, 0, 0), new Cell(0, Integer.MIN_VALUE, 0),
                new Cell(0, 0, Integer.MIN_VALUE))) {
            assertFalse(set.contains(far));
            assertFalse(set.remove(far));
            assertThrows(IllegalArgumentException.class, () -> set.add(far));
            assertNull(changes.get(far));
            assertThrows(IllegalArgumentException.class, () -> changes.put(far, new Change<>("before", "after", null)));
            assertThrows(IllegalArgumentException.class,
                    () -> changes.put(Cell.ZERO, new Change<>("before", "after", far)));
        }
        assertFalse(set.contains("a cell"));
        assertNull(changes.get("a cell"));
    }
}
