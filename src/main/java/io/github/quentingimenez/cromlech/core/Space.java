/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Some places with all that is between their blocks: whoever is in one of them is in the way. */
public final class Space {
    private static final int NUMBERS = 4;

    private record Layers(int bottom, int top) {
        Layers and(Layers other) {
            return new Layers(Math.min(bottom, other.bottom), Math.max(top, other.top));
        }
    }

    /** In the order they came: what is read is what was written. */
    private final Map<Column, List<Layers>> columns = new LinkedHashMap<>();
    private @Nullable Footprint footprint = null;

    /** Each place on its own: between two of them, one above the other, nobody is in the way. */
    public Space(List<? extends Collection<Cell>> places) {
        for (Collection<Cell> place : places) {
            Map<Column, Layers> layers = new LinkedHashMap<>();
            for (Cell cell : place)
                layers.merge(cell.column(), new Layers(cell.y(), cell.y()), Layers::and);
            layers.forEach(this::add);
        }
    }

    /** From what {@link #numbers} gave. */
    public Space(int[] numbers) {
        if (numbers.length % NUMBERS != 0)
            throw new IllegalArgumentException("A column is cut");
        for (int at = 0; at < numbers.length; at += NUMBERS)
            this.add(new Column(numbers[at], numbers[at + 1]), new Layers(numbers[at + 2], numbers[at + 3]));
    }

    private void add(Column column, Layers layers) {
        columns.computeIfAbsent(column, any -> new ArrayList<>()).add(layers);
    }

    /** All of it, to write it down. */
    public int[] numbers() {
        List<Integer> numbers = new ArrayList<>();
        columns.forEach((column, all) -> all
                .forEach(layers -> numbers.addAll(List.of(column.x(), column.z(), layers.bottom, layers.top))));
        return numbers.stream().mapToInt(number -> number).toArray();
    }

    /** Whether something is inside, or stands right on top. */
    public boolean holds(Spot least, Spot most) {
        for (int x = floor(least.x()); x < most.x(); x++)
            for (int z = floor(least.z()); z < most.z(); z++)
                for (Layers layers : columns.getOrDefault(new Column(x, z), List.of()))
                    if (most.y() > layers.bottom && least.y() <= layers.top + 1)
                        return true;
        return false;
    }

    /** Worked out the first time: a large one takes a while. */
    public Footprint footprint() {
        if (footprint == null) {
            List<Footprint.Box> boxes = new ArrayList<>();
            columns.forEach((column, all) -> all.forEach(layers -> boxes.add(
                    new Footprint.Box(column.x(), layers.bottom, column.z(), column.x(), layers.top, column.z()))));
            footprint = Footprint.around(boxes);
        }
        return footprint;
    }

    private static int floor(double number) {
        return (int) Math.floor(number);
    }
}
