/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import io.github.quentingimenez.cromlech.core.ChangeSet.Change;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import org.jetbrains.annotations.Nullable;

/**
 * How to go back from a change which was done. A block which was moved is never made again from the history: it only
 * comes back by being taken from where it is now, or it would exist twice. Only what the change itself destroyed comes
 * out of the history, and once: what stands in its place goes in there instead.
 */
public final class WayBack<B> {
    /** A piston pushes twelve blocks at most. */
    private static final int PUSHED_AT_ONCE = 12;

    private final ChangeSet<B> done;
    private final Palette<B> palette;
    private final Function<Cell, B> world;
    /** Where the change put each block. */
    private final Long2LongOpenHashMap movedTo = places();
    /** Where each block which comes back is now. */
    private final Long2LongOpenHashMap found = places();
    private final CellSet taken = new CellSet();
    private final CellSet missing = new CellSet();
    private final ChangeSet<B> changes;

    /**
     * @param rooms
     *            where nothing was: a machine may have pushed something in there since
     */
    public WayBack(ChangeSet<B> done, Palette<B> palette, Function<Cell, B> world, Collection<Cell> rooms) {
        this.done = done;
        this.palette = palette;
        this.world = world;
        this.forEach((cell, change) -> {
            if (change.from() != null)
                movedTo.put(pack(change.from()), pack(cell));
        });
        this.closeRows();
        this.forEach((cell, change) -> {
            Cell to = at(movedTo, cell);
            if (to == null)
                return;
            if (palette.canTakeFrom(change.before(), world.apply(to)))
                this.take(cell, to);
            else
                missing.add(cell);
        });
        if (!missing.isEmpty())
            this.lookAroundMachines(rooms);
        this.changes = this.changesBack(rooms);
    }

    private static Long2LongOpenHashMap places() {
        Long2LongOpenHashMap places = new Long2LongOpenHashMap();
        places.defaultReturnValue(Boxes.NOWHERE);
        return places;
    }

    private static long pack(Cell cell) {
        return Boxes.pack(cell.x(), cell.y(), cell.z());
    }

    /**
     * The first files did not tell where a block took the place of one just like it. Of a row which moved by one, they
     * only know that one left the start and that one came to the end: for them it is the same one.
     */
    private void closeRows() {
        List<Cell> ends = new ArrayList<>();
        this.forEach((cell, change) -> {
            if (change.from() != null && !this.knows(change.from()))
                ends.add(cell);
        });
        if (ends.isEmpty())
            return;
        this.forEach((cell, change) -> {
            if (palette.isAir(change.before()) || at(movedTo, cell) != null)
                return;
            for (int i = 0; i < ends.size(); i++)
                if (palette.isSameBlock(change.before(), done.changes().get(ends.get(i)).after())) {
                    movedTo.put(pack(cell), pack(ends.remove(i)));
                    return;
                }
        });
    }

    private boolean knows(Cell cell) {
        return done.changes().containsKey(cell) || done.same().containsKey(cell);
    }

    private static @Nullable Cell at(Long2LongOpenHashMap places, Cell cell) {
        long place = places.get(pack(cell));
        return place == Boxes.NOWHERE ? null : Boxes.unpack(place);
    }

    private void forEach(BiConsumer<Cell, Change<B>> action) {
        done.changes().forEach(action);
        done.same().forEach(action);
    }

    private void take(Cell back, Cell from) {
        found.put(pack(back), pack(from));
        taken.add(from);
    }

    public ChangeSet<B> changes() {
        return changes;
    }

    /** Where the blocks which do not come back were put: they are not there any more. */
    public List<Cell> missing() {
        List<Cell> places = new ArrayList<>();
        for (Cell cell : missing)
            places.add(at(movedTo, cell));
        return places;
    }

    // --- Machines

    /** A piston goes on working where the building is: what it pushed meanwhile is a little further. */
    private void lookAroundMachines(Collection<Cell> rooms) {
        int[] pushers = {0};
        done.changes().visit((x, y, z, before, after) -> {
            if (palette.pushes(after))
                pushers[0]++;
        });
        if (pushers[0] == 0)
            return;
        Predicate<Cell> isReached = done.reachOfMachines(palette);
        CellSet others = new CellSet();
        Consumer<Cell> look = cell -> {
            if (!taken.contains(cell) && isReached.test(cell) && !palette.isAir(world.apply(cell)))
                others.add(cell);
        };
        this.forEach((cell, change) -> {
            // Where the building was, somebody may have built
            if (at(movedTo, cell) == null || !palette.isAir(change.after()))
                look.accept(cell);
        });
        rooms.forEach(look);
        // More than they can push was taken away by somebody: to look for it all would take long
        int most = PUSHED_AT_ONCE * pushers[0];
        List<Cell> wanted = new ArrayList<>();
        for (Cell cell : missing) {
            if (wanted.size() == most)
                break;
            if (isReached.test(at(movedTo, cell)))
                wanted.add(cell);
        }
        List<Cell> left = new ArrayList<>(others);
        for (Cell cell : wanted)
            this.lookFor(cell, left);
        this.putHeadsBack();
    }

    private void lookFor(Cell cell, List<Cell> others) {
        B block = this.before(cell);
        Cell to = at(movedTo, cell);
        int closest = -1;
        for (int i = 0; i < others.size(); i++)
            if ((closest < 0 || distance(to, others.get(i)) < distance(to, others.get(closest)))
                    && palette.canTakeFrom(block, world.apply(others.get(i))))
                closest = i;
        if (closest < 0)
            return;
        this.take(cell, others.remove(closest));
        missing.remove(cell);
    }

    private static int distance(Cell one, Cell other) {
        return Math.abs(one.x() - other.x()) + Math.abs(one.y() - other.y()) + Math.abs(one.z() - other.z());
    }

    /** The head of a piston is no block of its own: the piston makes it, and cannot pull back without it. */
    private void putHeadsBack() {
        missing.removeIf(cell -> {
            Cell rest = palette.rest(this.before(cell));
            return rest != null && found.containsKey(pack(cell.plus(rest)));
        });
    }

    private B before(Cell cell) {
        Change<B> change = done.changes().get(cell);
        return (change == null ? done.same().get(cell) : change).before();
    }

    // --- All of it

    private ChangeSet<B> changesBack(Collection<Cell> rooms) {
        Changes<B> back = new Changes<>();
        this.forEach((cell, change) -> {
            B there = world.apply(cell);
            Cell from = at(found, cell);
            if (from != null)
                back.put(cell.x(), cell.y(), cell.z(), there, palette.withDataOf(change.before(), world.apply(from)),
                        from);
            else if (!missing.contains(cell))
                back.put(cell.x(), cell.y(), cell.z(), there, change.before(), null);
            // Nothing comes there: what somebody put there since is not in the way
            else if (taken.contains(cell) || this.isOurs(change.after(), there))
                back.put(cell.x(), cell.y(), cell.z(), there, palette.air(), null);
        });
        // Only what was found in the rooms leaves them
        for (Cell cell : rooms)
            if (taken.contains(cell) && !back.containsKey(cell))
                back.put(cell.x(), cell.y(), cell.z(), world.apply(cell), palette.air(), null);
        return ChangeSet.of(back, palette);
    }

    /** What the change made, as the ground which fills the hole. */
    private boolean isOurs(B after, B there) {
        return !palette.isAir(after) && palette.isSameBlock(after, there);
    }
}
