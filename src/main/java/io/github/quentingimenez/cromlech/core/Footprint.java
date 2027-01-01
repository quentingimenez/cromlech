/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.BinaryOperator;
import java.util.stream.IntStream;

/**
 * Roughly where a change is, in a few boxes: the history keeps one for each change, and a place of a million columns
 * would fill the memory. Never smaller than the place itself.
 */
public record Footprint(List<Footprint.Box> boxes) {
    public static final Footprint NOWHERE = new Footprint(List.of());
    static final int MOST = 512;
    private static final int NUMBERS = 6;
    private static final Comparator<Box> BY_LAYERS = Comparator.comparingInt(Box::bottom).thenComparingInt(Box::top);
    private static final Comparator<Box> ALONG_Z = BY_LAYERS.thenComparingInt(Box::west).thenComparingInt(Box::east)
            .thenComparingInt(Box::north);
    private static final Comparator<Box> ALONG_X = BY_LAYERS.thenComparingInt(Box::north).thenComparingInt(Box::south)
            .thenComparingInt(Box::west);

    /** Both ends are inside. */
    public record Box(int west, int bottom, int north, int east, int top, int south) {
        private boolean meets(Box other) {
            return west <= other.east && other.west <= east && bottom <= other.top && other.bottom <= top
                    && north <= other.south && other.north <= south;
        }

        private boolean isAsHigh(Box other) {
            return bottom == other.bottom && top == other.top;
        }

        private Box and(Box other) {
            return new Box(west, bottom, north, Math.max(east, other.east), top, Math.max(south, other.south));
        }

        private Box around(Box other) {
            return new Box(Math.min(west, other.west), Math.min(bottom, other.bottom), Math.min(north, other.north),
                    Math.max(east, other.east), Math.max(top, other.top), Math.max(south, other.south));
        }

        /** As large as the cubes of this size it is in. */
        private Box rounded(int bits) {
            int rest = (1 << bits) - 1;
            return new Box(west & ~rest, bottom & ~rest, north & ~rest, east | rest, top | rest, south | rest);
        }
    }

    public Footprint {
        boxes = List.copyOf(boxes);
    }

    /** From what {@link #numbers} gave. */
    public static Footprint of(int[] numbers) {
        if (numbers.length % NUMBERS != 0)
            throw new IllegalArgumentException("A box is cut");
        return new Footprint(IntStream.range(0, numbers.length / NUMBERS).map(box -> box * NUMBERS)
                .mapToObj(at -> new Box(numbers[at], numbers[at + 1], numbers[at + 2], numbers[at + 3], numbers[at + 4],
                        numbers[at + 5]))
                .toList());
    }

    /** Exact when a few boxes are enough, as for a selection made with two corners. */
    static Footprint around(List<Box> places) {
        List<Box> boxes = merged(places);
        for (int bits = 1; boxes.size() > MOST; bits++) {
            int size = bits;
            boxes = merged(boxes.stream().map(box -> box.rounded(size)).toList());
        }
        return new Footprint(boxes);
    }

    private static List<Box> merged(List<Box> boxes) {
        List<Box> rows = merged(boxes, ALONG_Z, (one, next) -> one.west == next.west && one.east == next.east
                && one.isAsHigh(next) && next.north <= one.south + 1 ? one.and(next) : null);
        return merged(rows, ALONG_X, (one, next) -> one.north == next.north && one.south == next.south
                && one.isAsHigh(next) && next.west <= one.east + 1 ? one.and(next) : null);
    }

    /**
     * @param merge
     *            gives nothing when they stay apart
     */
    private static List<Box> merged(List<Box> boxes, Comparator<Box> order, BinaryOperator<Box> merge) {
        List<Box> sorted = new ArrayList<>(boxes);
        sorted.sort(order);
        List<Box> merged = new ArrayList<>();
        for (Box box : sorted) {
            Box both = merged.isEmpty() ? null : merge.apply(merged.getLast(), box);
            if (both == null)
                merged.add(box);
            else
                merged.set(merged.size() - 1, both);
        }
        return merged;
    }

    /** All of it, to write it down. */
    public int[] numbers() {
        return boxes.stream()
                .flatMapToInt(box -> IntStream.of(box.west, box.bottom, box.north, box.east, box.top, box.south))
                .toArray();
    }

    /** Whether some place may be in both of them. */
    public boolean meets(Footprint other) {
        if (boxes.isEmpty() || other.boxes.isEmpty())
            return false;
        // Most of them are far from each other
        Box all = other.boxes.stream().reduce(Box::around).orElseThrow();
        for (Box box : boxes)
            if (box.meets(all))
                for (Box there : other.boxes)
                    if (box.meets(there))
                        return true;
        return false;
    }
}
