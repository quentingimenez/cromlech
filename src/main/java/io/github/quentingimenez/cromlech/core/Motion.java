/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import java.util.IntSummaryStatistics;
import java.util.Set;

/** A mirror from east to west, then quarter turns clockwise seen from above, both around the middle, then a shift. */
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

    /** The middle of a building, in half blocks: with an even side, it is between two blocks. */
    public static Cell pivot(Set<Column> columns) {
        IntSummaryStatistics x = columns.stream().mapToInt(Column::x).summaryStatistics();
        IntSummaryStatistics z = columns.stream().mapToInt(Column::z).summaryStatistics();
        return new Cell(x.getMin() + x.getMax(), 0, z.getMin() + z.getMax());
    }

    /**
     * Where the middle goes. With an even side and an odd one, a building on its side cannot have the same middle: it
     * goes half a block away, and comes back with the next turn.
     */
    private Cell middle(Cell pivot) {
        boolean isBetween = turns % 2 != 0 && (pivot.x() + pivot.z()) % 2 != 0;
        return isBetween ? new Cell(pivot.x() ^ 1, 0, pivot.z() ^ 1) : pivot;
    }

    /** Where something between the blocks goes. The pivot is in half blocks. */
    public Spot apply(Spot spot, Cell pivot) {
        // The middle of the block 0 is half a block further than its corner
        double fromX = spot.x() - (pivot.x() + 1) / 2.0;
        double z = spot.z() - (pivot.z() + 1) / 2.0;
        double x = isMirrored ? -fromX : fromX;
        Spot turned = switch (turns) {
            case 1 -> new Spot(-z, spot.y(), x);
            case 2 -> new Spot(-x, spot.y(), -z);
            case 3 -> new Spot(z, spot.y(), -x);
            default -> new Spot(x, spot.y(), z);
        };
        Cell middle = this.middle(pivot);
        return new Spot(turned.x() + (middle.x() + 1) / 2.0 + shift.x(), turned.y() + shift.y(),
                turned.z() + (middle.z() + 1) / 2.0 + shift.z());
    }

    /** Where a block goes. The pivot is in half blocks. */
    public Cell apply(Cell cell, Cell pivot) {
        int fromX = 2 * cell.x() - pivot.x();
        int z = 2 * cell.z() - pivot.z();
        int x = isMirrored ? -fromX : fromX;
        Column turned = switch (turns) {
            case 1 -> new Column(-z, x);
            case 2 -> new Column(-x, -z);
            case 3 -> new Column(z, -x);
            default -> new Column(x, z);
        };
        Cell middle = this.middle(pivot);
        return new Cell((turned.x() + middle.x()) / 2, cell.y(), (turned.z() + middle.z()) / 2).plus(shift);
    }
}
