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

    /** Places next to each other are told apart: the usual way gives thousands of them the same number. */
    @Override
    public int hashCode() {
        return (x * 0x9E3779B1 + y) * 0x85EBCA77 + z * 0xC2B2AE3D;
    }

    public Column column() {
        return new Column(x, z);
    }
}
