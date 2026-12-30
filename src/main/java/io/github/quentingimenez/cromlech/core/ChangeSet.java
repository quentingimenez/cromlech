/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;

/**
 * Every block a plan changes. What is shown, checked, applied and undone all comes from the same list: nothing else is
 * ever changed.
 */
public record ChangeSet<B>(Map<Cell, Change<B>> changes) {
    /** From is where the block was, when it moves: it takes along what it holds at the last moment. */
    public record Change<B>(B before, B after, @Nullable Cell from) {
    }

    public enum Kind {
        ADDED,
        REMOVED,
        REPLACED
    }

    public Kind kind(Cell cell, Palette<B> palette) {
        Change<B> change = changes.get(cell);
        if (palette.isAir(change.before()))
            return Kind.ADDED;
        return palette.isAir(change.after()) ? Kind.REMOVED : Kind.REPLACED;
    }

    /**
     * The blocks which are not those the plan was made with. What they hold may change at any time, and is left out.
     */
    public List<Cell> outdated(Palette<B> palette, Function<Cell, B> world) {
        return changes.entrySet().stream().filter(entry -> !palette.emptied(entry.getValue().before())
                .equals(palette.emptied(world.apply(entry.getKey())))).map(Map.Entry::getKey).toList();
    }

    /**
     * The way back, once applied. A chest comes back with what it holds now, or empty when it is gone: otherwise its
     * items would exist twice.
     */
    public ChangeSet<B> undone(Palette<B> palette, Function<Cell, B> world) {
        Map<Cell, Cell> movedTo = new HashMap<>();
        changes.forEach((cell, change) -> {
            if (change.from() != null)
                movedTo.put(change.from(), cell);
        });
        Map<Cell, Change<B>> back = new LinkedHashMap<>();
        changes.forEach((cell, change) -> {
            Cell to = movedTo.get(cell);
            B after = to == null ? change.before() : carry(palette, change.before(), world.apply(to));
            back.put(cell, new Change<>(world.apply(cell), after, to));
        });
        return new ChangeSet<>(back);
    }

    private static <B> B carry(Palette<B> palette, B block, B now) {
        return palette.isSameBlock(block, now) ? palette.withDataOf(block, now) : palette.emptied(block);
    }
}
