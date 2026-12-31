/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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

    public int count(Kind kind, Palette<B> palette) {
        return (int) changes.keySet().stream().filter(cell -> this.kind(cell, palette) == kind).count();
    }

    /** Once applied: where there is another block by now. A door which was opened is still the same block. */
    public List<Cell> changedSince(Palette<B> palette, Function<Cell, B> world) {
        return changes.entrySet().stream()
                .filter(entry -> !palette.isSameBlock(entry.getValue().after(), world.apply(entry.getKey())))
                .map(Map.Entry::getKey).toList();
    }

    /** The blocks which hold items and go away without being moved: what they hold is lost. */
    public List<Cell> lost(Palette<B> palette) {
        Set<Cell> moved = new HashSet<>();
        changes.values().forEach(change -> moved.add(change.from()));
        return changes.entrySet().stream()
                .filter(entry -> !moved.contains(entry.getKey()) && palette.holdsItems(entry.getValue().before()))
                .map(Map.Entry::getKey).toList();
    }

    /** The same blocks at the same places. Whether a lamp is on does not matter. */
    public boolean isLike(ChangeSet<B> other, Palette<B> palette) {
        return changes.keySet().equals(other.changes.keySet()) && changes.entrySet().stream().allMatch(entry -> {
            Change<B> change = other.changes.get(entry.getKey());
            return palette.isSameBlock(entry.getValue().before(), change.before())
                    && palette.isSameBlock(entry.getValue().after(), change.after());
        });
    }

    /**
     * The way back, once applied. A chest comes back with what it holds now, or empty when it is gone: otherwise its
     * items would exist twice. What stands in its place and holds something else does not come back: it is lost.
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
            B now = to == null ? null : world.apply(to);
            if (now != null && palette.canTakeFrom(change.before(), now))
                back.put(cell, new Change<>(world.apply(cell), palette.withDataOf(change.before(), now), to));
            else
                back.put(cell, new Change<>(world.apply(cell),
                        to == null ? change.before() : palette.emptied(change.before()), null));
        });
        return new ChangeSet<>(back);
    }
}
