/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import org.junit.jupiter.api.Test;

/** Nothing exists twice, whoever undoes what and whatever happened meanwhile. */
class WayBackTest {
    private static final Motion EAST = Motion.NONE.moved(new Cell(1, 0, 0));
    private static final Motion FAR = Motion.NONE.moved(new Cell(10, 0, 0));
    private static final Piece STONE = Piece.of("stone");
    private static final Piece PLANKS = Piece.of("planks");
    private static final Piece PISTON = Piece.of("piston");
    private static final Piece HEAD = Piece.of("head");

    private final Ground ground = new Ground();

    static Cell at(int x) {
        return new Cell(x, 0, 0);
    }

    private ChangeSet<Piece> move(Set<Cell> chosen, Motion motion) {
        ChangeSet<Piece> changes = Planner.plan(chosen, Cell.ZERO, motion, false, Piece.PALETTE, ground::get, null);
        ground.apply(changes);
        return changes;
    }

    private ChangeSet<Piece> undo(ChangeSet<Piece> done) {
        ChangeSet<Piece> back = done.undone(Piece.PALETTE, ground::get);
        ground.apply(back);
        return back;
    }

    /** Somebody else took the building further: the one who undoes the first move does not get another one. */
    @Test
    void whatSomebodyElseMovedOnStaysThere() {
        ground.set(at(0), STONE);
        ChangeSet<Piece> first = move(Set.of(at(0)), FAR);
        ChangeSet<Piece> second = move(Set.of(at(10)), FAR);
        ChangeSet<Piece> firstBack = undo(first);
        assertEquals(Map.of(at(20), STONE), ground.copy());
        // And in any other order
        ChangeSet<Piece> secondBack = undo(second);
        assertEquals(Map.of(at(10), STONE), ground.copy());
        undo(firstBack);
        undo(secondBack);
        assertEquals(Map.of(at(20), STONE), ground.copy());
    }

    @Test
    void whatWasMinedDoesNotComeBack() {
        ground.set(at(0), STONE);
        ground.set(at(1), PLANKS);
        ground.set(at(10), PLANKS);
        ChangeSet<Piece> done = move(Set.of(at(0), at(1)), FAR);
        ground.set(at(10), Piece.AIR);
        WayBack<Piece> back = new WayBack<>(done, Piece.PALETTE, ground::get, List.of());
        assertEquals(List.of(at(10)), back.missing());
        ground.apply(back.changes());
        // What the building covered was kept in the history, and comes back once
        assertEquals(Map.of(at(1), PLANKS, at(10), PLANKS), ground.copy());
        ground.set(at(10), Piece.AIR);
        undo(back.changes());
        assertEquals(Map.of(at(11), PLANKS), ground.copy());
    }

    /** All alike, one block further: each one is on the place of the next one. */
    @Test
    void oneOfARowWhichIsMinedDoesNotComeBack() {
        for (int mined = 1; mined <= 3; mined++) {
            Ground row = new Ground();
            for (int x = 0; x < 3; x++)
                row.set(at(x), STONE);
            ChangeSet<Piece> done = Planner.plan(Set.of(at(0), at(1), at(2)), Cell.ZERO, EAST, false, Piece.PALETTE,
                    row::get, null);
            assertEquals(Set.of(at(0), at(3)), done.changes().keySet());
            assertEquals(Set.of(at(1), at(2)), done.same().keySet());
            row.apply(done);
            row.set(at(mined), Piece.AIR);
            WayBack<Piece> back = new WayBack<>(done, Piece.PALETTE, row::get, List.of());
            assertEquals(List.of(at(mined)), back.missing());
            row.apply(back.changes());
            assertEquals(2, row.copy().size(), "Mined at " + mined + ": " + row.copy());
            assertEquals(Piece.AIR, row.get(at(mined - 1)));
            row.apply(back.changes().undone(Piece.PALETTE, row::get));
            assertEquals(2, row.copy().size(), "Done again, mined at " + mined + ": " + row.copy());
        }
    }

    /**
     * They only told what looked different: which one of the row went where is not known, but how many there are is.
     */
    @Test
    void oneOfARowOfAnOldFileDoesNotComeBack() {
        for (int mined = 1; mined <= 3; mined++) {
            Ground row = new Ground();
            row.set(at(0), STONE);
            row.set(at(1), STONE);
            row.set(at(2), STONE);
            row.set(at(3), PLANKS);
            ChangeSet<Piece> done = Planner.plan(Set.of(at(0), at(1), at(2), at(3)), Cell.ZERO, EAST, false,
                    Piece.PALETTE, row::get, null);
            row.apply(done);
            ChangeSet<Piece> old = new ChangeSet<>(done.changes());
            Ground whole = new Ground();
            whole.apply(done);
            whole.set(at(1), STONE);
            whole.set(at(2), STONE);
            whole.apply(old.undone(Piece.PALETTE, whole::get));
            assertEquals(Map.of(at(0), STONE, at(1), STONE, at(2), STONE, at(3), PLANKS), whole.copy());
            row.set(at(mined), Piece.AIR);
            row.apply(old.undone(Piece.PALETTE, row::get));
            assertEquals(2, row.copy().values().stream().filter(STONE::equals).count(),
                    "Mined at " + mined + ": " + row.copy());
        }
    }

    /** The change destroyed some too: only the one which is missing is lost. */
    @Test
    void whatAnOldFileDestroyedComesBack() {
        Piece dirt = Piece.of("dirt");
        Cell beside = new Cell(0, 0, 1);
        Map<Cell, Piece> before = Map.of(at(0), STONE, at(1), STONE, at(2), STONE, at(3), dirt, at(-2), PLANKS, at(-1),
                dirt, beside, PLANKS, beside.plus(at(1)), STONE);
        before.forEach(ground::set);
        ChangeSet<Piece> done = move(Set.of(at(0), at(1), at(2), at(-2), beside), EAST);
        ground.set(at(3), Piece.AIR);
        undo(new ChangeSet<>(done.changes()));
        Map<Cell, Piece> after = new HashMap<>(before);
        after.remove(at(0));
        assertEquals(after, ground.copy());
    }

    /** Nothing comes there: it would go away for nothing. */
    @Test
    void whatSomebodyBuiltSinceStaysWhenNothingComesBack() {
        ground.set(at(0), STONE);
        ChangeSet<Piece> done = move(Set.of(at(0)), FAR);
        ground.set(at(10), Piece.AIR);
        ground.set(at(0), PLANKS);
        ChangeSet<Piece> back = undo(done);
        assertEquals(Map.of(at(0), PLANKS), ground.copy());
        // Nor does it come back later, as it never left
        ground.set(at(0), Piece.AIR);
        undo(back);
        assertEquals(Map.of(), ground.copy());
    }

    /** The one which went there has to leave, also when the one which was there is gone. */
    @Test
    void whatGoesBackFromThereLeavesNothing() {
        ground.set(at(0), STONE);
        ground.set(at(1), PLANKS);
        ChangeSet<Piece> done = move(Set.of(at(0), at(1)), EAST);
        ground.set(at(2), Piece.AIR);
        undo(done);
        assertEquals(Map.of(at(0), STONE), ground.copy());
    }

    /** The ground which filled the hole was made by the change: it goes away with it. */
    @Test
    void theGroundInTheHoleGoesAway() {
        Map<Cell, ChangeSet.Change<Piece>> changes = new HashMap<>();
        changes.put(at(0), new ChangeSet.Change<>(STONE, Piece.of("dirt"), null));
        changes.put(at(10), new ChangeSet.Change<>(Piece.AIR, STONE, at(0)));
        ground.set(at(0), Piece.of("dirt"));
        ChangeSet<Piece> back = undo(new ChangeSet<>(changes));
        assertEquals(Map.of(), ground.copy());
        undo(back);
        assertEquals(Map.of(at(0), Piece.of("dirt")), ground.copy());
    }

    private WayBack<Piece> backWithRooms(ChangeSet<Piece> done, Set<Cell> rooms) {
        WayBack<Piece> back = new WayBack<>(done, Piece.PALETTE, ground::get, rooms);
        ground.apply(back.changes());
        return back;
    }

    /** It works on where the building is: what it pushed meanwhile is a little further. */
    @Test
    void whatAMachinePushedComesBackFromThere() {
        ground.set(at(0), PISTON);
        ground.set(at(1), STONE);
        ChangeSet<Piece> done = move(Set.of(at(0), at(1)), FAR);
        Map<Cell, Piece> before = Map.of(at(0), PISTON, at(1), STONE);
        ground.set(at(11), HEAD);
        ground.set(at(12), STONE);
        ground.set(at(14), STONE);
        ChangeSet<Piece> back = backWithRooms(done, Set.of(at(12), at(13), at(14))).changes();
        Map<Cell, Piece> after = new HashMap<>(before);
        after.put(at(14), STONE);
        assertEquals(after, ground.copy(), "The closest one");
        undo(back);
        assertEquals(Map.of(at(10), PISTON, at(11), HEAD, at(12), STONE, at(14), STONE), ground.copy());
    }

    /** On each side, whichever of the two is looked at first. */
    @Test
    void theClosestOneComesBack() {
        for (Cell side : List.of(new Cell(1, 0, 0), new Cell(0, 1, 0), new Cell(0, 0, 1)))
            for (int way : new int[]{1, -1}) {
                Ground here = new Ground();
                here.set(at(0), PISTON);
                here.set(new Cell(0, 5, 5), STONE);
                Motion far = Motion.NONE.moved(at(100));
                ChangeSet<Piece> done = Planner.plan(Set.of(at(0), new Cell(0, 5, 5)), Cell.ZERO, far, false,
                        Piece.PALETTE, here::get, null);
                here.apply(done);
                Cell there = new Cell(100, 5, 5);
                here.set(there, Piece.AIR);
                Cell close = there.plus(new Cell(side.x() * way, side.y() * way, side.z() * way));
                Cell away = there.plus(new Cell(side.x() * way * -3, side.y() * way * -3, side.z() * way * -3));
                here.set(close, STONE);
                here.set(away, STONE);
                WayBack<Piece> back = new WayBack<>(done, Piece.PALETTE, here::get, List.of(close, away));
                here.apply(back.changes());
                assertEquals(Map.of(at(0), PISTON, new Cell(0, 5, 5), STONE, away, STONE), here.copy());
            }
    }

    /** It may also be where another block of the building was, but not where the building came from. */
    @Test
    void whatWasPushedInsideTheBuildingComesBack() {
        ground.set(at(0), PISTON);
        ground.set(at(1), STONE);
        ground.set(at(2), PLANKS);
        ChangeSet<Piece> done = move(Set.of(at(0), at(1), at(2)), FAR);
        ground.set(at(11), Piece.AIR);
        ground.set(at(12), STONE);
        assertEquals(List.of(at(12)), backWithRooms(done, Set.of()).missing());
        assertEquals(Map.of(at(0), PISTON, at(1), STONE), ground.copy());
    }

    /** All of it was pushed by one, and the last one is gone: where it was, nothing is left of what stood there. */
    @Test
    void whatWasPushedOverTheStartLeavesNothing() {
        ground.set(at(0), PISTON);
        ground.set(at(1), STONE);
        ground.set(at(2), PLANKS);
        ground.set(at(3), Piece.of("gold"));
        ChangeSet<Piece> done = move(Set.of(at(0), at(1), at(2), at(3)), EAST);
        ground.set(at(2), Piece.AIR);
        ground.set(at(3), STONE);
        ground.set(at(4), PLANKS);
        assertEquals(List.of(at(4)), backWithRooms(done, Set.of()).missing());
        assertEquals(Map.of(at(0), PISTON, at(1), STONE, at(2), PLANKS), ground.copy());
    }

    /** It is not one of those which the machine has. */
    @Test
    void whatIsFarFromTheMachineWasNotPushed() {
        ground.set(at(0), PISTON);
        ground.set(at(40), STONE);
        ChangeSet<Piece> done = move(Set.of(at(0), at(40)), Motion.NONE.moved(at(100)));
        ground.set(at(140), Piece.AIR);
        ground.set(at(102), STONE);
        assertEquals(List.of(at(140)), backWithRooms(done, Set.of(at(102))).missing());
        assertEquals(Map.of(at(0), PISTON, at(102), STONE), ground.copy());
    }

    @Test
    void whatSomebodyPutWhereItWasIsNotWhatWasPushed() {
        ground.set(at(0), PISTON);
        ground.set(at(1), STONE);
        ChangeSet<Piece> done = move(Set.of(at(0), at(1)), FAR);
        ground.set(at(11), Piece.AIR);
        ground.set(at(1), STONE);
        assertEquals(List.of(at(11)), backWithRooms(done, Set.of()).missing());
    }

    /** Each piston pushes twelve blocks: what is missing beyond was taken away by somebody. */
    @Test
    void aPistonPushesTwelveBlocks() {
        for (int pistons = 1; pistons <= 2; pistons++) {
            Ground here = new Ground();
            Set<Cell> chosen = new HashSet<>();
            for (int i = 0; i < pistons; i++) {
                here.set(new Cell(i, 0, 0), PISTON);
                chosen.add(new Cell(i, 0, 0));
            }
            for (int i = 0; i < 13; i++) {
                here.set(new Cell(i % 4, 1, i / 4), STONE);
                chosen.add(new Cell(i % 4, 1, i / 4));
            }
            ChangeSet<Piece> done = Planner.plan(chosen, Cell.ZERO, Motion.NONE.moved(at(100)), false, Piece.PALETTE,
                    here::get, null);
            here.apply(done);
            Set<Cell> rooms = new HashSet<>();
            for (int i = 0; i < 13; i++) {
                here.set(new Cell(100 + i % 4, 1, i / 4), Piece.AIR);
                here.set(new Cell(100 + i % 4, 3, i / 4), STONE);
                rooms.add(new Cell(100 + i % 4, 3, i / 4));
            }
            assertEquals(pistons == 1 ? 1 : 0, new WayBack<>(done, Piece.PALETTE, here::get, rooms).missing().size());
        }
    }

    /** Nobody sees it, but one left and another one came. */
    @Test
    void whatIsReplacedByTheSameIsFollowed() {
        Changes<Piece> all = new Changes<>();
        all.put(at(0), new ChangeSet.Change<>(STONE, STONE, null));
        all.put(at(1), new ChangeSet.Change<>(STONE, STONE, null));
        all.put(at(10), new ChangeSet.Change<>(Piece.AIR, STONE, at(0)));
        ChangeSet<Piece> changes = ChangeSet.of(all, Piece.PALETTE);
        assertEquals(Set.of(at(10)), changes.changes().keySet());
        assertEquals(Set.of(at(0)), changes.same().keySet());
    }

    @Test
    void onlyAMachineMakesItLookAround() {
        ground.set(at(0), PLANKS);
        ground.set(at(1), STONE);
        ChangeSet<Piece> done = move(Set.of(at(0), at(1)), FAR);
        ground.set(at(11), Piece.AIR);
        ground.set(at(12), STONE);
        assertEquals(List.of(at(11)), backWithRooms(done, Set.of(at(12))).missing());
        assertEquals(Map.of(at(0), PLANKS, at(12), STONE), ground.copy());
    }

    /** And not where nothing could push it. */
    @Test
    void aMachineOnlyPushesAroundIt() {
        ground.set(at(0), PISTON);
        ground.set(at(1), STONE);
        ChangeSet<Piece> done = move(Set.of(at(0), at(1)), Motion.NONE.moved(at(100)));
        ground.set(at(101), Piece.AIR);
        ground.set(at(113), STONE);
        assertEquals(List.of(at(101)), backWithRooms(done, Set.of(at(113))).missing());
    }

    @Test
    void aPistonMakesItsHeadAgain() {
        ground.set(at(0), PISTON);
        ground.set(at(1), HEAD);
        ChangeSet<Piece> done = move(Set.of(at(0), at(1)), FAR);
        ground.set(at(11), Piece.AIR);
        assertEquals(List.of(), backWithRooms(done, Set.of()).missing());
        assertEquals(Map.of(at(0), PISTON, at(1), HEAD), ground.copy());
    }

    @Test
    void aHeadWithoutItsPistonDoesNotComeBack() {
        ground.set(at(0), PISTON);
        ground.set(at(1), HEAD);
        ChangeSet<Piece> done = move(Set.of(at(0), at(1)), FAR);
        ground.set(at(10), Piece.AIR);
        ground.set(at(11), Piece.AIR);
        assertEquals(Set.of(at(10), at(11)), Set.copyOf(backWithRooms(done, Set.of()).missing()));
        assertEquals(Map.of(), ground.copy());
    }

    /** What somebody does: to move some blocks, to undo or do again any change, to mine, or to put what was mined. */
    record Act(int what, int which, Cell cell, Set<Cell> chosen, Motion motion) {
        void on(Village village, boolean canCopy, boolean canPlace) {
            switch (what) {
                case 0, 1 -> village.apply(chosen, motion, canCopy && which % 3 == 0);
                case 2 -> village.mine(cell);
                case 3 -> {
                    if (canPlace)
                        village.place(cell, which);
                }
                default -> {
                    if (village.count() > 0)
                        village.flip(which % village.count() + 1);
                }
            }
        }
    }

    /** Nobody copies: of each kind, there are never more than at first. */
    @Property(tries = 3000)
    void nothingEverExistsTwice(@ForAll("villages") Map<Cell, String> first, @ForAll("acts") List<Act> acts,
            @ForAll boolean isOldFile) {
        Village village = new Village();
        village.writesOldFiles = isOldFile;
        first.forEach(village::build);
        Map<String, Integer> before = village.counts();
        for (Act act : acts) {
            act.on(village, false, true);
            village.counts().forEach((kind, count) -> assertTrue(count <= before.getOrDefault(kind, 0),
                    () -> count + " " + kind + " and not " + before.get(kind) + " after " + act));
            assertFalse(village.isSomethingTwice(), () -> "The same one twice after " + act);
        }
    }

    /** What is undone takes nothing away: with nothing missing, everything is back. */
    @Property
    void whatIsUndoneInOrderGivesEverythingBack(@ForAll("villages") Map<Cell, String> first,
            @ForAll("acts") List<Act> acts) {
        Village village = new Village();
        first.forEach(village::build);
        Map<Cell, Village.Block> before = Map.copyOf(village.blocks);
        for (Act act : acts)
            village.apply(act.chosen, act.motion, act.which % 3 == 0);
        for (int number = village.count(); number > 0; number--)
            assertEquals(List.of(), village.flip(number));
        assertEquals(before, village.blocks);
        before.forEach((cell, block) -> assertEquals(block.id, village.get(cell).id));
    }

    @Provide
    static Arbitrary<Map<Cell, String>> villages() {
        return Arbitraries.maps(cells(), Arbitraries.of("stone", "planks", "chest", "piston")).ofMinSize(1)
                .ofMaxSize(20);
    }

    @Provide
    static Arbitrary<List<Act>> acts() {
        Arbitrary<Motion> motions = Combinators
                .combine(Arbitraries.integers().between(0, 3), Arbitraries.of(true, false), cells()).as(Motion::new);
        return Combinators.combine(Arbitraries.integers().between(0, 6), Arbitraries.integers().between(0, 20), cells(),
                cells().set().ofMinSize(1).ofMaxSize(20), motions).as(Act::new).list().ofMaxSize(14);
    }

    private static Arbitrary<Cell> cells() {
        Arbitrary<Integer> number = Arbitraries.integers().between(-2, 2);
        return Combinators.combine(number, Arbitraries.integers().between(0, 1), number).as(Cell::new);
    }
}
