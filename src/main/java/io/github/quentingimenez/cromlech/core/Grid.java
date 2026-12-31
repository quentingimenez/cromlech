/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntPredicate;
import java.util.stream.IntStream;

/** Numbered columns which know those next to them: a large hole asks for them millions of times. */
final class Grid {
    static final int NOTHING = -1;
    /** The four sides, then the corners. */
    private static final int[][] NEAR = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
    private static final int SIDES = 4;

    private final List<Column> columns;
    private final int inside;
    private final int[][] near;

    /**
     * @param chosen
     *            they have the first numbers
     * @param around
     *            how many columns more on each side
     */
    Grid(Collection<Column> chosen, int around) {
        columns = new ArrayList<>(chosen);
        inside = columns.size();
        Map<Column, Integer> places = new HashMap<>();
        for (Column column : columns)
            places.put(column, places.size());
        int at = 0;
        for (int ring = 0; ring < around; ring++)
            for (int end = columns.size(); at < end; at++)
                for (int[] by : NEAR) {
                    Column next = columns.get(at).plus(by[0], by[1]);
                    if (places.putIfAbsent(next, columns.size()) == null)
                        columns.add(next);
                }
        near = new int[columns.size()][NEAR.length];
        for (int number = 0; number < near.length; number++)
            for (int side = 0; side < NEAR.length; side++)
                near[number][side] = places.getOrDefault(columns.get(number).plus(NEAR[side][0], NEAR[side][1]),
                        NOTHING);
    }

    /** How many were chosen: the other ones are around. */
    int inside() {
        return inside;
    }

    int size() {
        return columns.size();
    }

    Column column(int number) {
        return columns.get(number);
    }

    /** The numbers of the eight next to it, or {@link #NOTHING}: east, west, south, north, then the corners. */
    int[] near(int number) {
        return near[number];
    }

    /** Those which touch each other, together. */
    List<List<Column>> pieces() {
        List<List<Column>> pieces = new ArrayList<>();
        boolean[] isDone = new boolean[columns.size()];
        for (int first = 0; first < isDone.length; first++) {
            if (isDone[first])
                continue;
            List<Column> piece = new ArrayList<>();
            List<Integer> open = new ArrayList<>(List.of(first));
            isDone[first] = true;
            while (!open.isEmpty()) {
                int number = open.removeLast();
                piece.add(columns.get(number));
                for (int next : near[number])
                    if (next != NOTHING && !isDone[next]) {
                        isDone[next] = true;
                        open.add(next);
                    }
            }
            pieces.add(piece);
        }
        return pieces;
    }

    /** For each column, the number of the nearest one which is known. */
    int[] nearest(IntPredicate isKnown) {
        int[] nearest = new int[columns.size()];
        int[] reached = new int[columns.size()];
        int count = 0;
        for (int number = 0; number < nearest.length; number++) {
            nearest[number] = isKnown.test(number) ? number : NOTHING;
            if (nearest[number] != NOTHING)
                reached[count++] = number;
        }
        for (int at = 0; at < count; at++)
            for (int next : near[reached[at]])
                if (next != NOTHING && nearest[next] == NOTHING) {
                    nearest[next] = nearest[reached[at]];
                    reached[count++] = next;
                }
        return nearest;
    }

    /** Goes from one height to the other without a step. Those which are known stay as they are. */
    void smooth(double[] heights, IntPredicate isKnown, int times) {
        int[] free = IntStream.range(0, heights.length).filter(isKnown.negate()).toArray();
        double[] after = new double[free.length];
        for (int time = 0; time < times; time++) {
            for (int at = 0; at < free.length; at++) {
                double sum = 0;
                int count = 0;
                for (int side = 0; side < SIDES; side++) {
                    int next = near[free[at]][side];
                    if (next != NOTHING) {
                        sum += heights[next];
                        count++;
                    }
                }
                after[at] = count == 0 ? heights[free[at]] : sum / count;
            }
            for (int at = 0; at < free.length; at++)
                heights[free[at]] = after[at];
        }
    }
}
