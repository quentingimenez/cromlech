/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.quentingimenez.cromlech.core.ChangeSet.Kind;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import org.junit.jupiter.api.Test;

class PlannerTest {
    private static final Motion EAST = Motion.NONE.moved(new Cell(1, 0, 0));
    private static final Piece CHEST = new Piece("chest", 0, "3 diamonds");
    private static final Piece PLANKS = Piece.of("planks");
    private static final Piece STONE = Piece.of("stone");

    private final Ground ground = new Ground();

    private ChangeSet<Piece> plan(Set<Cell> selected, Motion motion, boolean isCopy) {
        return Planner.plan(selected, Cell.ZERO, motion, isCopy, Piece.PALETTE, ground::get, null);
    }

    private static Cell at(int x) {
        return new Cell(x, 0, 0);
    }

    @Test
    void aMoveEmptiesOnlyWhatItLeaves() {
        ground.set(at(0), PLANKS);
        ground.set(at(1), CHEST);
        ground.set(at(2), STONE);
        ChangeSet<Piece> changes = plan(Set.of(at(0), at(1)), EAST, false);
        assertEquals(Map.of(at(0), Kind.REMOVED, at(1), Kind.REPLACED, at(2), Kind.REPLACED), kinds(changes));
        ground.apply(changes);
        assertEquals(Map.of(at(1), PLANKS, at(2), CHEST), ground.copy());
    }

    private static Map<Cell, Kind> kinds(ChangeSet<Piece> changes) {
        return changes.changes().keySet().stream()
                .collect(java.util.stream.Collectors.toMap(cell -> cell,
                        cell -> ChangeSet.kind(changes.changes().get(cell).before(),
                                changes.changes().get(cell).after(), Piece.PALETTE)));
    }

    @Test
    void aCopyHoldsNothing() {
        ground.set(at(0), CHEST);
        ChangeSet<Piece> changes = plan(Set.of(at(0)), Motion.NONE.moved(new Cell(5, 0, 0)), true);
        assertEquals(Map.of(at(5), Kind.ADDED), kinds(changes));
        ground.apply(changes);
        assertEquals(Map.of(at(0), CHEST, at(5), new Piece("chest", 0, "")), ground.copy());
    }

    @Test
    void whatStaysTheSameIsNotAChange() {
        ground.set(at(0), STONE);
        ground.set(at(1), STONE);
        assertEquals(Set.of(at(0), at(2)), plan(Set.of(at(0), at(1)), EAST, false).changes().keySet());
        assertTrue(plan(Set.of(at(0), at(1)), Motion.NONE, false).changes().isEmpty());
        ground.set(at(1), CHEST);
        assertTrue(plan(Set.of(at(0), at(1)), Motion.NONE, false).changes().isEmpty());
    }

    @Test
    void aRoomKeepsItsAir() {
        // A closed room moved into a hill, and a block with nothing around it
        Set<Cell> room = new HashSet<>();
        for (int x = 0; x < 3; x++)
            for (int y = 0; y < 3; y++)
                for (int z = 0; z < 3; z++) {
                    room.add(new Cell(x, y, z));
                    ground.set(new Cell(x, y, z), x == 1 && y == 1 && z == 1 ? Piece.AIR : PLANKS);
                    ground.set(new Cell(x + 10, y, z), STONE);
                }
        ground.apply(plan(room, Motion.NONE.moved(new Cell(10, 0, 0)), false));
        assertEquals(Piece.AIR, ground.get(new Cell(11, 1, 1)));
    }

    @Test
    void theAirAroundAWallDoesNotDigTheHill() {
        ground.set(at(0), PLANKS);
        ground.set(at(10), STONE);
        ground.set(at(11), STONE);
        ground.apply(plan(Set.of(at(0), at(1)), Motion.NONE.moved(new Cell(10, 0, 0)), false));
        assertEquals(STONE, ground.get(at(11)));
        assertEquals(PLANKS, ground.get(at(10)));
    }

    @Test
    void aRoomOnTheGroundIsClosedByTheGround() {
        // No floor in the selection: the ground under the room is not air
        Set<Cell> room = Set.of(at(0), at(1), at(2));
        ground.set(at(0), PLANKS);
        ground.set(at(2), PLANKS);
        for (Cell side : List.of(new Cell(1, -1, 0), new Cell(1, 1, 0), new Cell(1, 0, 1), new Cell(1, 0, -1)))
            ground.set(side, STONE);
        ground.set(at(11), STONE);
        ground.apply(plan(room, Motion.NONE.moved(new Cell(10, 0, 0)), false));
        assertEquals(Piece.AIR, ground.get(at(11)));
    }

    /** In a hollow bar chosen with its two ends, one of which is open: no air of it goes along. */
    @Test
    void airGetsOutByTheOnlyOpenEnd() {
        int length = 5;
        for (Cell way : List.of(new Cell(1, 0, 0), new Cell(-1, 0, 0), new Cell(0, 1, 0), new Cell(0, -1, 0),
                new Cell(0, 0, 1), new Cell(0, 0, -1))) {
            Ground around = new Ground();
            Set<Cell> bar = new HashSet<>();
            for (int along = 0; along < length; along++)
                for (int a = -1; a <= 1; a++)
                    for (int b = -1; b <= 1; b++) {
                        Cell cell = way.x() != 0
                                ? new Cell(way.x() * along, a, b)
                                : way.y() != 0 ? new Cell(a, way.y() * along, b) : new Cell(a, b, way.z() * along);
                        bar.add(cell);
                        around.set(cell, a == 0 && b == 0 && along > 0 ? Piece.AIR : PLANKS);
                        around.set(cell.plus(new Cell(20, 0, 0)), STONE);
                    }
            around.apply(Planner.plan(bar, Cell.ZERO, Motion.NONE.moved(new Cell(20, 0, 0)), false, Piece.PALETTE,
                    around::get, null));
            for (int along = 1; along < length; along++)
                assertEquals(STONE, around.get(new Cell(20 + way.x() * along, way.y() * along, way.z() * along)),
                        way + " " + along);
        }
    }

    @Test
    void airGetsOutThroughACorridor() {
        // The end is open, the two other blocks of the corridor have walls all around
        for (int x = 0; x < 2; x++)
            for (Cell side : List.of(new Cell(x, -1, 0), new Cell(x, 1, 0), new Cell(x, 0, 1), new Cell(x, 0, -1)))
                ground.set(side, STONE);
        ground.set(at(-1), STONE);
        for (int x = 10; x < 13; x++)
            ground.set(at(x), STONE);
        ChangeSet<Piece> changes = plan(Set.of(at(0), at(1), at(2)), Motion.NONE.moved(new Cell(10, 0, 0)), false);
        assertEquals(Map.of(), changes.changes());
    }

    @Test
    void undoBringsBackWhatTheChestHoldsNow() {
        ground.set(at(0), CHEST);
        ground.set(at(1), new Piece("barrel", 0, "10 apples"));
        ChangeSet<Piece> done = plan(Set.of(at(0)), EAST, false);
        ground.apply(done);
        ground.set(at(1), new Piece("chest", 0, "1 diamond"));

        ChangeSet<Piece> undone = done.undone(Piece.PALETTE, ground::get);
        ground.apply(undone);
        assertEquals(Map.of(at(0), new Piece("chest", 0, "1 diamond"), at(1), new Piece("barrel", 0, "10 apples")),
                ground.copy());

        // And the same way forward
        ground.set(at(0), new Piece("chest", 0, "7 gold"));
        ground.apply(undone.undone(Piece.PALETTE, ground::get));
        assertEquals(Map.of(at(1), new Piece("chest", 0, "7 gold")), ground.copy());
    }

    @Test
    void undoGivesBackAnEmptyChestWhenItWasBroken() {
        ground.set(at(0), CHEST);
        ChangeSet<Piece> done = plan(Set.of(at(0)), EAST, false);
        ground.apply(done);
        ground.set(at(1), Piece.AIR);
        ground.apply(done.undone(Piece.PALETTE, ground::get));
        assertEquals(Map.of(at(0), new Piece("chest", 0, "")), ground.copy());
    }

    @Test
    void whatChangedSinceIsTold() {
        ground.set(at(0), CHEST);
        ChangeSet<Piece> done = plan(Set.of(at(0)), EAST, false);
        ground.apply(done);
        assertEquals(List.of(), done.changedSince(Piece.PALETTE, ground::get));
        // What a chest holds is not a change, and a door may be opened
        ground.set(at(1), new Piece("chest", 1, "nothing"));
        assertEquals(List.of(), done.changedSince(Piece.PALETTE, ground::get));
        ground.set(at(1), STONE);
        assertEquals(List.of(at(1)), done.changedSince(Piece.PALETTE, ground::get));
        ground.set(at(0), STONE);
        assertEquals(Set.of(at(0), at(1)), new HashSet<>(done.changedSince(Piece.PALETTE, ground::get)));
    }

    @Test
    void onlyWhatIsCoveredLosesItsItems() {
        Piece barrel = new Piece("barrel", 0, "10 apples");
        ground.set(at(0), CHEST);
        ground.set(at(1), barrel);
        // The barrel goes with the chest
        assertEquals(List.of(), plan(Set.of(at(0), at(1)), EAST, false).lost(Piece.PALETTE));
        assertEquals(List.of(at(1)), plan(Set.of(at(0)), EAST, false).lost(Piece.PALETTE));
        assertEquals(List.of(at(1)), plan(Set.of(at(0)), EAST, true).lost(Piece.PALETTE));
        ground.set(at(1), new Piece("barrel", 0, ""));
        assertEquals(List.of(), plan(Set.of(at(0)), EAST, false).lost(Piece.PALETTE));
    }

    @Test
    void whatIsAddedRemovedAndReplacedIsCounted() {
        ground.set(at(0), PLANKS);
        ground.set(at(1), PLANKS);
        ground.set(at(2), CHEST);
        ground.set(at(3), STONE);
        ChangeSet<Piece> changes = plan(Set.of(at(0), at(1), at(2)), Motion.NONE.moved(new Cell(2, 0, 0)), false);
        assertEquals(2, changes.count(Piece.PALETTE).get(Kind.REMOVED));
        assertEquals(2, changes.count(Piece.PALETTE).get(Kind.REPLACED));
        assertEquals(1, changes.count(Piece.PALETTE).get(Kind.ADDED));
    }

    /** Two chests which hold the same: the one which moved over the other must not come back twice. */
    @Test
    void aChestOnOneLikeItIsAMove() {
        ground.set(at(0), CHEST);
        ground.set(at(1), CHEST);
        ChangeSet<Piece> done = plan(Set.of(at(0)), EAST, false);
        ground.apply(done);
        ground.set(at(1), new Piece("chest", 0, "nothing left"));
        ground.apply(done.undone(Piece.PALETTE, ground::get));
        assertEquals(Map.of(at(0), new Piece("chest", 0, "nothing left"), at(1), CHEST), ground.copy());
    }

    /** Barrels in a row, all empty: each one is on the place of another, and is still itself. */
    @Test
    void anEmptyBarrelOnAnotherIsAMove() {
        for (int x = 0; x < 3; x++)
            ground.set(at(x), new Piece("barrel", 0, ""));
        ChangeSet<Piece> done = plan(Set.of(at(0), at(1), at(2)), EAST, false);
        ground.apply(done);
        for (int x = 1; x <= 3; x++)
            ground.set(at(x), new Piece("barrel", 0, x + " apples"));
        ChangeSet<Piece> undone = done.undone(Piece.PALETTE, ground::get);
        assertEquals(List.of(), undone.lost(Piece.PALETTE));
        ground.apply(undone);
        assertEquals(Map.of(at(0), new Piece("barrel", 0, "1 apples"), at(1), new Piece("barrel", 0, "2 apples"), at(2),
                new Piece("barrel", 0, "3 apples")), ground.copy());
    }

    /** Another block in place of the chest: its items do not fit in, and are told. */
    @Test
    void whatDoesNotComeBackIsTold() {
        ground.set(at(0), CHEST);
        ChangeSet<Piece> done = plan(Set.of(at(0)), EAST, false);
        ground.apply(done);
        Piece barrel = new Piece("barrel", 0, "10 apples");
        ground.set(at(1), barrel);
        ChangeSet<Piece> undone = done.undone(Piece.PALETTE, ground::get);
        assertEquals(List.of(at(1)), undone.lost(Piece.PALETTE));
        ground.apply(undone);
        assertEquals(Map.of(at(0), new Piece("chest", 0, "")), ground.copy());
        ground.apply(undone.undone(Piece.PALETTE, ground::get));
        assertEquals(Map.of(at(1), barrel), ground.copy());
    }

    @Test
    void aCopyOnItselfIsNotAChange() {
        ground.set(at(0), CHEST);
        ground.set(at(1), PLANKS);
        assertEquals(Map.of(), plan(Set.of(at(0), at(1)), Motion.NONE, true).changes());
        // The middle one is its own copy: it only turns, with all it holds
        ChangeSet<Piece> turned = plan(Set.of(at(0), at(1)), Motion.NONE.turned(1), true);
        assertEquals(List.of(), turned.lost(Piece.PALETTE));
        ground.apply(turned);
        assertEquals(new Piece("chest", 1, "3 diamonds"), ground.get(at(0)));
        ground.apply(turned.undone(Piece.PALETTE, ground::get));
        assertEquals(CHEST, ground.get(at(0)));
    }

    @Test
    void theSameBlocksAreAlike() {
        ground.set(at(0), CHEST);
        ChangeSet<Piece> changes = plan(Set.of(at(0)), EAST, false);
        ground.set(at(0), new Piece("chest", 2, "1 diamond"));
        assertTrue(changes.isLike(plan(Set.of(at(0)), EAST, false), Piece.PALETTE, false));
        // Another block there, another one covered, and one more
        ground.set(at(0), STONE);
        assertFalse(changes.isLike(plan(Set.of(at(0)), EAST, false), Piece.PALETTE, false));
        ground.set(at(0), CHEST);
        ground.set(at(1), STONE);
        assertFalse(changes.isLike(plan(Set.of(at(0)), EAST, false), Piece.PALETTE, false));
        ground.set(at(1), Piece.AIR);
        ground.set(at(5), STONE);
        ChangeSet<Piece> more = plan(Set.of(at(0), at(5)), EAST, false);
        assertFalse(changes.isLike(more, Piece.PALETTE, false));
        assertFalse(more.isLike(changes, Piece.PALETTE, false));
    }

    @Test
    void aMachineReachesTwelveBlocks() {
        Cell piston = new Cell(5, 40, -7);
        ground.set(piston, Piece.of("piston"));
        Predicate<Cell> isReached = plan(Set.of(piston), Motion.NONE.moved(new Cell(0, 500, 0)), false)
                .reachOfMachines(Piece.PALETTE);
        for (Cell side : List.of(new Cell(1, 0, 0), new Cell(0, 1, 0), new Cell(0, 0, 1)))
            for (int way : List.of(1, -1)) {
                int far = 12 * way;
                assertTrue(isReached.test(piston.plus(new Cell(side.x() * far, side.y() * far, side.z() * far))),
                        "Near " + side);
                int more = 13 * way;
                assertFalse(isReached.test(piston.plus(new Cell(side.x() * more, side.y() * more, side.z() * more))),
                        "Too far " + side);
            }
        assertTrue(isReached.test(new Cell(5, 528, -7)) && isReached.test(new Cell(5, 552, -7)), "Where it arrives");
        assertFalse(isReached.test(new Cell(5, 527, -7)) || isReached.test(new Cell(5, 553, -7)), "Too far there");
    }

    /** A machine pushes its blocks again and again. What somebody else builds is not like that. */
    @Test
    void whatAMachinePushesIsLikeBefore() {
        Set<Cell> chosen = Set.of(at(0), at(1), at(2), at(40));
        ground.set(at(0), new Piece("piston", 0, "planks"));
        ground.set(at(1), STONE);
        Motion far = Motion.NONE.moved(new Cell(0, 50, 0));
        ChangeSet<Piece> changes = plan(chosen, far, false);
        ground.set(at(1), Piece.AIR);
        ground.set(at(2), STONE);
        assertTrue(changes.isLike(plan(chosen, far, false), Piece.PALETTE, false));
        // Too far away for the piston
        ground.set(at(40), STONE);
        assertFalse(changes.isLike(plan(chosen, far, false), Piece.PALETTE, false));
        ground.set(at(40), Piece.AIR);
        // Where the building arrives
        ground.set(new Cell(2, 50, 0), PLANKS);
        assertFalse(changes.isLike(plan(chosen, far, false), Piece.PALETTE, false));
        ground.set(new Cell(2, 50, 0), Piece.AIR);
        // To go back, nothing tells where it came from
        ground.apply(changes);
        ChangeSet<Piece> back = changes.undone(Piece.PALETTE, ground::get);
        ground.set(new Cell(1, 50, 0), Piece.AIR);
        assertTrue(back.isLike(changes.undone(Piece.PALETTE, ground::get), Piece.PALETTE, true));
        ground.set(new Cell(1, 50, 0), PLANKS);
        assertTrue(back.isLike(changes.undone(Piece.PALETTE, ground::get), Piece.PALETTE, true), "Pushed before");
        ground.set(new Cell(1, 50, 0), CHEST);
        assertFalse(back.isLike(changes.undone(Piece.PALETTE, ground::get), Piece.PALETTE, true));
    }

    /** A large machine changes in many places at once: the server cannot look at every block for each of them. */
    @Test
    void manyMachinesAreComparedAtOnce() {
        Map<Cell, ChangeSet.Change<Piece>> one = new HashMap<>();
        Map<Cell, ChangeSet.Change<Piece>> other = new HashMap<>();
        for (int i = 0; i < 100_000; i++) {
            Cell cell = new Cell(i % 100, i / 10_000, i / 100 % 100);
            Piece block = i % 10 == 0 ? Piece.of("piston") : STONE;
            boolean isPushed = i % 5 == 1;
            one.put(cell, new ChangeSet.Change<>(isPushed ? PLANKS : block, block, null));
            other.put(cell, new ChangeSet.Change<>(isPushed ? CHEST : block, block, null));
        }
        // The only ones of their kind
        for (Piece rare : List.of(PLANKS, CHEST))
            for (Map<Cell, ChangeSet.Change<Piece>> all : List.of(one, other))
                all.put(new Cell(rare == CHEST ? 100 : 101, 0, 0), new ChangeSet.Change<>(rare, rare, null));
        ChangeSet<Piece> changes = new ChangeSet<>(one);
        assertTrue(assertTimeoutPreemptively(Duration.ofSeconds(2),
                () -> changes.isLike(new ChangeSet<>(other), Piece.PALETTE, true)));
    }

    @Property
    void undoGivesTheWorldBack(@ForAll("worlds") Map<Cell, Piece> world, @ForAll("cells") Set<Cell> selected,
            @ForAll("motions") Motion motion, @ForAll boolean isCopy) {
        Ground here = new Ground();
        world.forEach(here::set);
        Map<Cell, Piece> before = here.copy();
        ChangeSet<Piece> done = Planner.plan(selected, Cell.ZERO, motion, isCopy, Piece.PALETTE, here::get, null);
        here.apply(done);
        Map<Cell, Piece> after = here.copy();
        ChangeSet<Piece> undone = done.undone(Piece.PALETTE, here::get);
        here.apply(undone);
        assertEquals(before, here.copy());
        here.apply(undone.undone(Piece.PALETTE, here::get));
        assertEquals(after, here.copy());
    }

    /** Players go on living there between a change and its way back. */
    @Property
    void nothingIsLostUntoldNorDoubled(@ForAll("worlds") Map<Cell, Piece> world, @ForAll("cells") Set<Cell> selected,
            @ForAll("motions") Motion motion, @ForAll boolean isCopy, @ForAll("worlds") Map<Cell, Piece> since) {
        Ground here = new Ground();
        world.forEach(here::set);
        ChangeSet<Piece> done = Planner.plan(selected, Cell.ZERO, motion, isCopy, Piece.PALETTE, here::get, null);
        here.apply(done);
        since.forEach(here::set);
        // Each item is the only one of its kind
        for (Map.Entry<Cell, Piece> one : here.copy().entrySet())
            if (Piece.PALETTE.canHold(one.getValue()))
                here.set(one.getKey(), new Piece(one.getValue().name(), one.getValue().facing(), "" + one.getKey()));
        Map<Cell, Piece> before = here.copy();

        ChangeSet<Piece> undone = done.undone(Piece.PALETTE, here::get);
        List<Cell> lost = undone.lost(Piece.PALETTE);
        here.apply(undone);
        before.forEach((cell, piece) -> {
            if (!Piece.PALETTE.canHold(piece))
                return;
            long times = here.copy().values().stream().filter(now -> now.items().equals(piece.items())).count();
            assertEquals(lost.contains(cell) ? 0 : 1, times, () -> piece + " at " + cell);
        });
        here.apply(undone.undone(Piece.PALETTE, here::get));
        assertEquals(before, here.copy());
    }

    @Property
    void aMoveLosesAndAddsNothingButWhatItCovers(@ForAll("worlds") Map<Cell, Piece> world,
            @ForAll("cells") Set<Cell> selected, @ForAll("motions") Motion motion) {
        Ground here = new Ground();
        world.forEach(here::set);
        ChangeSet<Piece> done = Planner.plan(selected, Cell.ZERO, motion, false, Piece.PALETTE, here::get, null);
        for (Cell cell : selected)
            if (!Piece.PALETTE.isAir(here.get(cell))) {
                Cell target = motion.apply(cell, Cell.ZERO);
                Piece wanted = Piece.PALETTE.turned(here.get(cell), motion);
                assertEquals(wanted,
                        done.changes().containsKey(target) ? done.changes().get(target).after() : here.get(target));
            }
        for (Cell cell : done.changes().keySet())
            assertTrue(selected.contains(cell)
                    || selected.stream().anyMatch(from -> motion.apply(from, Cell.ZERO).equals(cell)));
        // Nothing for nothing, but for a chest which comes from elsewhere on one like it
        done.changes().forEach((cell, change) -> {
            if (change.before().equals(change.after()))
                assertTrue(
                        change.from() != null && !change.from().equals(cell) && Piece.PALETTE.canHold(change.after()),
                        () -> change + " at " + cell);
        });
    }

    @Property
    void fourTurnsOfABuildingGiveItBack(@ForAll("worlds") Map<Cell, Piece> world) {
        Ground here = new Ground();
        world.forEach(here::set);
        Map<Cell, Piece> before = here.copy();
        Set<Cell> selected = new HashSet<>(before.keySet());
        for (int i = 0; i < 4; i++) {
            here.apply(Planner.plan(selected, Cell.ZERO, Motion.NONE.turned(1), false, Piece.PALETTE, here::get, null));
            selected = new HashSet<>(here.copy().keySet());
        }
        assertEquals(before, here.copy());
    }

    @Provide
    Arbitrary<Set<Cell>> cells() {
        return cell().set().ofMaxSize(20);
    }

    @Provide
    Arbitrary<Map<Cell, Piece>> worlds() {
        Arbitrary<Piece> piece = Combinators.combine(Arbitraries.of("planks", "stone", "chest"),
                Arbitraries.integers().between(0, 3), Arbitraries.of("", "3 diamonds", "bread")).as(Piece::new);
        return Arbitraries.maps(cell(), piece).ofMaxSize(25);
    }

    @Provide
    Arbitrary<Motion> motions() {
        return Combinators.combine(Arbitraries.integers().between(0, 3), Arbitraries.of(true, false), cell())
                .as(Motion::new);
    }

    private static Arbitrary<Cell> cell() {
        Arbitrary<Integer> number = Arbitraries.integers().between(-2, 2);
        return Combinators.combine(number, number, number).as(Cell::new);
    }
}
