/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

/** A mirror from east to west, then quarter turns clockwise seen from above, both around a pivot, then a shift. */
public record Motion(int turns, boolean isMirrored, Cell shift) {
    public static final Motion NONE = new Motion(0, false, Cell.ZERO);

    public Motion turned(int quarters) {
        return new Motion(Math.floorMod(turns + quarters, 4), isMirrored, shift);
    }

    /** Swaps east and west. */
    public Motion mirroredEastWest() {
        // Turning then looking in a mirror is looking in a mirror then turning the other way
        return new Motion(Math.floorMod(-turns, 4), !isMirrored, shift);
    }

    /** Swaps north and south. */
    public Motion mirroredNorthSouth() {
        return this.mirroredEastWest().turned(2);
    }

    public Motion moved(Cell by) {
        return new Motion(turns, isMirrored, shift.plus(by));
    }

    /** Where something between the blocks goes. The pivot is the middle of a block. */
    public Spot apply(Spot spot, Cell pivot) {
        double middleX = pivot.x() + 0.5;
        double middleZ = pivot.z() + 0.5;
        double x = isMirrored ? middleX - spot.x() : spot.x() - middleX;
        double z = spot.z() - middleZ;
        Spot turned = switch (turns) {
            case 1 -> new Spot(-z, spot.y(), x);
            case 2 -> new Spot(-x, spot.y(), -z);
            case 3 -> new Spot(z, spot.y(), -x);
            default -> new Spot(x, spot.y(), z);
        };
        return new Spot(turned.x() + middleX + shift.x(), turned.y() + shift.y(), turned.z() + middleZ + shift.z());
    }

    public Cell apply(Cell cell, Cell pivot) {
        Cell from = cell.minus(pivot);
        int x = isMirrored ? -from.x() : from.x();
        int z = from.z();
        Cell turned = switch (turns) {
            case 1 -> new Cell(-z, from.y(), x);
            case 2 -> new Cell(-x, from.y(), -z);
            case 3 -> new Cell(z, from.y(), -x);
            default -> new Cell(x, from.y(), z);
        };
        return turned.plus(pivot).plus(shift);
    }
}
