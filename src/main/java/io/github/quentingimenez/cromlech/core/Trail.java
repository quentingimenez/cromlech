/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * Where a block was, from one change to the next. It only tells what the changes did: somebody may have taken the block
 * away since, so this never proves that it is still there.
 *
 * @param places
 *            in order, each with the change which put the block there. What was undone is not told, unless the block
 *            went on meanwhile
 * @param by
 *            the change after which nothing more is known, when it is not there any more
 */
public record Trail(List<Stop> places, Start start, End end, int by) {
    /**
     * @param number
     *            of the change, or 0 where the block was before any of them
     */
    public record Stop(Cell place, int number) {
    }

    public enum Start {
        /** It was there before the first change. */
        FIRST,
        /** The change made it: a copy, or the ground in a hole. */
        MADE,
        /** Somebody put it there between two changes. */
        PUT,
        /** The history does not go back so far. */
        UNKNOWN
    }

    public enum End {
        /** No change touched it since. */
        THERE,
        /** A change put something else there, or took a copy back. To undo it brings the block back. */
        TAKEN_AWAY,
        /** It was not there any more when a change went on with this place. */
        MISSING,
        /** What came next cannot be read. */
        UNKNOWN
    }

    /**
     * One time a change was applied, undone or done again.
     *
     * @param number
     *            of the change: the same each time
     * @param step
     *            one more each time, whatever the change: when one is not there, something is not known any more
     * @param isFirst
     *            whether it was applied then
     * @param place
     *            where it is at most, or nothing when only its hops tell
     * @param hops
     *            only asked for when it matters, as it takes long to read. Nothing when it cannot be read
     */
    public record Event(int number, int step, boolean isFirst, @Nullable Footprint place,
            Supplier<@Nullable Hops> hops) {
    }

    /** A block on its way: where it is, and where it was. */
    private record Node(Cell place, int number, @Nullable Node before) {
        /** The same change which brought it there takes it back: as if it never went. */
        Node to(Cell next, int number) {
            return this.number == number && before != null && before.place.equals(next)
                    ? before
                    : new Node(next, number, this);
        }
    }

    /** Where some blocks go, from one event to the next. */
    private static final class Walk {
        private final Long2ObjectMap<Node> there = new Long2ObjectOpenHashMap<>();
        /** What each change keeps in the history. */
        private final Map<Integer, Long2ObjectMap<Node>> kept = new HashMap<>();
        private final List<Node> missing = new ArrayList<>();
        private int missingSince = 0;
        private @Nullable Footprint around = null;

        private void add(Node node) {
            there.put(Hops.pack(node.place), node);
        }

        /**
         * Whether what comes next is not known.
         *
         * @param isAfterAll
         *            whether the blocks are where they are since the event before the first one
         */
        private boolean follow(List<Event> events, int first, boolean isAfterAll) {
            for (int i = first; i < events.size() && !(there.isEmpty() && kept.isEmpty()); i++) {
                Event event = events.get(i);
                if (i > (isAfterAll ? 0 : first) && event.step() != events.get(i - 1).step() + 1)
                    return true;
                if (!kept.containsKey(event.number()) && !this.isNear(event.place()))
                    continue;
                Hops hops = event.hops().get();
                if (hops == null)
                    return true;
                this.pass(event.number(), hops);
            }
            return false;
        }

        private void pass(int number, Hops hops) {
            List<Node> arrived = new ArrayList<>();
            Long2ObjectMap<Node> before = kept.getOrDefault(number, new Long2ObjectOpenHashMap<>());
            take(before, hops.come(), arrived);
            List<Node> gone = new ArrayList<>();
            take(there, hops.gone(), gone);
            Hops back = hops.opposite();
            for (ObjectIterator<Long2ObjectMap.Entry<Node>> all = there.long2ObjectEntrySet().iterator(); all
                    .hasNext();) {
                Long2ObjectMap.Entry<Node> one = all.next();
                long to = hops.moves().get(one.getLongKey());
                if (to != Boxes.NOWHERE)
                    arrived.add(one.getValue().to(Boxes.unpack(to), number));
                else if (back.moves().containsKey(one.getLongKey()) || hops.come().contains(one.getLongKey())) {
                    // Nothing was told to go away from there
                    missing.add(one.getValue());
                    missingSince = number;
                } else
                    continue;
                all.remove();
            }
            gone.forEach(node -> before.put(Hops.pack(node.place), node));
            if (before.isEmpty())
                kept.remove(number);
            else
                kept.put(number, before);
            if (!arrived.isEmpty())
                around = null;
            arrived.forEach(this::add);
        }

        private static void take(Long2ObjectMap<Node> nodes, LongSet places, List<Node> taken) {
            nodes.long2ObjectEntrySet().removeIf(one -> places.contains(one.getLongKey()) && taken.add(one.getValue()));
        }

        /** Most of the changes are elsewhere: they are not read. */
        private boolean isNear(@Nullable Footprint place) {
            if (place == null)
                return true;
            if (around == null)
                around = new Space(List.of(there.values().stream().map(Node::place).toList())).footprint();
            return place.meets(around);
        }

        private List<Node> all() {
            List<Node> all = new ArrayList<>(there.values());
            kept.values().forEach(nodes -> all.addAll(nodes.values()));
            all.addAll(missing);
            return all;
        }
    }

    /** Where a block was before any event which is known: what comes next starts from there. */
    private record Origin(Cell place, int next, Start start) {
    }

    /**
     * The block which was the last one at this place, as far as the changes tell: where it was before, and where it
     * went.
     *
     * @param events
     *            in order, those of every dimension
     */
    public static Trail of(Cell place, List<Event> events) {
        Origin origin = origin(place, events);
        Walk walk = new Walk();
        int number = origin.start == Start.MADE ? events.get(origin.next - 1).number() : 0;
        walk.add(new Node(origin.place, number, null));
        boolean isUnknown = walk.follow(events, origin.next, origin.start != Start.UNKNOWN);
        List<Stop> places = new ArrayList<>();
        for (Node node = walk.all().getFirst(); node != null; node = node.before)
            places.addFirst(new Stop(node.place, node.number));
        End end = isUnknown
                ? End.UNKNOWN
                : !walk.kept.isEmpty() ? End.TAKEN_AWAY : walk.missing.isEmpty() ? End.THERE : End.MISSING;
        int by = switch (end) {
            case TAKEN_AWAY -> walk.kept.keySet().iterator().next();
            case MISSING -> walk.missingSince;
            default -> 0;
        };
        return new Trail(List.copyOf(places), origin.start, end, by);
    }

    private static Origin origin(Cell last, List<Event> events) {
        Cell cell = last;
        // The last one which was there may have left already, and what is not known may tell nothing about it
        boolean isThere = false;
        int i = events.size() - 1;
        for (; i >= 0; i--) {
            Event event = events.get(i);
            if (isThere && events.get(i + 1).step() != event.step() + 1)
                return new Origin(cell, i + 1, Start.UNKNOWN);
            if (event.place() != null && !event.place().meets(at(cell)))
                continue;
            Hops hops = event.hops().get();
            if (hops == null) {
                if (isThere)
                    return new Origin(cell, i + 1, Start.UNKNOWN);
                continue;
            }
            long place = Hops.pack(cell);
            long from = hops.opposite().moves().get(place);
            if (from != Boxes.NOWHERE)
                cell = Boxes.unpack(from);
            else if (hops.come().contains(place)) {
                if (event.isFirst())
                    return new Origin(cell, i + 1, Start.MADE);
                int before = before(events, i);
                if (before < 0)
                    return new Origin(cell, i + 1, Start.UNKNOWN);
                Hops kept = events.get(before).hops().get();
                if (kept == null)
                    return new Origin(cell, i + 1, Start.UNKNOWN);
                // The head of a piston is made again
                if (!kept.gone().contains(place))
                    return new Origin(cell, i + 1, Start.MADE);
                i = before;
            } else if (hops.moves().containsKey(place) || hops.gone().contains(place)) {
                if (isThere)
                    return new Origin(cell, i + 1, Start.PUT);
            } else
                continue;
            isThere = true;
        }
        return new Origin(cell, 0, events.isEmpty() || events.getFirst().step() == 1 ? Start.FIRST : Start.UNKNOWN);
    }

    private static Footprint at(Cell cell) {
        return new Footprint(List.of(new Footprint.Box(cell.x(), cell.y(), cell.z(), cell.x(), cell.y(), cell.z())));
    }

    /** The last time the same change did something, or less than zero when it is not known. */
    private static int before(List<Event> events, int last) {
        for (int i = last - 1; i >= 0 && events.get(i).step() == events.get(i + 1).step() - 1; i--)
            if (events.get(i).number() == events.get(last).number())
                return i;
        return -1;
    }

    /**
     * How many of these blocks another change took away since, for each one of those which did it last.
     *
     * @param places
     *            where they were
     * @param events
     *            in order, those which came after
     */
    public static Map<Integer, Integer> movedOn(Collection<Cell> places, int step, List<Event> events) {
        Walk walk = new Walk();
        places.forEach(place -> walk.add(new Node(place, 0, null)));
        int first = 0;
        while (first < events.size() && events.get(first).step() <= step)
            first++;
        walk.follow(events, first, true);
        Map<Integer, Integer> counts = new TreeMap<>();
        for (Node node : walk.all())
            if (node.before != null)
                counts.merge(node.number, 1, Integer::sum);
        return counts;
    }
}
