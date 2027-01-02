/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

/**
 * An outline with sides which all follow the blocks. It goes through some points in their order, and turns once between
 * two of them where the side would be askew: three points are enough for an L.
 */
public final class Straight {
    /** One of the two ways to go from a point to the next one: inwards, or outwards around a larger place. */
    private record Way(int side, boolean isOutwards) {
        Way other() {
            return new Way(side, !isOutwards);
        }
    }

    private final List<Column> corners;
    private final boolean isPositive;
    /** The ways which cannot be taken together with another one. */
    private final Map<Way, List<Way>> clashes = new HashMap<>();

    private Straight(List<Column> corners) {
        this.corners = corners;
        this.isPositive = Polygon.twiceArea(corners) > 0;
        for (int side = 0; side < corners.size(); side++)
            for (int other = 0; other < side; other++)
                for (boolean isOutwards : new boolean[]{false, true})
                    for (boolean isOtherOutwards : new boolean[]{false, true})
                        this.compare(new Way(other, isOtherOutwards), new Way(side, isOutwards));
    }

    /** Whether some points, as {@link Polygon#corners} gives them, draw one. Too large is still what they draw. */
    public static boolean isDrawnBy(List<Column> corners) {
        return Polygon.check(corners).map(problem -> problem == Polygon.Problem.TOO_LARGE)
                .orElseGet(() -> around(corners).isPresent());
    }

    /**
     * The corners of one which leaves the largest hollows out, or nothing when the sides of all of them cross.
     *
     * @param corners
     *            those of a polygon without any problem
     */
    public static Optional<List<Column>> around(List<Column> corners) {
        return new Straight(corners).find();
    }

    private Optional<List<Column>> find() {
        List<Integer> sides = IntStream.range(0, corners.size()).boxed()
                .sorted(Comparator.comparingLong(this::hollow).reversed()).toList();
        Optional<List<Column>> found = this.complete(Map.of(), sides);
        // Turned inside out, it is around something else: some side has to go outwards
        for (int side : found.filter(this::isInsideOut).isPresent() ? sides.reversed() : List.<Integer>of()) {
            Map<Way, Boolean> taken = new HashMap<>();
            if (!this.take(taken, new Way(side, true)))
                continue;
            Optional<List<Column>> other = this.complete(taken, sides);
            if (other.isPresent() && !this.isInsideOut(other.get()))
                return other;
        }
        return found.filter(outline -> !this.isInsideOut(outline));
    }

    private boolean isInsideOut(List<Column> outline) {
        return Polygon.twiceArea(outline) > 0 != isPositive;
    }

    /**
     * Takes the way inwards of each side when nothing is against it. What a way asks for is taken with it, so the sides
     * which are left never depend on those before: there is no need to go back and try again.
     */
    private Optional<List<Column>> complete(Map<Way, Boolean> start, List<Integer> sides) {
        Map<Way, Boolean> taken = new HashMap<>(start);
        for (int side : sides) {
            Way inwards = new Way(side, false);
            if (taken.containsKey(inwards))
                continue;
            Map<Way, Boolean> more = new HashMap<>(taken);
            if (!this.take(more, inwards)) {
                more = new HashMap<>(taken);
                if (!this.take(more, inwards.other()))
                    return Optional.empty();
            }
            taken = more;
        }
        List<Column> outline = new ArrayList<>();
        for (int side = 0; side < corners.size(); side++) {
            List<Column> line = this.line(new Way(side, !taken.get(new Way(side, false))));
            outline.addAll(line.subList(0, line.size() - 1));
        }
        return Optional.of(outline);
    }

    /** Takes a way with all those it asks for, or tells that it is not possible. */
    private boolean take(Map<Way, Boolean> taken, Way first) {
        Deque<Way> next = new ArrayDeque<>(List.of(first));
        while (!next.isEmpty()) {
            Way way = next.remove();
            Boolean isTaken = taken.put(way, true);
            if (isTaken != null && !isTaken)
                return false;
            if (isTaken != null)
                continue;
            taken.put(way.other(), false);
            for (Way against : clashes.getOrDefault(way, List.of()))
                next.add(against.other());
        }
        return true;
    }

    private void compare(Way one, Way other) {
        if (!this.isClash(one, other))
            return;
        clashes.computeIfAbsent(one, way -> new ArrayList<>()).add(other);
        clashes.computeIfAbsent(other, way -> new ArrayList<>()).add(one);
    }

    private boolean isClash(Way one, Way other) {
        List<Column> line = this.line(one);
        List<Column> otherLine = this.line(other);
        boolean isBefore = one.side() + 1 == other.side();
        boolean isAfter = (other.side() + 1) % corners.size() == one.side();
        for (int i = 0; i + 1 < line.size(); i++)
            for (int j = 0; j + 1 < otherLine.size(); j++) {
                // They share a corner. Going back from it over the other one would meet something else too
                boolean isShared = isBefore && i + 2 == line.size() && j == 0
                        || isAfter && j + 2 == otherLine.size() && i == 0;
                if (!isShared && Polygon.meet(line.get(i), line.get(i + 1), otherLine.get(j), otherLine.get(j + 1)))
                    return true;
            }
        return false;
    }

    /** How much smaller the place is when a side goes inwards and not outwards: nothing when it is straight. */
    private long hollow(int side) {
        Column from = corners.get(side);
        Column to = Polygon.next(corners, side);
        return Math.abs((to.x() - (long) from.x()) * (to.z() - (long) from.z()));
    }

    private List<Column> line(Way way) {
        Column from = corners.get(way.side());
        Column to = Polygon.next(corners, way.side());
        if (this.hollow(way.side()) == 0)
            return List.of(from, to);
        Column turn = new Column(to.x(), from.z());
        boolean isTurnOutwards = Polygon.side(from, to, turn) > 0 != isPositive;
        return List.of(from, isTurnOutwards == way.isOutwards() ? turn : new Column(from.x(), to.z()), to);
    }
}
