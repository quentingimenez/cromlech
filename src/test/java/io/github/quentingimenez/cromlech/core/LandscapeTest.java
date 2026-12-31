/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntBinaryOperator;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;
import org.junit.jupiter.api.Test;

class LandscapeTest {
    private static final Piece GRASS = Piece.of("grass");
    private static final Piece DIRT = Piece.of("dirt");
    private static final Piece STONE = Piece.of("stone");
    private static final Piece SAND = Piece.of("sand");
    private static final Piece PATH = Piece.of("path");
    private static final Piece FLOWER = Piece.of("flower");
    private static final Piece PLANKS = Piece.of("planks");
    private static final Piece SLAB = Piece.of("slab");
    private static final Piece LEAVES = Piece.of("leaves");
    private static final Piece WATER = Piece.of("water");
    private static final Piece KELP = Piece.of("kelp");
    private static final Set<Piece> LAND = Set.of(GRASS, DIRT, STONE, SAND);
    private static final Soil<Piece> SOIL = new Soil<>() {
        @Override
        public boolean isNatural(Piece piece) {
            return LAND.contains(piece) || piece.name().equals("snowy grass");
        }

        @Override
        public boolean isWorked(Piece piece) {
            return piece.equals(PATH);
        }

        @Override
        public boolean isOpen(Piece piece) {
            return piece.equals(Piece.AIR) || piece.equals(WATER) || piece.equals(KELP);
        }

        @Override
        public boolean givesWay(Piece piece) {
            return this.isOpen(piece) || piece.equals(FLOWER);
        }

        @Override
        public Piece liquid(Piece piece) {
            return piece.equals(WATER) || piece.equals(KELP) ? WATER : null;
        }

        @Override
        public boolean holds(Piece piece) {
            return this.covers(piece) && !piece.equals(SLAB);
        }

        @Override
        public boolean covers(Piece piece) {
            return !this.givesWay(piece) && !piece.equals(LEAVES);
        }

        @Override
        public Piece bare(Piece piece) {
            return piece.name().equals("snowy grass") ? GRASS : piece;
        }
    };
    private static final int FAR = 24;

    private final Ground ground = new Ground();

    /** Grass, two layers of dirt, then stone. */
    private void land(IntBinaryOperator height) {
        for (int x = -8; x <= FAR + 12; x++)
            for (int z = -8; z <= 12; z++) {
                int top = height.applyAsInt(x, z);
                for (int y = top - 12; y <= top; y++)
                    ground.set(new Cell(x, y, z), y == top ? GRASS : y >= top - 2 ? DIRT : STONE);
            }
    }

    /** A block of planks from one corner to the other, with a room inside. */
    private Set<Cell> house(int bottom, int top) {
        Set<Cell> cells = new HashSet<>();
        for (int x = 0; x < 5; x++)
            for (int z = 0; z < 5; z++)
                for (int y = bottom; y <= top; y++) {
                    Cell cell = new Cell(x, y, z);
                    boolean isInside = x > 0 && x < 4 && z > 0 && z < 4 && y > bottom && y < top;
                    ground.set(cell, isInside ? Piece.AIR : PLANKS);
                    cells.add(cell);
                }
        return cells;
    }

    private ChangeSet<Piece> go(Set<Cell> selected, Motion motion, boolean isCopy) {
        ChangeSet<Piece> changes = Planner.plan(selected, Cell.ZERO, motion, isCopy, Piece.PALETTE, ground::get, SOIL);
        ground.apply(changes);
        return changes;
    }

    private static Motion by(int x, int y, int z) {
        return Motion.NONE.moved(new Cell(x, y, z));
    }

    private void assertColumn(int x, int z, int top, Piece... down) {
        for (int i = 0; i < down.length; i++)
            assertEquals(down[i], ground.get(new Cell(x, top - i, z)), x + " " + (top - i) + " " + z);
    }

    @Test
    void theHoleIsLikeTheLandAround() {
        this.land((x, z) -> 0);
        Map<Cell, Piece> before = ground.copy();
        // A cellar of four layers, its room included
        go(this.house(-4, 5), by(FAR, 0, 0), false);
        for (Map.Entry<Cell, Piece> one : before.entrySet())
            if (one.getKey().x() < FAR)
                assertEquals(one.getValue(), ground.get(one.getKey()), "At " + one.getKey());
        for (int y = 1; y <= 5; y++)
            assertEquals(Piece.AIR, ground.get(new Cell(2, y, 2)));
        // The room of the cellar is still one, there
        assertEquals(Piece.AIR, ground.get(new Cell(FAR + 2, -2, 2)));
    }

    @Test
    void withoutItTheHoleStays() {
        this.land((x, z) -> 0);
        ChangeSet<Piece> changes = Planner.plan(this.house(0, 3), Cell.ZERO, by(FAR, 0, 0), false, Piece.PALETTE,
                ground::get, null);
        assertEquals(Piece.AIR, changes.changes().get(new Cell(2, 0, 2)).after());
    }

    @Test
    void aSlopeGoesOnWithoutAStep() {
        this.land((x, z) -> Math.floorDiv(x, 2));
        go(this.house(-3, 8), by(FAR, 0, 0), false);
        for (int z = 0; z < 5; z++)
            for (int x = -1; x < 5; x++) {
                int step = this.top(x + 1, z) - this.top(x, z);
                assertTrue(step >= 0 && step <= 1, "From " + this.top(x, z) + " to " + this.top(x + 1, z));
            }
        assertColumn(2, 2, 1, GRASS, DIRT, DIRT, STONE);
    }

    private int top(int x, int z) {
        for (int y = 70; y > -20; y--)
            if (SOIL.isNatural(ground.get(new Cell(x, y, z))))
                return y;
        throw new AssertionError("No ground at " + x + " " + z);
    }

    /** All the place of the house. */
    private void assertFlat(int height, String where) {
        for (int x = 0; x < 5; x++)
            for (int z = 0; z < 5; z++)
                assertEquals(height, this.top(x, z), where + ", at " + x + " " + z);
    }

    @Test
    void aCliffNextToItIsNotItsGround() {
        this.land((x, z) -> x > 4 ? 9 : 0);
        go(this.house(0, 9), by(0, 20, 0), false);
        for (int x = 0; x < 5; x++)
            assertEquals(0, this.top(x, 2), "At " + x);
    }

    @Test
    void fourBlocksHigherItIsStillAHill() {
        for (int step = 4; step <= 5; step++) {
            int cliff = 60 + step;
            ground.pieces.clear();
            this.land((x, z) -> x > 4 ? cliff : 60);
            go(this.house(60, 69), by(0, 20, 0), false);
            assertEquals(step == 4, this.top(4, 2) > 60, "A step of " + step + " gives " + this.top(4, 2));
            assertEquals(60, this.top(0, 2));
        }
    }

    @Test
    void aCellarUnderTheGrassIsFilled() {
        this.land((x, z) -> 0);
        Map<Cell, Piece> before = ground.copy();
        for (int top : new int[]{-1, -3, -8}) {
            go(this.house(top - 3, top), by(FAR, 0, 0), false);
            before.forEach((cell, piece) -> {
                if (cell.x() < FAR)
                    assertEquals(piece, ground.get(cell), "Under " + top + ", at " + cell);
            });
        }
    }

    @Test
    void aFloorLevelWithTheGroundIsFilled() {
        this.land((x, z) -> 0);
        go(this.house(-3, 0), by(FAR, 0, 0), false);
        assertColumn(2, 2, 0, GRASS, DIRT, DIRT, STONE);
    }

    /** Bricks which lie over a small cave next to it: the land is at their level, not down there. */
    @Test
    void aCaveUnderAFloorIsNotTheLand() {
        // Slabs, stairs and logs too: one walks on them, but ground would not lie there
        for (Piece floor : new Piece[]{PLANKS, SLAB})
            for (int depth : new int[]{2, 3, 4}) {
                ground.pieces.clear();
                this.land((x, z) -> 0);
                for (int z = 1; z <= 3; z++)
                    ground.set(new Cell(5, 0, z), floor);
                for (int y = 1; y < depth; y++)
                    ground.set(new Cell(5, -y, 2), Piece.AIR);
                go(this.house(0, 3), by(FAR, 0, 0), false);
                this.assertFlat(0, "Next to a cave of " + (depth - 1) + " under " + floor.name());
            }
    }

    /** What is built higher hides nothing: the land goes on under a roof, also down a slope. */
    @Test
    void theLandUnderARoofIsStillTheLand() {
        this.land((x, z) -> x > 4 ? 0 : 2);
        for (int x = 5; x <= 8; x++)
            for (int z = -4; z <= 8; z++)
                ground.set(new Cell(x, 3, z), PLANKS);
        go(this.house(0, 5), by(FAR, 0, 0), false);
        assertTrue(this.top(4, 2) <= 1, "At " + this.top(4, 2));
    }

    /** One block of grass between it and the water, which is two blocks lower. */
    @Test
    void theBankOfACanalIsNotAWall() {
        this.land((x, z) -> x > 5 ? -2 : 0);
        for (int x = 6; x <= 12; x++)
            for (int z = -8; z <= 12; z++) {
                ground.set(new Cell(x, -2, z), SAND);
                ground.set(new Cell(x, -1, z), WATER);
            }
        go(this.house(0, 3), by(0, 40, 0), false);
        this.assertFlat(0, "Next to a canal");
    }

    /** Its floor is a step or two higher than the grass, and the wall between them stands right next to the hole. */
    @Test
    void theCellarOfTheNextHouseIsNotTheLand() {
        for (int floor = 1; floor <= 2; floor++)
            for (int depth = 1; depth <= 4; depth++) {
                ground.pieces.clear();
                this.land((x, z) -> 0);
                for (int x = 5; x <= 12; x++)
                    for (int z = -8; z <= 12; z++)
                        for (int y = -depth; y <= 5; y++)
                            ground.set(new Cell(x, y, z), x == 5 || y == floor || y == 5 ? PLANKS : Piece.AIR);
                go(this.house(0, 3), by(0, 40, 0), false);
                this.assertFlat(0, "Next to a cellar of " + depth + " under a floor at " + floor);
            }
    }

    /** Wherever it is around the hole, under the sky, under a pavement or under a low floor. */
    @Test
    void oneColumnOfLandIsEnough() {
        for (int x = -Landscape.AROUND; x <= Landscape.AROUND; x++)
            for (int z = -Landscape.AROUND; z <= Landscape.AROUND; z++)
                for (Map<Integer, Piece> column : List.of(Map.of(0, DIRT), Map.of(0, PLANKS),
                        Map.of(0, DIRT, 2, PLANKS))) {
                    if (x == 0 && z == 0)
                        continue;
                    ground.pieces.clear();
                    for (int y = -12; y < 0; y++)
                        ground.set(new Cell(x, y, z), DIRT);
                    for (Map.Entry<Integer, Piece> one : column.entrySet())
                        ground.set(new Cell(x, one.getKey(), z), one.getValue());
                    Cell post = new Cell(0, 0, 0);
                    ground.set(post, PLANKS);
                    go(Set.of(post), by(0, 40, 0), false);
                    assertEquals(DIRT, ground.get(post), "Land only at " + x + " " + z + ": " + column);
                }
    }

    /** Most of what is around is a floor over a cellar: the little grass there is tells how high the land is. */
    @Test
    void aFewBlocksUnderTheSkyAreWorthMoreThanManyCaves() {
        this.land((x, z) -> 0);
        for (int x = -8; x <= 12; x++)
            for (int z = -1; z <= 12; z++)
                for (int y = -2; y <= 0; y++)
                    ground.set(new Cell(x, y, z), y == 0 ? PLANKS : Piece.AIR);
        go(this.house(0, 3), by(0, 40, 0), false);
        this.assertFlat(0, "Over cellars");
    }

    /** A stall under the roof of a market, on a terrace: the lower land next to it is the only one under the sky. */
    @Test
    void theFloorOfAHallIsTheLand() {
        this.land((x, z) -> x < -1 ? -5 : 0);
        for (int x = -1; x <= 12; x++)
            for (int z = -8; z <= 12; z++)
                ground.set(new Cell(x, 8, z), PLANKS);
        go(this.house(0, 3), by(0, 40, 0), false);
        this.assertFlat(0, "In a hall");
    }

    /** The leaves of a tree, or a roof, reach over lower land: nothing was in it there. */
    @Test
    void theLandUnderTheEdgeOfATreeStaysAsItIs() {
        for (int step = 1; step <= 6; step++)
            for (int bottom = 0; bottom <= 1; bottom++)
                for (Piece edge : new Piece[]{LEAVES, PLANKS}) {
                    ground.pieces.clear();
                    int low = -step;
                    this.land((x, z) -> x < 3 ? 0 : low);
                    Set<Cell> tree = new HashSet<>();
                    for (int x = 0; x < 5; x++)
                        for (int z = 0; z < 5; z++)
                            for (int y = bottom; y <= 7; y++) {
                                tree.add(new Cell(x, y, z));
                                if (y == 6)
                                    ground.set(new Cell(x, y, z), edge);
                            }
                    for (int y = 1; y < 6; y++)
                        ground.set(new Cell(1, y, 2), PLANKS);
                    go(tree, by(0, 100, 0), false);
                    for (int z = 0; z < 5; z++) {
                        String where = "A step of " + step + ", from " + bottom + ", under " + edge.name();
                        assertEquals(low, this.top(3, z), where);
                        assertEquals(low, this.top(4, z), where);
                    }
                }
    }

    /** A ditch under the leaves, or a sunken way under the edge of a roof. */
    @Test
    void aDitchUnderTheEdgeOfATreeStaysOpen() {
        for (int depth = 1; depth <= 2; depth++) {
            ground.pieces.clear();
            int ditch = -depth;
            this.land((x, z) -> x == 3 && z > 0 && z < 4 ? ditch : 0);
            Set<Cell> tree = new HashSet<>();
            for (int x = 0; x < 5; x++)
                for (int z = 0; z < 5; z++)
                    for (int y = 1 - depth; y <= 7; y++) {
                        Cell cell = new Cell(x, y, z);
                        if (y > 0 || x == 3 && z > 0 && z < 4)
                            tree.add(cell);
                        if (y == 6)
                            ground.set(cell, LEAVES);
                    }
            ground.set(new Cell(1, 1, 2), PLANKS);
            go(tree, by(0, 100, 0), false);
            for (int z = 1; z < 4; z++)
                assertEquals(ditch, this.top(3, z), "A ditch of " + depth);
        }
    }

    /** A cellar whose floor is not chosen, open to the outside through a hole in the floor over it. */
    @Test
    void aShaftUnderTheHouseIsFilled() {
        this.land((x, z) -> 0);
        Set<Cell> house = this.house(1, 6);
        for (int x = 0; x < 5; x++)
            for (int z = 0; z < 5; z++)
                for (int y = -4; y <= 0; y++) {
                    house.add(new Cell(x, y, z));
                    ground.set(new Cell(x, y, z), Piece.AIR);
                }
        ground.set(new Cell(2, 1, 2), Piece.AIR);
        ground.set(new Cell(0, 2, 2), Piece.AIR);
        go(house, by(0, 40, 0), false);
        this.assertFlat(0, "Over a cellar");
    }

    /** Its floor is one step higher than the grass, and its door is open: the air under it does not leave. */
    @Test
    void aLowCellarUnderTheHouseIsFilled() {
        this.land((x, z) -> 0);
        Set<Cell> house = this.house(1, 6);
        for (int x = 0; x < 5; x++)
            for (int z = 0; z < 5; z++)
                for (int y = -1; y <= 0; y++) {
                    house.add(new Cell(x, y, z));
                    ground.set(new Cell(x, y, z), Piece.AIR);
                }
        ground.set(new Cell(2, 1, 2), SLAB);
        ground.set(new Cell(1, 1, 2), Piece.AIR);
        ground.set(new Cell(0, 2, 2), Piece.AIR);
        go(house, by(0, 100, 0), false);
        this.assertFlat(0, "Over a cellar");
    }

    /** Its water leaves too: the bottom was seen, but it is not how the land was. */
    @Test
    void aPoolWhichLeavesIsFilled() {
        this.land((x, z) -> 0);
        Set<Cell> pool = new HashSet<>();
        for (int x = 0; x < 5; x++)
            for (int z = 0; z < 5; z++)
                for (int y = -1; y <= 0; y++) {
                    ground.set(new Cell(x, y, z), WATER);
                    pool.add(new Cell(x, y, z));
                }
        go(pool, by(0, 100, 0), false);
        this.assertFlat(0, "A pool");
    }

    /** No grass as far as one looks: what is under the pavement tells what to put, and its top how high. */
    @Test
    void theHoleInAPavedSquareIsFilled() {
        for (int bottom : new int[]{0, -2}) {
            ground.pieces.clear();
            this.land((x, z) -> 0);
            for (int x = -8; x <= 12; x++)
                for (int z = -8; z <= 12; z++)
                    ground.set(new Cell(x, 0, z), PLANKS);
            go(this.house(bottom, 3), by(0, 100, 0), false);
            assertColumn(2, 2, 1, Piece.AIR, DIRT, DIRT, DIRT, STONE);
            assertColumn(0, 0, 1, Piece.AIR, DIRT, DIRT);
        }
    }

    @Test
    void theHoleInAFieldIsFilled() {
        for (Piece crop : new Piece[]{Piece.AIR, SLAB}) {
            ground.pieces.clear();
            this.land((x, z) -> 0);
            for (int x = -8; x <= 12; x++)
                for (int z = -8; z <= 12; z++) {
                    ground.set(new Cell(x, 0, z), PATH);
                    ground.set(new Cell(x, 1, z), crop);
                }
            go(this.house(0, 3), by(0, 100, 0), false);
            assertColumn(2, 2, 1, Piece.AIR, DIRT, DIRT);
        }
    }

    /** The floor of a room next to it is no pavement: nobody knows how high the land is. */
    @Test
    void theFloorOfTheNextHouseIsNotAPavement() {
        this.land((x, z) -> 0);
        for (int x = -8; x <= 12; x++)
            for (int z = -8; z <= 12; z++) {
                ground.set(new Cell(x, 1, z), PLANKS);
                ground.set(new Cell(x, 5, z), PLANKS);
            }
        Set<Cell> house = this.house(1, 3);
        go(house, by(0, 100, 0), false);
        house.forEach(cell -> assertEquals(Piece.AIR, ground.get(cell), "At " + cell));
    }

    /** Large enough for the middle to be far from all that is known. */
    @Test
    void aLargeHoleIsFilledToo() {
        for (int x = -6; x < 40; x++)
            for (int z = -6; z < 40; z++)
                for (int y = 30; y <= 60 + x / 8; y++)
                    ground.set(new Cell(x, y, z), DIRT);
        Set<Cell> all = new HashSet<>();
        for (int x = 0; x < 34; x++)
            for (int z = 0; z < 34; z++)
                for (int y = 55; y <= 66; y++)
                    all.add(new Cell(x, y, z));
        go(all, by(0, 40, 0), false);
        for (int x = 0; x < 34; x++)
            for (int z = 0; z < 34; z++)
                assertTrue(Math.abs(this.heightAt(x, z) - (60 + x / 8)) <= 1,
                        "At " + x + " " + z + ": " + this.heightAt(x, z));
    }

    private int heightAt(int x, int z) {
        for (int y = 80; y > 30; y--)
            if (ground.get(new Cell(x, y, z)).equals(DIRT))
                return y;
        throw new AssertionError("No ground at " + x + " " + z);
    }

    @Test
    void aPathTellsHowHighTheGroundIs() {
        this.land((x, z) -> 0);
        for (int x = -3; x < 8; x++)
            for (int z = -3; z < 8; z++)
                ground.set(new Cell(x, 0, z), z == 7 ? SAND : PATH);
        go(this.house(0, 3), by(FAR, 0, 0), false);
        assertColumn(0, 0, 1, Piece.AIR, SAND, DIRT);
        assertColumn(4, 4, 1, Piece.AIR, SAND, DIRT);
    }

    @Test
    void theNeighboursAndTheFlowersAreNotTheGround() {
        this.land((x, z) -> 0);
        for (int z = -3; z < 8; z++) {
            // A stone wall on a floor, and flowers
            ground.set(new Cell(-1, 0, z), PLANKS);
            ground.set(new Cell(-1, 1, z), STONE);
            ground.set(new Cell(-1, 2, z), PLANKS);
            ground.set(new Cell(5, 1, z), FLOWER);
        }
        go(this.house(0, 3), by(FAR, 0, 0), false);
        for (int x = 0; x < 5; x++)
            assertColumn(x, 2, 1, Piece.AIR, GRASS, DIRT);
    }

    @Test
    void theNearestGroundIsTheModel() {
        this.land((x, z) -> 0);
        for (int z = -8; z <= 12; z++)
            for (int x = 3; x < 12; x++)
                ground.set(new Cell(x, 0, z), SAND);
        go(this.house(0, 3), by(FAR, 0, 0), false);
        assertColumn(0, 2, 0, GRASS);
        assertColumn(4, 2, 0, SAND);
    }

    @Test
    void grassUnderSnowIsBareWithoutIt() {
        this.land((x, z) -> 0);
        for (int x = -8; x < 12; x++)
            for (int z = -8; z <= 12; z++)
                ground.set(new Cell(x, 0, z), Piece.of("snowy grass"));
        go(this.house(0, 3), by(FAR, 0, 0), false);
        assertColumn(2, 2, 0, GRASS);
    }

    @Test
    void withoutLandAroundNothingIsMadeUp() {
        Set<Cell> house = this.house(0, 3);
        go(house, by(FAR, 0, 0), false);
        house.forEach(cell -> assertEquals(Piece.AIR, ground.get(cell)));
    }

    @Test
    void aBuildingWhichMovesALittleKeepsItsRooms() {
        this.land((x, z) -> 0);
        go(this.house(-4, 5), by(1, 0, 0), false);
        assertColumn(0, 2, 0, GRASS, DIRT, DIRT, STONE, STONE);
        for (int y = -3; y < 5; y++)
            assertEquals(Piece.AIR, ground.get(new Cell(3, y, 2)), "The room is full");
        // Moved up, what is left under it is out of the light
        ground.pieces.clear();
        this.land((x, z) -> 0);
        go(this.house(-1, 3), by(0, 1, 0), false);
        assertColumn(2, 2, 0, PLANKS, DIRT);
        ground.pieces.clear();
        this.land((x, z) -> 0);
        go(this.house(0, 3), by(0, 1, 0), false);
        assertColumn(2, 2, 1, PLANKS, DIRT, DIRT, DIRT, STONE);
    }

    @Test
    void theGroundHoldsItUp() {
        this.land((x, z) -> x < FAR + 2 ? 0 : -5);
        go(this.house(0, 3), by(FAR, 0, 0), false);
        assertColumn(FAR + 1, 2, 0, PLANKS, DIRT);
        assertColumn(FAR + 2, 2, 0, PLANKS, DIRT, DIRT, DIRT, DIRT, GRASS);
        assertEquals(Piece.AIR, ground.get(new Cell(FAR + 5, -1, 2)));
    }

    @Test
    void aCopyLeavesItsGroundAndIsHeldUpToo() {
        this.land((x, z) -> x < 12 ? 0 : -3);
        Set<Cell> house = this.house(0, 3);
        ChangeSet<Piece> changes = go(house, by(FAR, 0, 0), true);
        assertTrue(changes.changes().keySet().stream().allMatch(cell -> cell.x() >= FAR));
        assertColumn(FAR, 0, 0, PLANKS, DIRT, DIRT, GRASS);
    }

    @Test
    void theEdgeOfARoofHasNoPillar() {
        this.land((x, z) -> x < 12 ? 0 : -3);
        Set<Cell> house = this.house(1, 4);
        Cell edge = new Cell(5, 4, 2);
        ground.set(edge, PLANKS);
        house.add(edge);
        go(house, by(FAR, 0, 0), false);
        assertColumn(FAR + 4, 2, 1, PLANKS, DIRT, DIRT, DIRT, GRASS);
        assertColumn(FAR + 5, 2, 4, PLANKS, Piece.AIR, Piece.AIR);
        assertEquals(GRASS, ground.get(new Cell(FAR + 5, -3, 2)));
    }

    @Test
    void overADeepPlaceItStaysInTheAir() {
        this.land((x, z) -> x < 12 ? 0 : -14);
        go(this.house(0, 3), by(FAR, 0, 0), false);
        assertColumn(FAR, 0, 0, PLANKS, Piece.AIR);
        ground.pieces.clear();
        this.land((x, z) -> x < 12 ? 0 : -14);
        go(this.house(0, 3), by(FAR, -1, 0), false);
        assertColumn(FAR, 0, -1, PLANKS, DIRT);
    }

    @Test
    void onAFloorItIsHeldUpByTheLandItComesFrom() {
        this.land((x, z) -> x < 12 ? 0 : -40);
        for (int x = FAR; x < FAR + 5; x++)
            for (int z = 0; z < 5; z++)
                ground.set(new Cell(x, -3, z), PLANKS);
        go(this.house(1, 4), by(FAR, 0, 0), false);
        assertColumn(FAR, 0, 1, PLANKS, DIRT, DIRT, DIRT, PLANKS);
    }

    /** The land is beyond another part of the same building. */
    @Test
    void aPostInsideAFenceIsMendedToo() {
        this.land((x, z) -> 0);
        Set<Cell> chosen = new HashSet<>();
        for (int x = -2; x <= 2; x++)
            for (int z = -2; z <= 2; z++) {
                ground.set(new Cell(x, 0, z), PLANKS);
                if (Math.max(Math.abs(x), Math.abs(z)) == 1)
                    continue;
                for (int y = 0; y <= 3; y++) {
                    ground.set(new Cell(x, y, z), PLANKS);
                    chosen.add(new Cell(x, y, z));
                }
            }
        go(chosen, by(FAR, 0, 0), false);
        assertColumn(0, 0, 1, Piece.AIR, GRASS, DIRT);
        assertColumn(2, 1, 1, Piece.AIR, GRASS, DIRT);
    }

    @Test
    void aStoneWallNextToItIsNotTheGround() {
        for (int height = 2; height <= 4; height++) {
            ground.pieces.clear();
            this.land((x, z) -> 0);
            for (int z = -8; z <= 12; z++)
                for (int y = 0; y <= height; y++)
                    ground.set(new Cell(-1, y, z), STONE);
            go(this.house(0, 3), by(FAR, 0, 0), false);
            for (int x = 0; x < 5; x++)
                assertColumn(x, 2, 1, Piece.AIR, GRASS, DIRT);
        }
    }

    @Test
    void aSteepHillIsStillTheGround() {
        this.land((x, z) -> 2 * x);
        go(this.house(-4, 12), by(FAR, 40, 0), false);
        for (int x = 0; x < 5; x++)
            assertTrue(Math.abs(this.top(x, 2) - 2 * x) <= 1, "At " + x + ": " + this.top(x, 2));
    }

    @Test
    void nothingIsPiledUpOnATree() {
        this.land((x, z) -> 0);
        ground.set(new Cell(FAR + 1, 2, 1), LEAVES);
        ground.set(new Cell(FAR + 2, 1, 1), FLOWER);
        go(this.house(0, 3), by(FAR, 4, 0), false);
        assertColumn(FAR + 1, 1, 4, PLANKS, Piece.AIR, LEAVES, Piece.AIR, GRASS);
        assertColumn(FAR + 2, 1, 4, PLANKS, DIRT, DIRT, DIRT, GRASS);
    }

    @Test
    void aRoomDeepInTheRockIsFilled() {
        this.land((x, z) -> 0);
        for (int x = -8; x <= 12; x++)
            for (int z = -8; z <= 12; z++)
                for (int y = -40; y < -2; y++)
                    ground.set(new Cell(x, y, z), y < -22 ? SAND : STONE);
        Map<Cell, Piece> before = ground.copy();
        go(this.house(-24, -20), by(FAR, 40, 0), false);
        before.forEach((cell, piece) -> {
            if (cell.x() < 12)
                assertEquals(piece, ground.get(cell), "At " + cell);
        });
    }

    @Test
    void aHouseInACaveLeavesTheFloor() {
        this.land((x, z) -> 0);
        for (int x = -8; x <= FAR + 12; x++)
            for (int z = -8; z <= 12; z++)
                for (int y = 8; y <= 30; y++)
                    ground.set(new Cell(x, y, z), STONE);
        go(this.house(0, 5), by(FAR, 0, 0), false);
        for (int x = 0; x < 5; x++)
            assertColumn(x, 2, 1, Piece.AIR, GRASS, DIRT);
        assertEquals(Piece.AIR, ground.get(new Cell(2, 5, 2)));
    }

    /** Rock on three sides, and the sky above: it was not inside the rock. */
    @Test
    void aHouseInANotchIsNotFilledUp() {
        this.land((x, z) -> x < 0 ? 0 : 30);
        for (int x = 0; x < 5; x++)
            for (int z = 0; z < 5; z++)
                for (int y = 0; y <= 30; y++)
                    ground.set(new Cell(x, y, z), Piece.AIR);
        // Rock all the way down
        for (int x = 0; x <= 12; x++)
            for (int z = -8; z <= 12; z++)
                for (int y = -20; y < 18; y++)
                    if (y < 0 || x > 4 || z < 0 || z > 4)
                        ground.set(new Cell(x, y, z), STONE);
        go(this.house(0, 5), by(0, 40, 0), false);
        for (int y = 1; y <= 5; y++)
            assertEquals(Piece.AIR, ground.get(new Cell(2, y, 2)), "At " + y);
        assertTrue(LAND.contains(ground.get(new Cell(2, 0, 2))));
    }

    @Test
    void aLakeComesBack() {
        this.land((x, z) -> 0);
        for (int x = -8; x < 12; x++)
            for (int z = -8; z <= 12; z++)
                for (int y = 1; y <= 3; y++)
                    ground.set(new Cell(x, y, z), WATER);
        go(this.house(0, 6), by(FAR, 0, 0), false);
        assertColumn(2, 2, 4, Piece.AIR, WATER, WATER, WATER, GRASS, DIRT);
        assertColumn(0, 0, 4, Piece.AIR, WATER, WATER, WATER, GRASS, DIRT);
        // All of it under the water
        go(this.house(0, 2), by(FAR, 10, 0), false);
        assertColumn(2, 2, 4, Piece.AIR, WATER, WATER, WATER, GRASS, DIRT);
    }

    /** What leaves too tells nothing about the water. */
    @Test
    void aTowerWithAMoatIsFlooded() {
        this.land((x, z) -> 0);
        Set<Cell> chosen = new HashSet<>();
        for (int x = -8; x <= 8; x++)
            for (int z = -8; z <= 8; z++) {
                int distance = Math.max(Math.abs(x), Math.abs(z));
                Cell cell = new Cell(x, 1, z);
                boolean isBuilt = distance == 0 || distance == 2 || distance == 3;
                ground.set(cell, isBuilt ? PLANKS : WATER);
                if (isBuilt)
                    chosen.add(cell);
            }
        go(chosen, by(0, 20, 0), false);
        assertColumn(0, 0, 1, WATER, GRASS);
        assertColumn(3, 3, 1, WATER, GRASS);
    }

    /** Water on one side only would run over the land. */
    @Test
    void theLakeDoesNotComeAshore() {
        this.land((x, z) -> 0);
        for (int z = -8; z <= 12; z++)
            ground.set(new Cell(-1, 1, z), WATER);
        go(this.house(0, 3), by(FAR, 0, 0), false);
        for (int x = 0; x < 5; x++)
            assertEquals(Piece.AIR, ground.get(new Cell(x, 1, 2)));
        // Half of what is around is not enough
        Cell post = new Cell(0, 1, 0);
        for (int x = -3; x <= 3; x++)
            for (int z = -3; z <= 3; z++)
                ground.set(new Cell(x, 1, z), x < 0 || x == 0 && z < 0 ? WATER : Piece.AIR);
        ground.set(post, PLANKS);
        go(Set.of(post), by(0, 20, 0), false);
        assertEquals(Piece.AIR, ground.get(post));
    }

    /** Whatever is chosen, and whatever is around. */
    @Property(tries = 300)
    void anythingCanBeChosen(@ForAll @Size(max = 40) Set<@IntRange(max = 99) Integer> chosen,
            @ForAll @Size(max = 80) Set<@IntRange(max = 195) Integer> paved) {
        ground.pieces.clear();
        this.land((x, z) -> 0);
        paved.forEach(at -> ground.set(new Cell(at % 14 - 2, 0, at / 14 - 2), PLANKS));
        Set<Cell> cells = new HashSet<>();
        for (int at : chosen)
            for (int y = 0; y <= 1; y++) {
                Cell cell = new Cell(at % 10, y, at / 10);
                ground.set(cell, PLANKS);
                cells.add(cell);
            }
        go(cells, by(0, 30, 0), false);
        for (Cell cell : cells)
            // The land can be seen beyond the pavement
            assertEquals(cell.y() == 1 ? Piece.AIR : GRASS, ground.get(cell), "At " + cell);
    }

    private void rock(int bottom, int top) {
        for (int x = -9; x <= 14; x++)
            for (int z = -9; z <= 14; z++)
                for (int y = bottom; y <= top; y++)
                    ground.set(new Cell(x, y, z), STONE);
    }

    private void dig(int west, int bottom, int north, int east, int top, int south) {
        for (int x = west; x <= east; x++)
            for (int y = bottom; y <= top; y++)
                for (int z = north; z <= south; z++)
                    ground.set(new Cell(x, y, z), Piece.AIR);
    }

    /** All that was open and not a part of the building stays open, and so does the place it leaves. */
    @Test
    void roomsAndTunnelsInTheRockStayOpen() {
        for (int size : new int[]{3, 5, 7}) {
            ground.pieces.clear();
            this.rock(-20, 20);
            this.dig(0, 0, 0, size - 1, 3, size - 1);
            this.dig(size, 0, 1, 14, 1, 1);
            Map<Cell, Piece> empty = ground.copy();
            Set<Cell> room = new HashSet<>();
            for (int x = 0; x < size; x++)
                for (int z = 0; z < size; z++)
                    for (int y = 0; y <= 3; y++)
                        room.add(new Cell(x, y, z));
            ground.set(new Cell(0, 0, 0), PLANKS);
            ground.set(new Cell(size - 1, 0, 1), PLANKS);
            for (int y = 0; y <= 3; y++)
                ground.set(new Cell(1, y, size - 1), PLANKS);
            go(room, by(0, 100, 0), false);
            for (Cell cell : room)
                assertEquals(empty.getOrDefault(cell, Piece.AIR), ground.get(cell), size + ": " + cell);
        }
    }

    @Test
    void aHouseUnderAnOverhangLeavesItsFloor() {
        this.rock(-20, 20);
        this.dig(0, 0, 0, 14, 5, 4);
        go(this.house(0, 5), by(0, 100, 0), false);
        for (int y = 0; y <= 5; y++)
            assertEquals(Piece.AIR, ground.get(new Cell(2, y, 2)), "At " + y);
    }

    /** Three blocks of rock above its roof on three sides, and the sky above. */
    @Test
    void aHouseInALowNotchLeavesItsFloor() {
        this.rock(-20, 8);
        this.dig(0, 0, 0, 14, 8, 4);
        go(this.house(0, 5), by(0, 100, 0), false);
        for (int y = 1; y <= 5; y++)
            assertEquals(Piece.AIR, ground.get(new Cell(2, y, 2)), "At " + y);
    }

    @Test
    void aDryRoomUnderTheSeaStaysDry() {
        for (boolean hasDoor : new boolean[]{false, true}) {
            ground.pieces.clear();
            this.land((x, z) -> 0);
            for (int x = -8; x <= 12; x++)
                for (int z = -8; z <= 12; z++)
                    for (int y = 1; y <= 10; y++)
                        ground.set(new Cell(x, y, z), WATER);
            this.house(1, 5);
            if (hasDoor) {
                for (int x = 4; x <= 12; x++)
                    ground.set(new Cell(x, 2, 2), Piece.AIR);
            }
            Set<Cell> inside = new HashSet<>();
            for (int x = 1; x < 4; x++)
                for (int z = 1; z < 4; z++)
                    for (int y = 2; y <= 4; y++)
                        inside.add(new Cell(x, y, z));
            for (int x = 1; x < 4; x++)
                for (int z = 1; z < 4; z++)
                    ground.set(new Cell(x, 2, z), LEAVES);
            go(inside, by(0, 60, 0), false);
            for (Cell cell : inside)
                assertEquals(Piece.AIR, ground.get(cell), "At " + cell);
        }
    }

    @Test
    void aShipOnADeepSeaLeavesWater() {
        for (int x = -8; x <= 12; x++)
            for (int z = -8; z <= 12; z++)
                for (int y = -30; y <= 3; y++)
                    ground.set(new Cell(x, y, z), y == -30 ? SAND : (x + z) % 2 == 0 ? KELP : WATER);
        go(this.house(1, 6), by(0, 60, 0), false);
        for (int x = 0; x < 5; x++)
            for (int z = 0; z < 5; z++)
                assertColumn(x, z, 4, Piece.AIR, WATER, WATER, WATER);
    }

    /** It would fall into the cave under the sea. */
    @Test
    void waterIsNotPutOverAHole() {
        this.rock(-20, 0);
        for (int x = -9; x <= 14; x++)
            for (int z = -9; z <= 14; z++)
                ground.set(new Cell(x, 1, z), WATER);
        Cell plug = new Cell(2, 1, 2);
        ground.set(plug, PLANKS);
        this.dig(2, -20, 2, 2, 0, 2);
        go(Set.of(plug), by(0, 60, 0), false);
        assertEquals(Piece.AIR, ground.get(plug));
    }

    @Test
    void theRimOfAMoundIsTheGround() {
        for (int bottom : new int[]{2, -1}) {
            ground.pieces.clear();
            this.land((x, z) -> x >= -1 && x <= 5 && z >= -1 && z <= 5 ? 2 : 0);
            go(this.house(bottom, 6), by(FAR, 40, 0), false);
            assertColumn(2, 2, 3, Piece.AIR, GRASS, DIRT);
            assertColumn(0, 0, 3, Piece.AIR, GRASS, DIRT);
        }
    }

    /** Thicker than a wall: a natural step, of another stone or not. */
    @Test
    void aLedgeOfRockIsTheGround() {
        this.land((x, z) -> 0);
        for (int x = 5; x <= 12; x++)
            for (int z = 1; z <= 2; z++)
                for (int y = 0; y <= 2; y++)
                    ground.set(new Cell(x, y, z), STONE);
        go(this.house(0, 3), by(FAR, 40, 0), false);
        assertTrue(this.top(4, 1) >= 1, "The ledge was left out: " + this.top(4, 1));
        assertEquals(0, this.top(0, 1));
    }

    @Test
    void aHouseInAPitLeavesThePit() {
        this.rock(-20, 20);
        this.dig(0, 0, 0, 4, 20, 4);
        go(this.house(0, 5), by(0, 100, 0), false);
        for (int y = 0; y <= 5; y++)
            assertEquals(Piece.AIR, ground.get(new Cell(2, y, 2)), "At " + y);
    }

    /** Only its floor is taken, a little under the land around. */
    @Test
    void aFloorIsFilledUpToOneBlockUnderTheLand() {
        for (int land = 0; land <= 2; land++) {
            int height = land;
            ground.pieces.clear();
            this.land((x, z) -> height);
            this.dig(0, 0, 0, 4, 2, 4);
            go(this.house(0, 0), by(0, 100, 0), false);
            assertEquals(land == 2 ? Piece.AIR : GRASS, ground.get(new Cell(2, 0, 2)), "Land at " + land);
        }
        // The house on it stays: no grass grows there
        ground.pieces.clear();
        this.land((x, z) -> 0);
        this.house(0, 4);
        Set<Cell> floor = new HashSet<>();
        for (int x = 0; x < 5; x++)
            for (int z = 0; z < 5; z++) {
                floor.add(new Cell(x, 0, z));
                ground.set(new Cell(x, 1, z), PLANKS);
            }
        go(floor, by(0, 100, 0), false);
        assertColumn(2, 2, 1, PLANKS, DIRT, DIRT, DIRT);
    }

    @Test
    void aFlowerBedIsHeldUp() {
        this.land((x, z) -> x < 12 ? 0 : -3);
        Cell flower = new Cell(6, 1, 2);
        Set<Cell> house = this.house(1, 3);
        ground.set(flower, FLOWER);
        house.add(flower);
        go(house, by(FAR, 0, 0), false);
        assertColumn(FAR + 6, 2, 1, FLOWER, DIRT, DIRT, DIRT, GRASS);
    }

    @Test
    void whatDoesNotMoveChangesNothing() {
        this.land((x, z) -> 0);
        Set<Cell> house = this.house(-2, 3);
        assertTrue(go(house, Motion.NONE, false).changes().isEmpty());
        assertTrue(go(house, Motion.NONE, true).changes().isEmpty());
    }

    @Property(tries = 200)
    void theWorldComesBack(@ForAll("motions") Motion motion, @ForAll boolean isCopy,
            @ForAll("steepness") int steepness) {
        ground.pieces.clear();
        this.land((x, z) -> Math.floorDiv(x * steepness + z, 6));
        Set<Cell> house = this.house(-2, 4);
        Map<Cell, Piece> before = ground.copy();
        ChangeSet<Piece> done = go(house, motion, isCopy);
        Set<Cell> arrivals = new HashSet<>();
        house.forEach(cell -> arrivals.add(motion.apply(cell, Cell.ZERO)));
        done.changes().forEach((cell, change) -> {
            // Everything else which changes is ground, right under the building
            if (!house.contains(cell) && !arrivals.contains(cell)) {
                assertTrue(LAND.contains(change.after()), "At " + cell + ": " + change);
                assertTrue(SOIL.isOpen(change.before()), "At " + cell + ": " + change);
            }
        });
        // The building is whole
        for (Cell cell : house)
            if (before.containsKey(cell))
                assertEquals("planks", ground.get(motion.apply(cell, Cell.ZERO)).name());
        ground.apply(done.undone(Piece.PALETTE, ground::get));
        assertEquals(before, ground.copy());
    }

    @Provide
    Arbitrary<Motion> motions() {
        Arbitrary<Cell> shift = Combinators.combine(Arbitraries.integers().between(-3, 20),
                Arbitraries.integers().between(-4, 6), Arbitraries.integers().between(-3, 3)).as(Cell::new);
        return Combinators.combine(Arbitraries.integers().between(0, 3), Arbitraries.of(true, false), shift)
                .as(Motion::new);
    }

    @Provide
    Arbitrary<Integer> steepness() {
        return Arbitraries.integers().between(-3, 3);
    }
}
