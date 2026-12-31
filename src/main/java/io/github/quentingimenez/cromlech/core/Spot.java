/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

/** A place or a direction, not only between blocks. */
public record Spot(double x, double y, double z) {
    public static Spot of(Cell cell) {
        return new Spot(cell.x(), cell.y(), cell.z());
    }

    public Spot plus(Spot direction, double length) {
        // Not a negative zero, which is another number than zero
        return new Spot(x + direction.x * length + 0.0, y + direction.y * length + 0.0, z + direction.z * length + 0.0);
    }
}
