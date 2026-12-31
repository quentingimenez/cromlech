/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import io.github.quentingimenez.cromlech.core.ChangeSet.Change;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.jetbrains.annotations.Nullable;

/** Turns a selection and a motion into the blocks to change. */
public final class Planner {
    private static final List<Cell> SIDES = List.of(new Cell(1, 0, 0), new Cell(-1, 0, 0), new Cell(0, 1, 0),
            new Cell(0, -1, 0), new Cell(0, 0, 1), new Cell(0, 0, -1));

    private Planner() {
    }

    /**
     * @param soil
     *            to mend the ground too, or nothing to leave it as it is
     */
    public static <B> ChangeSet<B> plan(Set<Cell> selected, Cell pivot, Motion motion, boolean isCopy,
            Palette<B> palette, Function<Cell, B> world, @Nullable Soil<B> soil) {
        Set<Cell> taken = withoutOpenAir(selected, cell -> palette.isAir(world.apply(cell)));
        Map<Cell, Change<B>> changes = new LinkedHashMap<>();
        if (!isCopy)
            for (Cell cell : taken)
                changes.put(cell, new Change<>(world.apply(cell), palette.air(), null));
        for (Cell cell : taken) {
            Cell target = motion.apply(cell, pivot);
            B block = palette.turned(world.apply(cell), motion);
            // A copy right on the first one is the first one
            boolean isAnother = isCopy && !target.equals(cell);
            changes.put(target,
                    isAnother
                            ? new Change<>(world.apply(target), palette.emptied(block), null)
                            : new Change<>(world.apply(target), block, palette.isAir(block) ? null : cell));
        }
        if (soil != null && !motion.equals(Motion.NONE)) {
            Landscape<B> land = new Landscape<>(soil, world, changes);
            if (!isCopy)
                land.mend(selected, taken,
                        taken.stream().map(cell -> motion.apply(cell, pivot)).collect(Collectors.toSet()));
            land.holdUp(taken, cell -> motion.apply(cell, pivot));
        }
        changes.entrySet().removeIf(entry -> {
            Change<B> change = entry.getValue();
            // The air of a cave is another one, but nobody sees it
            if (palette.isAir(change.before()) && palette.isAir(change.after()))
                return true;
            // A chest which covers one like it has moved all the same: what is put in it has to come back from there.
            // So has a repeater: what it is about to do goes along
            boolean isAnotherChest = change.from() != null && !change.from().equals(entry.getKey())
                    && palette.canHold(change.after());
            return change.before().equals(change.after()) && !isAnotherChest;
        });
        return new ChangeSet<>(changes);
    }

    /** The blocks and the air of the closed rooms. The air around a building would dig the place where it arrives. */
    private static Set<Cell> withoutOpenAir(Set<Cell> selected, Predicate<Cell> isAir) {
        Set<Cell> closed = new HashSet<>(selected);
        List<Cell> open = new ArrayList<>();
        for (Cell cell : selected)
            if (isAir.test(cell)
                    && SIDES.stream().map(cell::plus).anyMatch(side -> !selected.contains(side) && isAir.test(side)))
                open.add(cell);
        open.forEach(closed::remove);
        while (!open.isEmpty()) {
            Cell cell = open.removeLast();
            for (Cell side : SIDES)
                if (isAir.test(cell.plus(side)) && closed.remove(cell.plus(side)))
                    open.add(cell.plus(side));
        }
        return closed;
    }
}
