/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import org.junit.jupiter.api.Test;

class RunsTest {
    @Test
    void blocksOneAboveTheOtherAreToldTogether() {
        Runs runs = Runs.of(List.of(new Cell(1, 7, 2), new Cell(1, 5, 2), new Cell(1, 6, 2), new Cell(1, 9, 2),
                new Cell(1, 10, 3)));
        assertEquals(List.of(1, 2, 5, 7, 1, 2, 9, 9, 1, 3, 10, 10), runs.numbers());
    }

    @Test
    void aCutRunIsLeftOut() {
        List<Cell> cells = new ArrayList<>();
        new Runs(List.of(1, 2, 5, 5, 8, 8, 8)).forEach(cells::add);
        assertEquals(List.of(new Cell(1, 5, 2)), cells);
    }

    @Property
    void whatIsReadIsWhatWasWritten(@ForAll("places") Set<Cell> places) {
        List<Cell> cells = new ArrayList<>();
        Runs.of(places).forEach(cells::add);
        assertEquals(places.size(), cells.size());
        assertEquals(places, new HashSet<>(cells));
    }

    @Provide
    Arbitrary<Set<Cell>> places() {
        Arbitrary<Integer> number = Arbitraries.integers().between(-3, 3);
        return Combinators.combine(number, number, number).as(Cell::new).set().ofMaxSize(80);
    }
}
