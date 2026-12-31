/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import io.github.quentingimenez.cromlech.core.ChangeSet.Change;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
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
        CellSet taken = withoutOpenAir(selected, cell -> palette.isAir(world.apply(cell)));
        Changes<B> changes = new Changes<>();
        if (!isCopy)
            for (Cell cell : taken)
                changes.put(cell.x(), cell.y(), cell.z(), world.apply(cell), palette.air(), null);
        for (Cell cell : taken) {
            Cell target = motion.apply(cell, pivot);
            B block = palette.turned(world.apply(cell), motion);
            // A copy right on the first one is the first one
            boolean isAnother = isCopy && !target.equals(cell);
            changes.put(target.x(), target.y(), target.z(), world.apply(target),
                    isAnother ? palette.emptied(block) : block, isAnother || palette.isAir(block) ? null : cell);
        }
        if (soil != null && !motion.equals(Motion.NONE)) {
            Landscape<B> land = new Landscape<>(soil, world, changes);
            if (!isCopy) {
                CellSet arrivals = new CellSet();
                taken.forEach(cell -> arrivals.add(motion.apply(cell, pivot)));
                land.mend(selected, taken, arrivals);
            }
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
    private static CellSet withoutOpenAir(Set<Cell> selected, Predicate<Cell> isAir) {
        CellSet taken = new CellSet();
        // The world is read once for each block: this is what takes long
        CellSet closed = new CellSet();
        for (Cell cell : selected)
            (isAir.test(cell) ? closed : taken).add(cell);
        List<Cell> open = new ArrayList<>();
        for (Cell cell : closed)
            if (isOpen(cell, taken, closed, isAir))
                open.add(cell);
        open.forEach(closed::remove);
        while (!open.isEmpty()) {
            Cell cell = open.removeLast();
            for (Cell side : SIDES)
                if (closed.remove(cell.x() + side.x(), cell.y() + side.y(), cell.z() + side.z()))
                    open.add(cell.plus(side));
        }
        taken.addAll(closed);
        return taken;
    }

    /** Whether there is air next to it which is not chosen. */
    private static boolean isOpen(Cell cell, CellSet blocks, CellSet air, Predicate<Cell> isAir) {
        for (Cell side : SIDES) {
            int x = cell.x() + side.x();
            int y = cell.y() + side.y();
            int z = cell.z() + side.z();
            if (!blocks.contains(x, y, z) && !air.contains(x, y, z) && isAir.test(new Cell(x, y, z)))
                return true;
        }
        return false;
    }
}
