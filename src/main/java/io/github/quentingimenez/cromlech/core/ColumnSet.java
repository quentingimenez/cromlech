/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import java.util.AbstractSet;
import java.util.Collection;
import java.util.Iterator;

/** Many columns, kept as the blocks of one layer. */
public final class ColumnSet extends AbstractSet<Column> {
    private final CellSet cells = new CellSet();

    public ColumnSet() {
    }

    public ColumnSet(Collection<Column> columns) {
        this.addAll(columns);
    }

    @Override
    public boolean contains(Object column) {
        return column instanceof Column(int x, int z) && cells.contains(x, 0, z);
    }

    public boolean add(int x, int z) {
        return cells.add(x, 0, z);
    }

    @Override
    public boolean add(Column column) {
        return this.add(column.x(), column.z());
    }

    @Override
    public boolean remove(Object column) {
        return column instanceof Column(int x, int z) && cells.remove(x, 0, z);
    }

    @Override
    public int size() {
        return cells.size();
    }

    @Override
    public Iterator<Column> iterator() {
        Iterator<Cell> all = cells.iterator();
        return new Iterator<>() {
            @Override
            public boolean hasNext() {
                return all.hasNext();
            }

            @Override
            public Column next() {
                return all.next().column();
            }

            @Override
            public void remove() {
                all.remove();
            }
        };
    }
}
