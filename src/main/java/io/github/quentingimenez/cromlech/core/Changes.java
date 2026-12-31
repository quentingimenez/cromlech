/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import io.github.quentingimenez.cromlech.core.ChangeSet.Change;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import org.jetbrains.annotations.Nullable;

/**
 * Many changes, in about sixteen bytes each: what they give is made when it is asked for. Those of a box come together,
 * the boxes in the order they came. Several threads may read it once it does not change any more.
 */
public class Changes<B> extends AbstractMap<Cell, Change<B>> {
    /** What gets everything without an object for each block. */
    @FunctionalInterface
    public interface Visitor<B> {
        void visit(int x, int y, int z, B before, B after);
    }

    private static final class Box {
        private final long key;
        private final @Nullable Object[] before = new Object[Boxes.SIZE];
        private final Object[] after = new Object[Boxes.SIZE];
        /** Nothing for those which only go away. */
        private long @Nullable [] from = null;
        private int count = 0;

        private Box(long key) {
            this.key = key;
        }

        private int next(int from) {
            int at = from;
            while (at < Boxes.SIZE && before[at] == null)
                at++;
            return at;
        }

        @SuppressWarnings("unchecked")
        private <B> Change<B> get(int number) {
            Cell source = from == null || from[number] == Boxes.NOWHERE ? null : Boxes.unpack(from[number]);
            return new Change<>((B) before[number], (B) after[number], source);
        }
    }

    private final Long2ObjectLinkedOpenHashMap<Box> boxes = new Long2ObjectLinkedOpenHashMap<>();
    /** One place is often asked for right after its neighbour. */
    private @Nullable Box last = null;
    private int size = 0;

    public Changes() {
    }

    public Changes(Map<Cell, Change<B>> changes) {
        changes.forEach(this::put);
    }

    private @Nullable Box box(int x, int y, int z) {
        long key = Boxes.key(x, y, z);
        Box known = last;
        if (known != null && known.key == key)
            return known;
        Box box = boxes.get(key);
        if (box != null)
            last = box;
        return box;
    }

    public boolean contains(int x, int y, int z) {
        if (!Boxes.isInWorld(x, y, z))
            return false;
        Box box = this.box(x, y, z);
        return box != null && box.before[Boxes.number(x, y, z)] != null;
    }

    /** What will be there, or nothing when it does not change. */
    @SuppressWarnings("unchecked")
    public @Nullable B after(int x, int y, int z) {
        return this.contains(x, y, z) ? (B) this.box(x, y, z).after[Boxes.number(x, y, z)] : null;
    }

    public @Nullable Change<B> get(int x, int y, int z) {
        return this.contains(x, y, z) ? this.box(x, y, z).get(Boxes.number(x, y, z)) : null;
    }

    public void put(int x, int y, int z, B before, B after, @Nullable Cell from) {
        Boxes.check(x, y, z);
        long source = from == null ? Boxes.NOWHERE : Boxes.pack(from.x(), from.y(), from.z());
        Box box = this.box(x, y, z);
        if (box == null) {
            box = new Box(Boxes.key(x, y, z));
            boxes.put(box.key, box);
            last = box;
        }
        int number = Boxes.number(x, y, z);
        if (box.before[number] == null) {
            box.count++;
            size++;
        }
        box.before[number] = before;
        box.after[number] = after;
        if (box.from == null && from != null) {
            box.from = new long[Boxes.SIZE];
            Arrays.fill(box.from, Boxes.NOWHERE);
        }
        if (box.from != null)
            box.from[number] = source;
    }

    /** Whether nothing is left in the box. */
    private boolean takeOut(Box box, int number) {
        box.before[number] = null;
        box.after[number] = null;
        size--;
        if (--box.count > 0)
            return false;
        last = null;
        return true;
    }

    @SuppressWarnings("unchecked")
    public void visit(Visitor<B> visitor) {
        for (Box box : boxes.values())
            for (int number = box.next(0); number < Boxes.SIZE; number = box.next(number + 1))
                visitor.visit(Boxes.x(box.key, number), Boxes.y(box.key, number), Boxes.z(box.key, number),
                        (B) box.before[number], (B) box.after[number]);
    }

    /** One place of each box: enough to know which sections are touched. */
    public void visitBoxes(CellSet.Visitor visitor) {
        for (long key : boxes.keySet())
            visitor.visit(Boxes.x(key, 0), Boxes.y(key, 0), Boxes.z(key, 0));
    }

    // --- As any other map

    @Override
    public boolean containsKey(Object cell) {
        return cell instanceof Cell(int x, int y, int z) && this.contains(x, y, z);
    }

    @Override
    public @Nullable Change<B> get(Object cell) {
        return cell instanceof Cell(int x, int y, int z) ? this.get(x, y, z) : null;
    }

    @Override
    public @Nullable Change<B> put(Cell cell, Change<B> change) {
        Change<B> old = this.get(cell);
        this.put(cell.x(), cell.y(), cell.z(), change.before(), change.after(), change.from());
        return old;
    }

    @Override
    public @Nullable Change<B> remove(Object cell) {
        Change<B> old = this.get(cell);
        if (old != null) {
            Cell place = (Cell) cell;
            Box box = this.box(place.x(), place.y(), place.z());
            if (this.takeOut(box, Boxes.number(place.x(), place.y(), place.z())))
                boxes.remove(box.key);
        }
        return old;
    }

    @Override
    public int size() {
        return size;
    }

    @Override
    public void forEach(BiConsumer<? super Cell, ? super Change<B>> action) {
        for (Box box : boxes.values())
            for (int number = box.next(0); number < Boxes.SIZE; number = box.next(number + 1))
                action.accept(Boxes.cell(box.key, number), box.get(number));
    }

    @Override
    public Set<Cell> keySet() {
        return new AbstractSet<>() {
            @Override
            public boolean contains(Object cell) {
                return Changes.this.containsKey(cell);
            }

            @Override
            public Iterator<Cell> iterator() {
                return Changes.this.iterator((box, number) -> Boxes.cell(box.key, number));
            }

            @Override
            public int size() {
                return size;
            }
        };
    }

    @Override
    public Set<Entry<Cell, Change<B>>> entrySet() {
        return new AbstractSet<>() {
            @Override
            public Iterator<Entry<Cell, Change<B>>> iterator() {
                return Changes.this.iterator((box, number) -> Map.entry(Boxes.cell(box.key, number), box.get(number)));
            }

            @Override
            public int size() {
                return size;
            }
        };
    }

    private <T> Iterator<T> iterator(BiFunction<Box, Integer, T> give) {
        Iterator<Box> all = boxes.values().iterator();
        return new Iterator<>() {
            private @Nullable Box box = null;
            private int number = Boxes.SIZE;

            @Override
            public boolean hasNext() {
                // A box is never empty
                return all.hasNext() || box != null && box.next(number + 1) < Boxes.SIZE;
            }

            @Override
            public T next() {
                int next = box == null ? Boxes.SIZE : box.next(number + 1);
                if (next == Boxes.SIZE) {
                    if (!all.hasNext())
                        throw new NoSuchElementException();
                    box = all.next();
                    next = box.next(0);
                }
                number = next;
                return give.apply(box, number);
            }

            @Override
            public void remove() {
                if (box == null || box.before[number] == null)
                    throw new IllegalStateException();
                if (Changes.this.takeOut(box, number)) {
                    all.remove();
                    box = null;
                }
            }
        };
    }
}
