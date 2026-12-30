/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Set;
import org.junit.jupiter.api.Test;

class LayersTest {
    private static int top(int from, int highest, Integer... filled) {
        return Layers.top(from, highest, Set.of(filled)::contains);
    }

    @Test
    void theHeightStopsAtTheFirstEmptyLayer() {
        assertEquals(68, top(64, 100, 64, 65, 66, 67, 68, 70));
    }

    @Test
    void theChosenHeightIsKept() {
        assertEquals(64, top(64, 100));
        assertEquals(64, top(64, 100, 66));
    }

    @Test
    void itStopsAtTheTopOfTheWorld() {
        assertEquals(66, top(64, 66, 64, 65, 66, 67));
    }
}
