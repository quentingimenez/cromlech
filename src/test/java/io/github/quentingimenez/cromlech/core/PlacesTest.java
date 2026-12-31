/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Places next to each other are told apart at once: otherwise a large selection takes seconds. */
class PlacesTest {
    private static final int SIZE = 60;

    @Test
    void columnsAreToldApart() {
        Set<Integer> known = new HashSet<>();
        for (int x = 0; x < SIZE; x++)
            for (int z = 0; z < SIZE; z++)
                known.add(new Column(x, z).hashCode());
        assertTrue(known.size() > SIZE * SIZE * 0.99, known.size() + " of " + SIZE * SIZE);
    }

    @Test
    void theWayBetweenTwoCellsLeadsThere() {
        assertEquals(new Cell(3, -7, 11), new Cell(5, -2, 4).minus(new Cell(2, 5, -7)));
    }

    @Test
    void aSpotIsNeverAtANegativeZero() {
        assertEquals(new Spot(0, 0, 0), new Spot(-0.0, -0.0, -0.0).plus(new Spot(0, 0, 0), -1));
    }

    @Test
    void cellsAreToldApart() {
        Set<Integer> known = new HashSet<>();
        for (int x = 0; x < SIZE; x++)
            for (int y = 0; y < SIZE; y++)
                for (int z = 0; z < SIZE; z++)
                    known.add(new Cell(x, y, z).hashCode());
        assertTrue(known.size() > SIZE * SIZE * SIZE * 0.99, known.size() + " of " + SIZE * SIZE * SIZE);
    }
}
