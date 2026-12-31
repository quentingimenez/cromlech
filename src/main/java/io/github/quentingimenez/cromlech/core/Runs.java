/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/**
 * Many places in few numbers, to write them down: those one above the other are told together.
 *
 * @param numbers
 *            for each run: its column, its first layer and its last one
 */
public record Runs(List<Integer> numbers) {
    private static final int NUMBERS = 4;
    private static final Comparator<Cell> ORDER = Comparator.comparingInt(Cell::x).thenComparingInt(Cell::z)
            .thenComparingInt(Cell::y);

    public Runs {
        numbers = List.copyOf(numbers);
    }

    public static Runs of(Collection<Cell> cells) {
        List<Integer> numbers = new ArrayList<>();
        Cell last = null;
        for (Cell cell : cells.stream().sorted(ORDER).toList()) {
            if (last != null && last.column().equals(cell.column()) && last.y() + 1 == cell.y())
                numbers.set(numbers.size() - 1, cell.y());
            else
                numbers.addAll(List.of(cell.x(), cell.z(), cell.y(), cell.y()));
            last = cell;
        }
        return new Runs(numbers);
    }

    public void forEach(Consumer<Cell> action) {
        for (int at = 0; at + NUMBERS <= numbers.size(); at += NUMBERS)
            for (int y = numbers.get(at + 2); y <= numbers.get(at + 3); y++)
                action.accept(new Cell(numbers.get(at), y, numbers.get(at + 1)));
    }
}
