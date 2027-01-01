/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * What one change did to the blocks, whatever they are. The places are numbers, as there may be a million of them.
 *
 * @param moves
 *            from where to where
 * @param gone
 *            whose block went away: something else came there, or a copy was undone. The history keeps it
 * @param come
 *            whose block came from nowhere: a copy, the ground which fills a hole, or what the history kept
 */
public record Hops(Long2LongMap moves, LongSet gone, LongSet come) {
    private static final Hops NONE = new Hops(places(0), new LongOpenHashSet(), new LongOpenHashSet());
    private static final int NUMBERS = 2;

    /** From the blocks of a change, one after the other. */
    public static final class Builder {
        private final Long2LongOpenHashMap moves = places(0);
        private final LongOpenHashSet gone = new LongOpenHashSet();
        private final LongOpenHashSet come = new LongOpenHashSet();

        /**
         * @param from
         *            where the block which arrives comes from, or nothing
         */
        public void add(Cell cell, boolean wasThere, boolean isThere, @Nullable Cell from) {
            // It only turned
            if (cell.equals(from))
                return;
            long place = pack(cell);
            if (wasThere)
                gone.add(place);
            if (from != null)
                moves.put(pack(from), place);
            else if (isThere)
                come.add(place);
        }

        public Hops build() {
            gone.removeAll(moves.keySet());
            return new Hops(moves, gone, come);
        }
    }

    /**
     * To go back does the opposite, but for what was missing by then, and for what somebody put there. Only this is
     * written down for each older step of a change.
     *
     * @param less
     *            what the opposite of the next step tells and did not happen
     * @param more
     *            what happened and the opposite of the next step does not tell
     */
    public record Difference(Hops less, Hops more) {
        public static final Difference NONE = new Difference(Hops.NONE, Hops.NONE);

        /** What tells one step from the next one of the same change. */
        public static Difference between(Hops step, Hops next) {
            Hops back = next.opposite();
            return new Difference(back.without(step), step.without(back));
        }

        /** The step before this one. */
        public Hops before(Hops next) {
            Hops back = next.opposite();
            if (less.isNothing() && more.isNothing())
                return back;
            Hops step = back.without(less);
            step.moves.putAll(more.moves);
            step.gone.addAll(more.gone);
            step.come.addAll(more.come);
            return step;
        }
    }

    private static Long2LongOpenHashMap places(int size) {
        Long2LongOpenHashMap places = new Long2LongOpenHashMap(size);
        places.defaultReturnValue(Boxes.NOWHERE);
        return places;
    }

    static long pack(Cell cell) {
        return Boxes.pack(cell.x(), cell.y(), cell.z());
    }

    public static <B> Hops of(ChangeSet<B> changes, Palette<B> palette) {
        Builder hops = new Builder();
        for (Changes<B> all : List.of(changes.changes(), changes.same()))
            all.forEach((cell, change) -> hops.add(cell, !palette.isAir(change.before()),
                    !palette.isAir(change.after()), change.from()));
        return hops.build();
    }

    public boolean isNothing() {
        return moves.isEmpty() && gone.isEmpty() && come.isEmpty();
    }

    Hops opposite() {
        Long2LongOpenHashMap back = places(moves.size());
        moves.long2LongEntrySet().forEach(move -> back.put(move.getLongValue(), move.getLongKey()));
        return new Hops(back, come, gone);
    }

    private Hops without(Hops other) {
        Long2LongOpenHashMap left = places(0);
        moves.long2LongEntrySet().forEach(move -> {
            if (other.moves.get(move.getLongKey()) != move.getLongValue())
                left.put(move.getLongKey(), move.getLongValue());
        });
        return new Hops(left, without(gone, other.gone), without(come, other.come));
    }

    private static LongSet without(LongSet all, LongSet others) {
        LongOpenHashSet left = new LongOpenHashSet();
        all.forEach((long place) -> {
            if (!others.contains(place))
                left.add(place);
        });
        return left;
    }

    // --- To write it down

    public long[] numbersOfMoves() {
        long[] numbers = new long[moves.size() * NUMBERS];
        int at = 0;
        for (Long2LongMap.Entry move : moves.long2LongEntrySet()) {
            numbers[at++] = move.getLongKey();
            numbers[at++] = move.getLongValue();
        }
        return numbers;
    }

    /** From what was written down. */
    public static Hops of(long[] moves, long[] gone, long[] come) {
        if (moves.length % NUMBERS != 0)
            throw new IllegalArgumentException("A move is cut");
        Long2LongOpenHashMap read = places(0);
        for (int at = 0; at < moves.length; at += NUMBERS)
            read.put(moves[at], moves[at + 1]);
        return new Hops(read, new LongOpenHashSet(gone), new LongOpenHashSet(come));
    }
}
