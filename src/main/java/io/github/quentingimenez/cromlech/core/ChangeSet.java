/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.jetbrains.annotations.Nullable;

/**
 * Every block a plan changes. What is shown, checked, applied and undone all comes from the same list: nothing else is
 * ever changed.
 */
public record ChangeSet<B>(Map<Cell, Change<B>> changes) {
    /** A piston pushes twelve blocks at most. */
    private static final int REACH = 12;
    /** Boxes of sixteen blocks. */
    private static final int BOX = 4;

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

    /**
     * The same blocks at the same places. Whether a lamp is on does not matter, nor what a machine pushes meanwhile: it
     * is never twice the same.
     *
     * @param isBack
     *            to go back: what the machine pushed is not told from its place then, but from what it is
     */
    public boolean isLike(ChangeSet<B> other, Palette<B> palette, boolean isBack) {
        Set<Cell> different = new HashSet<>(changes.keySet());
        different.addAll(other.changes.keySet());
        different.removeIf(cell -> isSame(changes.get(cell), other.changes.get(cell), palette));
        if (different.isEmpty())
            return true;
        Predicate<Cell> isReached = this.reachOfMachines(palette).or(other.reachOfMachines(palette));
        Set<Cell> moved = new HashSet<>();
        Stream.of(this, other).flatMap(set -> set.changes.values().stream())
                .forEach(change -> moved.add(change.from()));
        List<B> known = isBack ? this.pushed(palette) : List.of();
        return different.stream().allMatch(cell -> {
            if (!isReached.test(cell))
                return false;
            B before = this.before(cell, palette);
            B now = other.before(cell, palette);
            if (isBack)
                return knows(known, before, palette) && knows(known, now, palette);
            // Where the building arrives, another block was put by somebody
            return moved.contains(cell) || palette.isSameBlock(before, now);
        });
    }

    private static <B> boolean isSame(@Nullable Change<B> one, @Nullable Change<B> other, Palette<B> palette) {
        return one != null && other != null && palette.isSameBlock(one.before(), other.before())
                && palette.isSameBlock(one.after(), other.after());
    }

    private B before(Cell cell, Palette<B> palette) {
        Change<B> change = changes.get(cell);
        return change == null ? palette.air() : change.before();
    }

    /** One block of each kind which comes there: asked for each place, all of them would stop the server. */
    private List<B> pushed(Palette<B> palette) {
        Set<B> all = new HashSet<>();
        changes.values().forEach(change -> all.add(palette.pushed(change.after())));
        List<B> kinds = new ArrayList<>();
        for (B block : all)
            if (kinds.stream().noneMatch(kind -> palette.isSameBlock(kind, block)))
                kinds.add(block);
        return kinds;
    }

    private static <B> boolean knows(List<B> known, B block, Palette<B> palette) {
        return palette.isAir(block) || palette.pushes(block)
                || known.stream().anyMatch(kind -> palette.isSameBlock(kind, block));
    }

    /** Where a machine of this building may push a block, or take one away. */
    public Predicate<Cell> reachOfMachines(Palette<B> palette) {
        // By boxes a little larger than the reach: only those around a place matter
        Map<Cell, List<Cell>> pushers = new HashMap<>();
        changes.forEach((cell, change) -> {
            if (palette.pushes(change.before()) || palette.pushes(change.after()))
                pushers.computeIfAbsent(box(cell), box -> new ArrayList<>()).add(cell);
        });
        return cell -> isNear(cell, pushers);
    }

    private static boolean isNear(Cell cell, Map<Cell, List<Cell>> pushers) {
        Cell middle = box(cell);
        for (int x = -1; x <= 1; x++)
            for (int y = -1; y <= 1; y++)
                for (int z = -1; z <= 1; z++)
                    if (pushers.getOrDefault(middle.plus(new Cell(x, y, z)), List.of()).stream()
                            .anyMatch(pusher -> isReached(cell, pusher)))
                        return true;
        return false;
    }

    private static boolean isReached(Cell cell, Cell pusher) {
        return Math.abs(pusher.x() - cell.x()) <= REACH && Math.abs(pusher.y() - cell.y()) <= REACH
                && Math.abs(pusher.z() - cell.z()) <= REACH;
    }

    private static Cell box(Cell cell) {
        return new Cell(cell.x() >> BOX, cell.y() >> BOX, cell.z() >> BOX);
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
