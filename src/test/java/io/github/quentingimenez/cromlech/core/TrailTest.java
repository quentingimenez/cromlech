/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.quentingimenez.cromlech.core.Trail.End;
import io.github.quentingimenez.cromlech.core.Trail.Event;
import io.github.quentingimenez.cromlech.core.Trail.Start;
import io.github.quentingimenez.cromlech.core.Trail.Stop;
import io.github.quentingimenez.cromlech.core.WayBackTest.Act;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import org.junit.jupiter.api.Test;

class TrailTest {
    private static final String STONE = "stone";

    private final Village village = new Village();

    private static Cell at(int x) {
        return new Cell(x, 0, 0);
    }

    private static Motion by(int x) {
        return Motion.NONE.moved(at(x));
    }

    /** From 0 to 10, 20, 30 and 40. */
    private List<Stop> moveFourTimes() {
        village.build(at(0), STONE);
        List<Stop> places = new ArrayList<>(List.of(new Stop(at(0), 0)));
        for (int number = 1; number <= 4; number++) {
            assertEquals(number, village.apply(Set.of(at(10 * number - 10)), by(10), false));
            places.add(new Stop(at(10 * number), number));
        }
        return places;
    }

    private void assertTold(List<Stop> places, Start start, End end, int by) {
        for (Stop stop : places)
            assertEquals(new Trail(places, start, end, by), Trail.of(stop.place(), village.events()),
                    "From " + stop.place());
    }

    @Test
    void everyPlaceOfABlockIsTold() {
        assertTold(List.of(new Stop(at(0), 0)), Start.FIRST, End.THERE, 0);
        List<Stop> places = this.moveFourTimes();
        assertTold(places, Start.FIRST, End.THERE, 0);
        // Undone and done again
        village.flip(4);
        village.flip(3);
        assertEquals(places.subList(0, 3), Trail.of(at(0), village.events()).places());
        assertEquals(places.subList(0, 3), Trail.of(at(20), village.events()).places());
        village.flip(3);
        village.flip(4);
        assertTold(places, Start.FIRST, End.THERE, 0);
    }

    /** The block was not there any more: to undo the first move takes nothing back, and its trail stays. */
    @Test
    void whatIsUndoneWithoutTheBlockStaysTold() {
        List<Stop> places = this.moveFourTimes();
        assertEquals(List.of(at(10)), village.flip(1));
        assertEquals(List.of(at(20)), village.flip(2));
        assertTold(places, Start.FIRST, End.THERE, 0);
        village.flip(1);
        village.flip(4);
        village.flip(2);
        assertTold(places.subList(0, 4), Start.FIRST, End.THERE, 0);
    }

    /** All alike and one block further: each one is where another one was. */
    @Test
    void aRowIsToldOneByOne() {
        for (int x = 0; x < 3; x++)
            village.build(at(x), STONE);
        village.apply(Set.of(at(0), at(1), at(2)), by(1), false);
        for (int x = 1; x <= 3; x++)
            assertEquals(List.of(new Stop(at(x - 1), 0), new Stop(at(x), 1)),
                    Trail.of(at(x), village.events()).places());
    }

    @Test
    void aCopyStartsItsOwnTrail() {
        village.build(at(0), STONE);
        village.apply(Set.of(at(0)), by(10), true);
        village.apply(Set.of(at(10)), by(10), false);
        village.apply(Set.of(at(0)), by(5), false);
        assertTold(List.of(new Stop(at(10), 1), new Stop(at(20), 2)), Start.MADE, End.THERE, 0);
        assertTold(List.of(new Stop(at(0), 0), new Stop(at(5), 3)), Start.FIRST, End.THERE, 0);
        village.flip(2);
        village.flip(1);
        assertTold(List.of(new Stop(at(10), 1)), Start.MADE, End.TAKEN_AWAY, 1);
        village.flip(1);
        assertTold(List.of(new Stop(at(10), 1)), Start.MADE, End.THERE, 0);
    }

    @Test
    void whatIsCoveredEndsThereUntilItComesBack() {
        village.build(at(0), STONE);
        village.build(at(10), "planks");
        village.apply(Set.of(at(10)), by(10), false);
        village.apply(Set.of(at(0)), by(20), false);
        // The last one there is the stone
        assertTold(List.of(new Stop(at(0), 0), new Stop(at(20), 2)), Start.FIRST, End.THERE, 0);
        List<Stop> planks = List.of(new Stop(at(10), 0), new Stop(at(20), 1));
        assertEquals(new Trail(planks, Start.FIRST, End.TAKEN_AWAY, 2), Trail.of(at(10), village.events()));
        village.flip(2);
        assertTold(planks, Start.FIRST, End.THERE, 0);
    }

    @Test
    void whatIsMissingEndsThere() {
        village.build(at(0), STONE);
        village.build(at(5), "planks");
        village.apply(Set.of(at(0)), by(10), false);
        village.mine(at(10));
        // Nothing tells it yet
        assertTold(List.of(new Stop(at(0), 0), new Stop(at(10), 1)), Start.FIRST, End.THERE, 0);
        village.apply(Set.of(at(5)), by(5), false);
        assertEquals(new Trail(List.of(new Stop(at(0), 0), new Stop(at(10), 1)), Start.FIRST, End.MISSING, 2),
                Trail.of(at(0), village.events()));
    }

    @Test
    void whatSomebodyPutThereStartsThere() {
        village.build(at(0), STONE);
        village.apply(Set.of(at(0)), by(10), false);
        village.mine(at(10));
        village.place(at(0), 0);
        village.apply(Set.of(at(0)), by(5), false);
        assertEquals(new Trail(List.of(new Stop(at(0), 0), new Stop(at(5), 2)), Start.PUT, End.THERE, 0),
                Trail.of(at(5), village.events()));
    }

    /** What the history forgot, or cannot read, ends the trail. */
    @Test
    void whatIsNotKnownIsToldToo() {
        List<Stop> places = this.moveFourTimes();
        List<Event> events = village.events();
        // The oldest ones are forgotten
        assertEquals(new Trail(List.of(new Stop(at(20), 0), places.get(3), places.get(4)), Start.UNKNOWN, End.THERE, 0),
                Trail.of(at(40), events.subList(2, 4)));
        // One in the middle
        List<Event> cut = new ArrayList<>(events);
        cut.remove(1);
        assertEquals(new Trail(places.subList(0, 2), Start.FIRST, End.UNKNOWN, 0), Trail.of(at(0), cut.subList(0, 2)));
        assertEquals(new Trail(List.of(new Stop(at(20), 0), places.get(3), places.get(4)), Start.UNKNOWN, End.THERE, 0),
                Trail.of(at(40), cut));
        // Whether it stayed where it was is not known either
        assertEquals(new Trail(places.subList(0, 2), Start.FIRST, End.UNKNOWN, 0), Trail.of(at(10), cut));
        // One which cannot be read
        Event third = events.get(2);
        List<Event> broken = new ArrayList<>(events);
        broken.set(2, new Event(3, third.step(), true, third.place(), () -> null));
        assertEquals(new Trail(List.of(new Stop(at(30), 0), new Stop(at(40), 4)), Start.UNKNOWN, End.THERE, 0),
                Trail.of(at(40), broken));
        assertEquals(new Trail(places.subList(0, 3), Start.FIRST, End.UNKNOWN, 0), Trail.of(at(20), broken));
        assertEquals(new Trail(List.of(new Stop(at(70), 0)), Start.FIRST, End.THERE, 0), Trail.of(at(70), broken));
        // One of the first files, which does not tell whether it was applied or done again
        village.apply(Set.of(at(40)), by(10), true);
        List<Event> old = village.events();
        Event copy = old.getLast();
        old.set(4, new Event(5, copy.step(), false, null, copy.hops()));
        assertEquals(new Trail(List.of(new Stop(at(50), 0)), Start.UNKNOWN, End.THERE, 0), Trail.of(at(50), old));
    }

    private static Event event(int number, int step, Hops hops) {
        return new Event(number, step, number == step, null, () -> hops);
    }

    private static Hops hops(Cell... fromAndTo) {
        long[] moves = new long[fromAndTo.length];
        for (int i = 0; i < moves.length; i++)
            moves[i] = Hops.pack(fromAndTo[i]);
        return Hops.of(moves, new long[0], new long[0]);
    }

    private static Hops come(int x) {
        return Hops.of(new long[0], new long[0], new long[]{Hops.pack(at(x))});
    }

    /** It came back on its own: nothing was kept of it. */
    @Test
    void aHeadWhichWasMadeAgainStartsThere() {
        List<Event> events = List.of(event(1, 1, hops(at(0), at(10), at(1), at(11))), event(1, 2, come(1)),
                event(3, 3, hops(at(1), at(5))));
        assertEquals(new Trail(List.of(new Stop(at(1), 1), new Stop(at(5), 3)), Start.MADE, End.THERE, 0),
                Trail.of(at(5), events));
        // What was kept cannot be read
        List<Event> broken = new ArrayList<>(events);
        broken.set(0, event(1, 1, null));
        assertEquals(new Trail(List.of(new Stop(at(1), 0), new Stop(at(5), 3)), Start.UNKNOWN, End.THERE, 0),
                Trail.of(at(5), broken));
        // Where it is at most is not told by the first files: only what they moved
        assertEquals(Map.of(3, 1), Trail.movedOn(Set.of(at(1), at(20)), 2, events));
    }

    @Test
    void nothingIsReallyNothing() {
        assertTrue(hops().isNothing());
        assertFalse(hops(at(0), at(1)).isNothing());
        assertFalse(come(0).isNothing());
        assertFalse(come(0).opposite().isNothing());
    }

    /** To read a file takes long. */
    @Test
    void onlyWhatIsNearIsRead() {
        this.moveFourTimes();
        List<Event> events = village.events();
        events.replaceAll(event -> event.number() == 4
                ? event
                : new Event(event.number(), event.step(), true, event.place(), () -> {
                    throw new IllegalStateException("Read for nothing: " + event.number());
                }));
        assertEquals(Map.of(), Trail.movedOn(Set.of(at(0), at(70)), 1, events));
        assertEquals(Map.of(4, 1), Trail.movedOn(Set.of(at(30), at(70)), 3, events));
        assertEquals(End.THERE, Trail.of(at(70), events).end());
    }

    @Test
    void whatWasMovedOnIsCounted() {
        for (int x = 0; x < 5; x++)
            village.build(at(x), STONE);
        village.apply(Set.of(at(0), at(1), at(2), at(3), at(4)), by(10), false);
        village.apply(Set.of(at(10), at(11)), by(10), false);
        village.apply(Set.of(at(12)), by(10), false);
        village.apply(Set.of(at(21)), by(10), false);
        village.mine(at(13));
        List<Cell> missing = village.flip(1);
        assertEquals(Set.of(at(10), at(11), at(12), at(13)), Set.copyOf(missing));
        assertEquals(Map.of(2, 1, 3, 1, 4, 1), Trail.movedOn(missing, 1, village.events()));
        // Back where it was, it is not moved on any more
        village.flip(3);
        assertEquals(Map.of(2, 1, 4, 1), Trail.movedOn(missing, 1, village.events()));
        // Nor is anything told of what came before
        assertEquals(Map.of(), Trail.movedOn(missing, village.steps(), village.events()));
        assertEquals(Map.of(), Trail.movedOn(missing, 1, village.events().subList(0, 1)));
    }

    @Test
    void whatIsWrittenIsReadAgain() {
        for (int x = 0; x < 5; x++)
            village.build(at(x), STONE);
        village.build(at(12), "planks");
        village.apply(Set.of(at(0), at(1), at(2)), by(10), false);
        village.apply(Set.of(at(3), at(4)), by(20), true);
        village.flip(1);
        for (Event event : village.events()) {
            Hops hops = event.hops().get();
            assertEquals(hops, Hops.of(hops.numbersOfMoves(), hops.gone().toLongArray(), hops.come().toLongArray()));
        }
        assertThrows(IllegalArgumentException.class, () -> Hops.of(new long[3], new long[0], new long[0]));
    }

    /** Somebody who watches each block writes the same down. */
    @Property(tries = 3000)
    void theTrailIsWhatSomebodySaw(@ForAll("villages") Map<Cell, String> first, @ForAll("acts") List<Act> acts) {
        Village village = new Village();
        first.forEach(village::build);
        Set<Integer> known = new HashSet<>(village.watched.keySet());
        for (Act act : acts) {
            act.on(village, true, false);
            List<Event> events = village.events();
            Map<Integer, Cell> now = new HashMap<>();
            village.blocks.forEach((cell, block) -> now.put(block.id, cell));
            village.lastAt.forEach((cell, block) -> {
                Trail trail = Trail.of(cell, events);
                assertEquals(village.watched.get(block.id), trail.places(), () -> block + " at " + cell);
                assertEquals(known.contains(block.id) ? Start.FIRST : Start.MADE, trail.start(), () -> "Of " + block);
                if (now.containsKey(block.id)) {
                    assertEquals(End.THERE, trail.end(), () -> "Of " + block);
                    assertEquals(now.get(block.id), trail.places().getLast().place());
                } else
                    assertTrue(
                            trail.end() != End.UNKNOWN && (village.bag.stream()
                                    .anyMatch(one -> one.id == block.id) != (trail.end() == End.TAKEN_AWAY)),
                            () -> block + " is " + trail);
            });
        }
    }

    @Provide
    Arbitrary<Map<Cell, String>> villages() {
        return WayBackTest.villages();
    }

    @Provide
    Arbitrary<List<Act>> acts() {
        return WayBackTest.acts();
    }
}
