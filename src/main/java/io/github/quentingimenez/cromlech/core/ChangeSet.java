/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.jetbrains.annotations.Nullable;

/**
 * Every block a plan changes. What is shown, checked, applied and undone all comes from the same list: nothing else is
 * ever changed.
 *
 * @param same
 *            where a block took the place of another one just like it: nobody sees it and nothing is written, but each
 *            of them has to be followed, or one which is taken away since would come back from nowhere
 */
public record ChangeSet<B>(Changes<B> changes, Changes<B> same) {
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

    public ChangeSet(Changes<B> changes) {
        this(changes, new Changes<>());
    }

    public ChangeSet(Map<Cell, Change<B>> changes) {
        this(new Changes<>(changes));
    }

    /** Sets apart what looks the same afterwards, and leaves out what nothing happens to. */
    static <B> ChangeSet<B> of(Changes<B> all, Palette<B> palette) {
        LongOpenHashSet left = new LongOpenHashSet();
        all.forEach((cell, change) -> {
            Cell from = change.from();
            if (from != null && !from.equals(cell))
                left.add(Boxes.pack(from.x(), from.y(), from.z()));
        });
        Changes<B> same = new Changes<>();
        all.entrySet().removeIf(entry -> {
            Cell cell = entry.getKey();
            Change<B> change = entry.getValue();
            // The air of a cave is another one, but nobody sees it
            if (palette.isAir(change.before()) && palette.isAir(change.after()))
                return true;
            if (!change.before().equals(change.after()))
                return false;
            boolean isAnother = change.from() != null && !change.from().equals(cell);
            // A chest which covers one like it has moved all the same: what is put in it has to come back from there.
            // So has a repeater: what it is about to do goes along
            if (isAnother && palette.canHold(change.after()))
                return false;
            if (isAnother || left.contains(Boxes.pack(cell.x(), cell.y(), cell.z())))
                same.put(cell, change);
            return true;
        });
        return new ChangeSet<>(all, same);
    }

    public static <B> Kind kind(B before, B after, Palette<B> palette) {
        if (palette.isAir(before))
            return Kind.ADDED;
        return palette.isAir(after) ? Kind.REMOVED : Kind.REPLACED;
    }

    /** How many there are of each kind. */
    public Map<Kind, Integer> count(Palette<B> palette) {
        Map<Kind, Integer> counts = new EnumMap<>(Kind.class);
        for (Kind kind : Kind.values())
            counts.put(kind, 0);
        changes.visit((x, y, z, before, after) -> counts.merge(kind(before, after, palette), 1, Integer::sum));
        return counts;
    }

    /** Once applied: where there is another block by now. A door which was opened is still the same block. */
    public List<Cell> changedSince(Palette<B> palette, Function<Cell, B> world) {
        List<Cell> changed = new ArrayList<>();
        changes.visit((x, y, z, before, after) -> {
            Cell cell = new Cell(x, y, z);
            if (!palette.isSameBlock(after, world.apply(cell)))
                changed.add(cell);
        });
        return changed;
    }

    /** The blocks which hold items and go away without being moved: what they hold is lost. */
    public List<Cell> lost(Palette<B> palette) {
        Set<Cell> lost = new LinkedHashSet<>();
        changes.visit((x, y, z, before, after) -> {
            if (palette.holdsItems(before))
                lost.add(new Cell(x, y, z));
        });
        // Asked last: there are few of them
        if (!lost.isEmpty())
            changes.values().forEach(change -> lost.remove(change.from()));
        return List.copyOf(lost);
    }

    /**
     * The same blocks at the same places. Whether a lamp is on does not matter, nor what a machine pushes meanwhile: it
     * is never twice the same.
     *
     * @param isBack
     *            to go back: what the machine pushed is not told from its place then, but from what it is
     */
    public boolean isLike(ChangeSet<B> other, Palette<B> palette, boolean isBack) {
        CellSet different = new CellSet();
        changes.forEach((cell, change) -> {
            if (!isSame(change, other.changes.get(cell), palette))
                different.add(cell);
        });
        other.changes.visit((x, y, z, before, after) -> {
            if (!changes.contains(x, y, z))
                different.add(x, y, z);
        });
        if (different.isEmpty())
            return true;
        Predicate<Cell> isReached = this.reachOfMachines(palette).or(other.reachOfMachines(palette));
        CellSet moved = new CellSet();
        Stream.of(this, other).flatMap(set -> set.changes.values().stream()).map(Change::from).filter(Objects::nonNull)
                .forEach(moved::add);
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
        changes.visit((x, y, z, before, after) -> all.add(palette.pushed(after)));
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
        changes.visit((x, y, z, before, after) -> {
            if (palette.pushes(before) || palette.pushes(after)) {
                Cell cell = new Cell(x, y, z);
                pushers.computeIfAbsent(box(cell), box -> new ArrayList<>()).add(cell);
            }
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

    /** The way back, once applied. */
    public ChangeSet<B> undone(Palette<B> palette, Function<Cell, B> world) {
        return new WayBack<>(this, palette, world, List.of()).changes();
    }
}
