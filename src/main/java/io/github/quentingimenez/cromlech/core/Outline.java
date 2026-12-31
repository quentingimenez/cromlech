/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** The edges of a shape, in as few lines as possible. */
public final class Outline {
    private Outline() {
    }

    /** The walls around some columns, from the bottom of a layer to the top of another one. */
    public static List<Segment> of(Set<Column> columns, int bottom, int top) {
        List<Segment> lines = new ArrayList<>();
        Set<Column> turns = new LinkedHashSet<>();
        for (Column column : columns) {
            for (int side = 0; side <= 1; side++) {
                addLine(lines, columns, column, side, true, bottom, top);
                addLine(lines, columns, column, side, false, bottom, top);
                for (int other = 0; other <= 1; other++)
                    if (isTurn(columns, column.plus(side, other)))
                        turns.add(column.plus(side, other));
            }
        }
        for (Column turn : turns)
            lines.add(new Segment(turn.at(bottom), turn.at(top + 1)));
        return lines;
    }

    /** The twelve edges of a box between two corners. */
    public static List<Segment> box(Cell low, Cell high) {
        int[] xs = {low.x(), high.x()};
        int[] ys = {low.y(), high.y()};
        int[] zs = {low.z(), high.z()};
        List<Segment> lines = new ArrayList<>();
        for (int one = 0; one <= 1; one++) {
            for (int other = 0; other <= 1; other++) {
                lines.add(new Segment(new Cell(xs[0], ys[one], zs[other]), new Cell(xs[1], ys[one], zs[other])));
                lines.add(new Segment(new Cell(xs[one], ys[0], zs[other]), new Cell(xs[one], ys[1], zs[other])));
                lines.add(new Segment(new Cell(xs[one], ys[other], zs[0]), new Cell(xs[one], ys[other], zs[1])));
            }
        }
        return lines;
    }

    /** Whether the border turns at the north west corner of a column. */
    private static boolean isTurn(Set<Column> columns, Column corner) {
        boolean northWest = columns.contains(corner.plus(-1, -1));
        boolean northEast = columns.contains(corner.plus(0, -1));
        boolean southWest = columns.contains(corner.plus(-1, 0));
        boolean southEast = columns.contains(corner);
        return northWest != northEast || southWest != southEast
                ? northWest != southWest || northEast != southEast
                : northWest != southWest && northWest == southEast;
    }

    /** The line along one side of a column, drawn by the first column of the line. */
    private static void addLine(List<Segment> lines, Set<Column> columns, Column column, int side, boolean isAlongX,
            int bottom, int top) {
        int dx = isAlongX ? 1 : 0;
        int dz = 1 - dx;
        int out = 2 * side - 1;
        if (!isBorder(columns, column, isAlongX, out) || isBorder(columns, column.plus(-dx, -dz), isAlongX, out))
            return;
        int length = 1;
        while (isBorder(columns, column.plus(dx * length, dz * length), isAlongX, out))
            length++;
        Column from = column.plus(dz * side, dx * side);
        Column to = from.plus(dx * length, dz * length);
        lines.add(new Segment(from.at(bottom), to.at(bottom)));
        lines.add(new Segment(from.at(top + 1), to.at(top + 1)));
    }

    private static boolean isBorder(Set<Column> columns, Column column, boolean isAlongX, int out) {
        return columns.contains(column) && !columns.contains(isAlongX ? column.plus(0, out) : column.plus(out, 0));
    }
}
