/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/** The place some blocks take, with the rooms between them: whoever is there is in the way. */
public final class Space {
    private record Layers(int bottom, int top) {
        Layers and(Layers other) {
            return new Layers(Math.min(bottom, other.bottom), Math.max(top, other.top));
        }
    }

    private final Map<Column, Layers> columns = new HashMap<>();

    public Space(Collection<Cell> cells) {
        for (Cell cell : cells)
            columns.merge(cell.column(), new Layers(cell.y(), cell.y()), Layers::and);
    }

    /** Whether something is inside, or stands right on top. */
    public boolean holds(Spot least, Spot most) {
        for (int x = floor(least.x()); x < most.x(); x++) {
            for (int z = floor(least.z()); z < most.z(); z++) {
                Layers layers = columns.get(new Column(x, z));
                if (layers != null && most.y() > layers.bottom && least.y() <= layers.top + 1)
                    return true;
            }
        }
        return false;
    }

    private static int floor(double number) {
        return (int) Math.floor(number);
    }
}
