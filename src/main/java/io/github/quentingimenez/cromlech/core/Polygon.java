/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.ToIntFunction;

/** Any number of corners on the ground, joined in the order they are given. */
public final class Polygon {
    /** The most columns to look at: a kilometre by a kilometre. */
    public static final long LARGEST_AREA = 1_000_000;

    /** Why corners do not make a polygon. */
    public enum Problem {
        TOO_FEW,
        REPEATED,
        TOO_LARGE,
        FLAT,
        CROSSED
    }

    private Polygon() {
    }

    public static Optional<Problem> check(List<Column> corners) {
        if (corners.size() < 3)
            return Optional.of(Problem.TOO_FEW);
        if (new HashSet<>(corners).size() < corners.size())
            return Optional.of(Problem.REPEATED);
        if (length(corners, Column::x) * length(corners, Column::z) > LARGEST_AREA)
            return Optional.of(Problem.TOO_LARGE);
        if (corners.stream().allMatch(corner -> side(corners.get(0), corners.get(1), corner) == 0))
            return Optional.of(Problem.FLAT);
        return isCrossed(corners) ? Optional.of(Problem.CROSSED) : Optional.empty();
    }

    /** Every column the polygon touches, when it is drawn between the middles of its corners. */
    public static Set<Column> columns(List<Column> corners) {
        Optional<Problem> problem = check(corners);
        if (problem.isPresent())
            throw new IllegalArgumentException(problem.get().toString());

        Set<Column> columns = new HashSet<>();
        for (int x = min(corners, Column::x); x <= max(corners, Column::x); x++)
            for (int z = min(corners, Column::z); z <= max(corners, Column::z); z++) {
                Column column = new Column(x, z);
                if (hasMiddle(corners, column) || isOnBorder(corners, column))
                    columns.add(column);
            }
        return columns;
    }

    private static int min(List<Column> corners, ToIntFunction<Column> axis) {
        return corners.stream().mapToInt(axis).min().orElseThrow();
    }

    private static int max(List<Column> corners, ToIntFunction<Column> axis) {
        return corners.stream().mapToInt(axis).max().orElseThrow();
    }

    private static long length(List<Column> corners, ToIntFunction<Column> axis) {
        return max(corners, axis) - (long) min(corners, axis) + 1;
    }

    private static Column next(List<Column> corners, int i) {
        return corners.get((i + 1) % corners.size());
    }

    /** Positive on one side of the line from a to b, negative on the other one. */
    private static long side(Column a, Column b, Column point) {
        return cross(a, b, 2L * point.x(), 2L * point.z());
    }

    // The point is given in half blocks, to look at the corners of a block without any rounding
    private static long cross(Column a, Column b, long x, long z) {
        return (b.x() - (long) a.x()) * (z - 2L * a.z()) - (b.z() - (long) a.z()) * (x - 2L * a.x());
    }

    private static boolean isCrossed(List<Column> corners) {
        int count = corners.size();
        for (int i = 0; i < count; i++) {
            Column a = corners.get(i);
            Column b = next(corners, i);
            // The next side starts where this one stops: it only has to go elsewhere
            Column after = next(corners, i + 1);
            if (side(a, b, after) == 0 && isBackwards(a, b, after))
                return true;
            for (int j = i + 2; j < count; j++)
                if ((j + 1) % count != i && meet(a, b, corners.get(j), next(corners, j)))
                    return true;
        }
        return false;
    }

    private static boolean isBackwards(Column a, Column b, Column after) {
        return (b.x() - (long) a.x()) * (after.x() - (long) b.x())
                + (b.z() - (long) a.z()) * (after.z() - (long) b.z()) < 0;
    }

    private static boolean meet(Column a, Column b, Column c, Column d) {
        return Long.signum(side(a, b, c)) * Long.signum(side(a, b, d)) <= 0
                && Long.signum(side(c, d, a)) * Long.signum(side(c, d, b)) <= 0 && overlap(a.x(), b.x(), c.x(), d.x())
                && overlap(a.z(), b.z(), c.z(), d.z());
    }

    private static boolean overlap(int a, int b, int c, int d) {
        return Math.max(Math.min(a, b), Math.min(c, d)) <= Math.min(Math.max(a, b), Math.max(c, d));
    }

    // Counts the sides met on the way to the east
    private static boolean hasMiddle(List<Column> corners, Column column) {
        boolean isInside = false;
        for (int i = 0; i < corners.size(); i++) {
            Column a = corners.get(i);
            Column b = next(corners, i);
            if (a.z() > column.z() != b.z() > column.z() && side(a, b, column) > 0 == b.z() > a.z())
                isInside = !isInside;
        }
        return isInside;
    }

    private static boolean isOnBorder(List<Column> corners, Column column) {
        for (int i = 0; i < corners.size(); i++)
            if (goesThrough(corners.get(i), next(corners, i), column))
                return true;
        return false;
    }

    /** Whether a side enters the square of a column: following its edge is not enough. */
    private static boolean goesThrough(Column a, Column b, Column column) {
        if (!overlap(a.x(), b.x(), column.x(), column.x()) || !overlap(a.z(), b.z(), column.z(), column.z()))
            return false;
        boolean hasLeft = false;
        boolean hasRight = false;
        for (int dx = -1; dx <= 1; dx += 2)
            for (int dz = -1; dz <= 1; dz += 2) {
                long side = cross(a, b, 2L * column.x() + dx, 2L * column.z() + dz);
                hasLeft |= side > 0;
                hasRight |= side < 0;
            }
        return hasLeft && hasRight;
    }
}
