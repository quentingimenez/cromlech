/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;
import org.junit.jupiter.api.Test;

class ChainTest {
    private static final int PLACES = 5;
    private static final int NOTHING = 0;

    /** From is negative for a copy: it was nowhere. */
    private record Move(int from, int to, int building) {
    }

    /** Some places in a row, each with a building or nothing, and the changes which were made. */
    private static final class World {
        private final int[] places = new int[PLACES];
        private final Map<Integer, Move> moves = new HashMap<>();
        private final Map<Integer, Chain.Link> links = new HashMap<>();
        private int buildings = 1;

        World() {
            places[0] = buildings;
        }

        private static Footprint at(int... all) {
            return new Footprint(Arrays.stream(all).filter(place -> place >= 0)
                    .mapToObj(place -> new Footprint.Box(place, 0, 0, place, 0, 0)).toList());
        }

        void make(int from, int to, boolean isCopy) {
            if (places[from] == NOTHING || places[to] != NOTHING)
                return;
            Move move = new Move(isCopy ? -1 : from, to, isCopy ? ++buildings : places[from]);
            Footprint place = at(move.from, to);
            int number = links.size() + 1;
            List<Integer> over = links.values().stream().filter(link -> !link.isUndone() && link.place().meets(place))
                    .map(Chain.Link::number).toList();
            moves.put(number, move);
            links.put(number, new Chain.Link(number, true, place, over));
            this.flip(number);
        }

        /** Each one finds its building where it left it, and nothing in its way. */
        private void flip(int number) {
            Chain.Link link = links.get(number);
            Move move = moves.get(number);
            int from = link.isUndone() ? move.from : move.to;
            int to = link.isUndone() ? move.to : move.from;
            if (from >= 0) {
                assertEquals(move.building, places[from], "Not there any more: " + move);
                places[from] = NOTHING;
            }
            if (to >= 0) {
                assertEquals(NOTHING, places[to], "Something is in the way: " + move);
                places[to] = move.building;
            }
            links.put(number, new Chain.Link(number, !link.isUndone(), link.place(), link.over()));
        }

        List<Integer> ask(int number) {
            List<Integer> chain = Chain.of(links.get(number), links.values());
            chain.forEach(this::flip);
            return chain;
        }
    }

    @Test
    void aBuildingWhichMovedTwiceComesBackTheSameWay() {
        World world = new World();
        world.make(0, 1, false);
        world.make(1, 2, false);
        assertEquals(List.of(2, 1), world.ask(1));
        assertEquals(1, world.places[0]);
        assertEquals(List.of(1, 2), world.ask(2));
        assertEquals(1, world.places[2]);
    }

    @Test
    void theLastOneGoesAlone() {
        World world = new World();
        world.make(0, 1, false);
        world.make(1, 2, false);
        assertEquals(List.of(2), world.ask(2));
        assertEquals(List.of(1), world.ask(1));
        assertEquals(List.of(1), world.ask(1));
    }

    @Test
    void whatHappensElsewhereStays() {
        World world = new World();
        world.make(0, 1, false);
        world.make(1, 2, true);
        world.make(2, 3, false);
        assertEquals(List.of(1), world.ask(1));
        assertEquals(List.of(3, 2), world.ask(2));
    }

    /** It was made after the other one was undone: one of the two at a time. */
    @Test
    void whatTookThePlaceOfAnotherOneGoesAwayFirst() {
        World world = new World();
        world.make(0, 1, false);
        world.ask(1);
        world.make(0, 2, false);
        assertEquals(List.of(2, 1), world.ask(1));
        assertEquals(List.of(1, 2), world.ask(2));
        assertEquals(1, world.places[2]);
    }

    /** Somebody undid the first one without seeing the second one, which is not theirs. */
    @Test
    void oneWhichIsInTheWayGoesBackAndForth() {
        Chain.Link first = new Chain.Link(1, true, World.at(0, 1), List.of());
        Chain.Link second = new Chain.Link(2, false, World.at(1, 2), List.of(1));
        Chain.Link third = new Chain.Link(3, true, World.at(2, 1), List.of(1, 2));
        assertEquals(List.of(2, 1, 2, 3), Chain.of(third, List.of(first, second, third)));
    }

    /** The history keeps only the last ones. */
    @Test
    void oneWhichIsForgottenDoesNotCount() {
        Footprint place = World.at(0);
        Chain.Link last = new Chain.Link(7, true, place, List.of(3));
        assertEquals(List.of(7), Chain.of(last, List.of(last)));
    }

    /** The building is at one place, whatever is undone and done again. */
    @Property
    void nothingIsDoubledNorLost(
            @ForAll @Size(max = 25) List<@IntRange(max = 4 * PLACES * PLACES - 1) Integer> orders) {
        World world = new World();
        for (int order : orders) {
            int from = order / PLACES % PLACES;
            int to = order % PLACES;
            if (order < 2 * PLACES * PLACES)
                world.make(from, to, order < PLACES * PLACES / 2);
            else if (!world.links.isEmpty()) {
                int number = order % world.links.size() + 1;
                boolean wasUndone = world.links.get(number).isUndone();
                List<Integer> chain = world.ask(number);
                assertEquals(number, chain.getLast());
                assertEquals(!wasUndone, world.links.get(number).isUndone());
                assertEquals(chain.size(), chain.stream().distinct().count(), "Twice the same: " + chain);
            }
            List<Integer> there = new ArrayList<>(
                    Arrays.stream(world.places).filter(one -> one != NOTHING).boxed().toList());
            assertEquals(there.size(), there.stream().distinct().count(), "Doubled: " + there);
            assertTrue(there.contains(1), "Lost");
        }
    }
}
