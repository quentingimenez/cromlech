/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import java.util.AbstractSet;
import java.util.Collection;
import java.util.Iterator;
import java.util.NoSuchElementException;
import org.jetbrains.annotations.Nullable;

/** Many blocks, in one bit each. Those of a box come together, the boxes in the order they came. */
public final class CellSet extends AbstractSet<Cell> {
    /** What only gets the numbers, without an object for each block. */
    @FunctionalInterface
    public interface Visitor {
        void visit(int x, int y, int z);
    }

    private static final class Box {
        private final long key;
        private final long[] cells = new long[Boxes.SIZE / Long.SIZE];
        private int count = 0;

        private Box(long key) {
            this.key = key;
        }

        private boolean has(int number) {
            return (cells[number / Long.SIZE] & 1L << number) != 0;
        }

        /** The first one from there on, or the size when there is none. */
        private int next(int from) {
            for (int at = from; at < Boxes.SIZE; at = (at / Long.SIZE + 1) * Long.SIZE) {
                long left = cells[at / Long.SIZE] >>> at;
                if (left != 0)
                    return at + Long.numberOfTrailingZeros(left);
            }
            return Boxes.SIZE;
        }
    }

    private final Long2ObjectLinkedOpenHashMap<Box> boxes = new Long2ObjectLinkedOpenHashMap<>();
    /** One place is often asked for right after its neighbour. */
    private @Nullable Box last = null;
    private int size = 0;

    public CellSet() {
    }

    public CellSet(Collection<Cell> cells) {
        this.addAll(cells);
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
        return box != null && box.has(Boxes.number(x, y, z));
    }

    public boolean add(int x, int y, int z) {
        Boxes.check(x, y, z);
        Box box = this.box(x, y, z);
        if (box == null) {
            box = new Box(Boxes.key(x, y, z));
            boxes.put(box.key, box);
            last = box;
        }
        int number = Boxes.number(x, y, z);
        if (box.has(number))
            return false;
        box.cells[number / Long.SIZE] |= 1L << number;
        box.count++;
        size++;
        return true;
    }

    public boolean remove(int x, int y, int z) {
        if (!this.contains(x, y, z))
            return false;
        Box box = this.box(x, y, z);
        if (this.takeOut(box, Boxes.number(x, y, z)))
            boxes.remove(box.key);
        return true;
    }

    /** Whether nothing is left in the box. */
    private boolean takeOut(Box box, int number) {
        box.cells[number / Long.SIZE] &= ~(1L << number);
        size--;
        if (--box.count > 0)
            return false;
        last = null;
        return true;
    }

    public void visit(Visitor visitor) {
        for (Box box : boxes.values())
            for (int number = box.next(0); number < Boxes.SIZE; number = box.next(number + 1))
                visitor.visit(Boxes.x(box.key, number), Boxes.y(box.key, number), Boxes.z(box.key, number));
    }

    // --- As any other set

    @Override
    public boolean contains(Object cell) {
        return cell instanceof Cell(int x, int y, int z) && this.contains(x, y, z);
    }

    @Override
    public boolean add(Cell cell) {
        return this.add(cell.x(), cell.y(), cell.z());
    }

    @Override
    public boolean remove(Object cell) {
        return cell instanceof Cell(int x, int y, int z) && this.remove(x, y, z);
    }

    @Override
    public int size() {
        return size;
    }

    @Override
    public Iterator<Cell> iterator() {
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
            public Cell next() {
                int next = box == null ? Boxes.SIZE : box.next(number + 1);
                if (next == Boxes.SIZE) {
                    if (!all.hasNext())
                        throw new NoSuchElementException();
                    box = all.next();
                    next = box.next(0);
                }
                number = next;
                return Boxes.cell(box.key, number);
            }

            @Override
            public void remove() {
                if (box == null || !box.has(number))
                    throw new IllegalStateException();
                if (CellSet.this.takeOut(box, number)) {
                    all.remove();
                    box = null;
                }
            }
        };
    }
}
