/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

/** The place of a block. */
public record Cell(int x, int y, int z) {
    public static final Cell ZERO = new Cell(0, 0, 0);

    public Cell plus(Cell other) {
        return new Cell(x + other.x, y + other.y, z + other.z);
    }

    public Cell minus(Cell other) {
        return new Cell(x - other.x, y - other.y, z - other.z);
    }

    public Column column() {
        return new Column(x, z);
    }
}
