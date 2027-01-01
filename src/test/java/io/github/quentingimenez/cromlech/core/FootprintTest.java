/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;
import org.junit.jupiter.api.Test;

class FootprintTest {
    private static Footprint box(int west, int bottom, int north, int east, int top, int south) {
        return new Footprint(List.of(new Footprint.Box(west, bottom, north, east, top, south)));
    }

    private static List<Cell> cells(int west, int bottom, int north, int east, int top, int south) {
        List<Cell> cells = new ArrayList<>();
        for (int x = west; x <= east; x++)
            for (int y = bottom; y <= top; y++)
                for (int z = north; z <= south; z++)
                    cells.add(new Cell(x, y, z));
        return cells;
    }

    private static boolean holds(Footprint footprint, Cell cell) {
        return footprint.meets(box(cell.x(), cell.y(), cell.z(), cell.x(), cell.y(), cell.z()));
    }

    /** One for each column, each with its own layers: nothing can be put together. */
    private static Footprint.Box apart(int number) {
        return new Footprint.Box(3 * number, number % 2, 0, 3 * number, number % 2, 0);
    }

    private static List<Footprint.Box> apart(int from, int to) {
        List<Footprint.Box> boxes = new ArrayList<>();
        for (int number = from; number < to; number++)
            boxes.add(apart(number));
        return boxes;
    }

    @Test
    void aBoxStaysOneBox() {
        Space space = new Space(List.of(cells(-3, 2, -4, 5, 4, 1), cells(20, 2, 0, 21, 2, 0)));
        assertEquals(Set.of(new Footprint.Box(-3, 2, -4, 5, 4, 1), new Footprint.Box(20, 2, 0, 21, 2, 0)),
                Set.copyOf(space.footprint().boxes()));
        assertEquals(2, space.footprint().boxes().size());
    }

    @Test
    void twoBoxesMeetWhereBothAre() {
        Footprint box = box(0, 0, 0, 4, 4, 4);
        for (Footprint there : List.of(box(4, 0, 0, 9, 4, 4), box(-5, 0, 0, 0, 4, 4), box(0, 4, 0, 4, 9, 4),
                box(0, -5, 0, 4, 0, 4), box(0, 0, 4, 4, 4, 9), box(0, 0, -5, 4, 4, 0), box(2, 2, 2, 2, 2, 2),
                box(-9, -9, -9, 9, 9, 9))) {
            assertTrue(box.meets(there), "Not " + there);
            assertTrue(there.meets(box), "Not " + there);
        }
        for (Footprint elsewhere : List.of(box(5, 0, 0, 9, 4, 4), box(-5, 0, 0, -1, 4, 4), box(0, 5, 0, 4, 9, 4),
                box(0, -5, 0, 4, -1, 4), box(0, 0, 5, 4, 4, 9), box(0, 0, -5, 4, 4, -1), Footprint.NOWHERE)) {
            assertFalse(box.meets(elsewhere), "With " + elsewhere);
            assertFalse(elsewhere.meets(box), "With " + elsewhere);
        }
    }

    @Test
    void itIsExactAsLongAsItIsSmall() {
        List<Footprint.Box> most = apart(0, Footprint.MOST);
        assertEquals(Set.copyOf(most), Set.copyOf(Footprint.around(most).boxes()));
        List<Footprint.Box> more = apart(0, Footprint.MOST + 1);
        Footprint rough = Footprint.around(more);
        assertTrue(rough.boxes().size() <= Footprint.MOST, "Boxes: " + rough.boxes().size());
        // No larger than it has to be
        for (Footprint.Box box : rough.boxes())
            assertTrue(box.west() >= 0 && box.bottom() >= 0 && box.top() <= 1 && box.north() >= 0 && box.south() <= 1,
                    "Too large: " + box);
    }

    /** As wide as the world: it still ends. */
    @Test
    void whatIsSpreadEverywhereIsStillAFewBoxes() {
        Random random = new Random(7);
        List<Footprint.Box> far = random.ints(5_000, -29_999_999, 30_000_000).mapToObj(x -> {
            int z = random.nextInt(-29_999_999, 30_000_000);
            int y = random.nextInt(-64, 320);
            return new Footprint.Box(x, y, z, x, y, z);
        }).toList();
        Footprint footprint = Footprint.around(far);
        assertTrue(footprint.boxes().size() <= Footprint.MOST, "Boxes: " + footprint.boxes().size());
        far.forEach(box -> assertTrue(footprint.meets(new Footprint(List.of(box))), "Left out: " + box));
    }

    @Test
    void aCutBoxIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> Footprint.of(new int[]{1, 2, 3, 4, 5}));
        assertEquals(Footprint.NOWHERE, Footprint.of(new int[0]));
        assertArrayEquals(new int[]{1, 2, 3, 4, 5, 6}, box(1, 2, 3, 4, 5, 6).numbers());
    }

    /** What is small is exactly the columns of the place, from their lowest block to their highest. */
    @Property
    void aSmallPlaceIsExact(@ForAll @Size(max = 40) List<@IntRange(max = 215) Integer> places) {
        Set<Cell> cells = places.stream().map(one -> new Cell(one % 6 - 3, one / 36 - 3, one / 6 % 6 - 3))
                .collect(Collectors.toSet());
        Footprint footprint = new Space(List.of(cells)).footprint();
        for (Cell cell : cells(-4, -4, -4, 4, 4, 4)) {
            List<Cell> column = cells.stream().filter(one -> one.column().equals(cell.column())).toList();
            boolean isThere = column.stream().anyMatch(one -> one.y() <= cell.y())
                    && column.stream().anyMatch(one -> one.y() >= cell.y());
            assertEquals(isThere, holds(footprint, cell), "At " + cell);
        }
        assertEquals(footprint, Footprint.of(footprint.numbers()));
    }

    @Property(tries = 100)
    void nothingIsLeftOutOfALargeOne(
            @ForAll @Size(min = 600, max = 900) List<@IntRange(min = -40_000, max = 40_000) Integer> places) {
        List<Cell> cells = places.stream().map(one -> new Cell(one % 97, one % 13, one % 89)).toList();
        Footprint footprint = new Space(List.of(cells)).footprint();
        assertTrue(footprint.boxes().size() <= Footprint.MOST, "Boxes: " + footprint.boxes().size());
        cells.forEach(cell -> assertTrue(holds(footprint, cell), "Left out: " + cell));
    }
}
