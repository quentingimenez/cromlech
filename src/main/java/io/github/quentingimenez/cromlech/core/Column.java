/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

/** Every block above and below a place. */
public record Column(int x, int z) {
    public Cell at(int y) {
        return new Cell(x, y, z);
    }

    /** As for the cells. */
    @Override
    public int hashCode() {
        return x * 0x9E3779B1 + z * 0xC2B2AE3D;
    }

    public Column plus(int dx, int dz) {
        return new Column(x + dx, z + dz);
    }
}
