/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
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

    /**
     * The corners some points make, seen from above. One over another one is no other corner. When the sides would
     * cross, they are put in order around their place if there is a single way to do it: without one inside.
     */
    public static List<Column> corners(List<Column> points) {
        List<Column> corners = points.stream().distinct().toList();
        if (!check(corners).equals(Optional.of(Problem.CROSSED)))
            return corners;
        List<Column> around = around(corners);
        if (around.size() < corners.size())
            return corners;
        // From the first one towards the earliest of its two neighbours: the same once the points are turned
        Collections.rotate(around, -around.indexOf(corners.getFirst()));
        if (corners.indexOf(around.get(1)) > corners.indexOf(around.getLast()))
            Collections.reverse(around.subList(1, around.size()));
        return around;
    }

    /** The ones with none further out, in order. They must not be all on one line. */
    private static List<Column> around(List<Column> corners) {
        List<Column> sorted = corners.stream().sorted(Comparator.comparingInt(Column::x).thenComparingInt(Column::z))
                .toList();
        List<Column> around = new ArrayList<>(border(sorted));
        around.addAll(border(sorted.reversed()));
        return around;
    }

    /** One side of the way around, without its end: the other side starts there. */
    private static List<Column> border(List<Column> sorted) {
        List<Column> border = new ArrayList<>();
        for (Column corner : sorted) {
            while (border.size() >= 2 && side(border.get(border.size() - 2), border.getLast(), corner) < 0)
                border.removeLast();
            border.add(corner);
        }
        border.removeLast();
        return border;
    }

    /** Every column the polygon touches, when it is drawn between the middles of its corners. */
    public static Set<Column> columns(List<Column> corners) {
        return columns(corners, Integer.MAX_VALUE);
    }

    /** The same, up to the first ones over a number: there is no use in finding a million of them to refuse them. */
    public static Set<Column> columns(List<Column> corners, int most) {
        Optional<Problem> problem = check(corners);
        if (problem.isPresent())
            throw new IllegalArgumentException(problem.get().toString());

        ColumnSet columns = new ColumnSet();
        int south = max(corners, Column::z);
        for (int z = min(corners, Column::z); z <= south && columns.size() <= most; z++) {
            addMiddles(columns, corners, z);
            for (int i = 0; i < corners.size(); i++)
                addSide(columns, corners.get(i), next(corners, i), z);
        }
        return columns;
    }

    /** How large it is, without going through its columns. There are at least as many. */
    public static long area(List<Column> corners) {
        return Math.abs(twiceArea(corners)) / 2;
    }

    /** Positive when what is inside is on the positive side of each line. */
    static long twiceArea(List<Column> corners) {
        long twice = 0;
        for (int i = 0; i < corners.size(); i++)
            twice += side(corners.getFirst(), corners.get(i), next(corners, i));
        return twice;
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

    static Column next(List<Column> corners, int i) {
        return corners.get((i + 1) % corners.size());
    }

    /** Positive on one side of the line from a to b, negative on the other one. */
    static long side(Column a, Column b, Column point) {
        return (b.x() - (long) a.x()) * (point.z() - (long) a.z())
                - (b.z() - (long) a.z()) * (point.x() - (long) a.x());
    }

    private static boolean isCrossed(List<Column> corners) {
        int count = corners.size();
        for (int i = 0; i < count; i++) {
            Column a = corners.get(i);
            Column b = next(corners, i);
            // The next side starts where this one stops: it only has to go elsewhere
            Column after = next(corners, i + 1);
            if (isBackwards(a, b, after))
                return true;
            for (int j = i + 2; j < count; j++)
                if ((j + 1) % count != i && meet(a, b, corners.get(j), next(corners, j)))
                    return true;
        }
        return false;
    }

    private static boolean isBackwards(Column a, Column b, Column after) {
        return side(a, b, after) == 0 && (b.x() - (long) a.x()) * (after.x() - (long) b.x())
                + (b.z() - (long) a.z()) * (after.z() - (long) b.z()) < 0;
    }

    static boolean meet(Column a, Column b, Column c, Column d) {
        return Long.signum(side(a, b, c)) * Long.signum(side(a, b, d)) <= 0
                && Long.signum(side(c, d, a)) * Long.signum(side(c, d, b)) <= 0 && overlap(a.x(), b.x(), c.x(), d.x())
                && overlap(a.z(), b.z(), c.z(), d.z());
    }

    private static boolean overlap(int a, int b, int c, int d) {
        return Math.max(Math.min(a, b), Math.min(c, d)) <= Math.min(Math.max(a, b), Math.max(c, d));
    }

    /** Those of a row which have their middle inside: between the first side which is met and the next one. */
    private static void addMiddles(ColumnSet columns, List<Column> corners, int z) {
        List<Integer> sides = new ArrayList<>();
        for (int i = 0; i < corners.size(); i++) {
            Column a = corners.get(i);
            Column b = next(corners, i);
            if (a.z() > z != b.z() > z)
                sides.add(
                        a.x() + (int) Math.ceilDiv((b.x() - (long) a.x()) * (z - (long) a.z()), b.z() - (long) a.z()));
        }
        Collections.sort(sides);
        for (int i = 0; i < sides.size(); i += 2)
            addRow(columns, sides.get(i), sides.get(i + 1) - 1, z);
    }

    /** Those of a row which a side enters: following their edge is not enough. */
    private static void addSide(ColumnSet columns, Column a, Column b, int z) {
        if (a.z() > b.z()) {
            addSide(columns, b, a, z);
            return;
        }
        if (z < a.z() || z > b.z())
            return;
        int west = Math.min(a.x(), b.x());
        int east = Math.max(a.x(), b.x());
        if (a.z() == b.z()) {
            addRow(columns, west, east, z);
            return;
        }
        // Where the side comes in the row and where it goes out, in half blocks to look at the edges without rounding
        long width = b.x() - (long) a.x();
        long depth = b.z() - (long) a.z();
        long in = width * (2 * (z - (long) a.z()) - 1);
        long out = width * (2 * (z - (long) a.z()) + 1);
        long first = a.x() + Math.floorDiv(Math.min(in, out) - depth, 2 * depth) + 1;
        long last = a.x() + Math.ceilDiv(Math.max(in, out) + depth, 2 * depth) - 1;
        addRow(columns, (int) Math.max(west, first), (int) Math.min(east, last), z);
    }

    private static void addRow(ColumnSet columns, int west, int east, int z) {
        for (int x = west; x <= east; x++)
            columns.add(x, z);
    }
}
