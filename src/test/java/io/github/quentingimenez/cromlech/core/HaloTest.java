/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

class HaloTest {
    private static final int PLENTY = 1_000_000;
    private static final int STEPS = Halo.REACH;
    private static final Cell HERE = new Cell(0, 0, 0);

    private record Pixel(int x, int z) {
    }

    private static Halo.World world(Predicate<Cell> isOpaque, Predicate<Cell> isFull) {
        return new Halo.World() {
            @Override
            public boolean isOpaque(Cell cell) {
                return isOpaque.test(cell);
            }

            @Override
            public boolean isFull(Cell cell) {
                return isFull.test(cell);
            }
        };
    }

    private static Halo.World solid(Predicate<Cell> isSolid) {
        return world(isSolid, isSolid);
    }

    private static final Halo.World AIR = solid(cell -> false);
    /** Flat, with its surface on top of the layer 0. */
    private static final Halo.World GROUND = solid(cell -> cell.y() <= 0);

    private static List<Halo.Strip> around(Halo.World world, Cell... cells) {
        return Halo.around(Set.of(cells), world, PLENTY);
    }

    private static double times(Halo.Spot one, Halo.Spot other) {
        return one.x() * other.x() + one.y() * other.y() + one.z() * other.z();
    }

    private static Halo.Spot spot(double x, double y, double z) {
        return new Halo.Spot(x, y, z);
    }

    /** The strips an eye sees: the other ones are seen from behind. */
    private static List<Halo.Strip> seen(List<Halo.Strip> strips, Halo.Spot eye) {
        return strips.stream().filter(strip -> times(strip.front(), eye.plus(strip.corner(), -1)) > 1e-9).toList();
    }

    /** Where the two ends of the first step of a strip are, along x. */
    private static boolean isOnLine(Halo.Strip strip, double y, double z) {
        return Math.abs(strip.right().x()) == 1 && Math.abs(strip.corner().y() - y) <= 0.5
                && Math.abs(strip.corner().z() - z) <= 0.5;
    }

    @Test
    void onTheGroundItIsFlat() {
        List<Halo.Strip> strips = around(GROUND, HERE);
        assertEquals(4 * STEPS, strips.size());
        assertTrue(strips.stream().allMatch(strip -> strip.front().equals(spot(0, 1, 0)) && strip.corner().y() == 1));
        // The step right against the side towards the south, corners included or not
        assertTrue(strips.contains(
                new Halo.Strip(spot(1, 1, 1), spot(-1, 0, 0), 1, spot(0, 0, 1), 1 / 16.0, spot(0, 1, 0), 0.5 / 8)));
        assertTrue(strips.contains(new Halo.Strip(spot(1, 1, -1 / 16.0), spot(0, 0, 1), 1 + 2 / 16.0, spot(1, 0, 0),
                1 / 16.0, spot(0, 1, 0), 0.5 / 8)));
    }

    /** A block alone in the air, as on a ridge: the light stands beyond the sides the eye sees the end of. */
    @Test
    void inTheAirItIsAroundTheBlock() {
        List<Halo.Strip> strips = around(AIR, HERE);
        // Twelve sides, each seen from the two faces it is between
        assertEquals(24 * STEPS, strips.size());

        // From above and from the south: the top and the south face are seen, and the side between them has no light
        List<Halo.Strip> seen = seen(strips, spot(0.5, 6, 6));
        assertEquals(0, seen.stream().filter(strip -> isOnLine(strip, 1, 1)).count());
        // The end of the top, in the north, and the bottom of the south face
        assertEquals(STEPS, seen.stream().filter(strip -> isOnLine(strip, 1, 0))
                .filter(strip -> strip.up().y() > strip.up().z() && strip.up().z() < 0).count());
        assertEquals(STEPS, seen.stream().filter(strip -> isOnLine(strip, 0, 1))
                .filter(strip -> strip.up().z() > 0 && strip.up().y() < 0).count());

        // From right above, the light goes around the whole top
        List<Halo.Strip> above = seen(strips, spot(0.5, 8, 0.5)).stream().filter(strip -> strip.up().y() > 0.8)
                .toList();
        assertEquals(4 * STEPS, above.size());
        for (Halo.Strip strip : above)
            assertTrue(strip.up().x() * (strip.corner().x() - 0.5) + strip.up().z() * (strip.corner().z() - 0.5) > 0,
                    "It goes over the block: " + strip);
    }

    /** Two fins of a corner meet: each step is longer than the last one by as much as it is further away. */
    @Test
    void finsMeetInTheCorners() {
        for (Halo.Strip strip : around(AIR, HERE)) {
            double away = strip.distance() / 2 / Math.sqrt(5);
            assertEquals(1 + 2 * away, strip.width(), 1e-9);
            assertEquals(1,
                    strip.up().x() * strip.up().x() + strip.up().y() * strip.up().y() + strip.up().z() * strip.up().z(),
                    1e-9);
            assertEquals(0, times(strip.up(), strip.front()), 1e-9);
        }
        // Around a hole they come closer
        Set<Cell> ring = ring();
        double least = Halo.around(ring, AIR, PLENTY).stream().mapToDouble(Halo.Strip::width).min().orElseThrow();
        assertEquals(1 - 2 * (7.5 / 8) / 2 / Math.sqrt(5), least, 1e-9);
    }

    /** The edge of a roof: flat on the roof, standing beyond it. */
    @Test
    void onTheEdgeOfARoofItIsBoth() {
        // The roof goes to the north, the wall under the edge goes down
        List<Halo.Strip> strips = around(solid(cell -> cell.y() <= 0 && cell.z() <= 0), HERE);
        List<Halo.Strip> flat = strips.stream().filter(strip -> strip.front().equals(spot(0, 1, 0))).toList();
        List<Halo.Strip> onWall = strips.stream().filter(strip -> strip.front().equals(spot(0, 0, 1))).toList();
        assertEquals(3 * STEPS, flat.size());
        assertEquals(3 * STEPS, onWall.size());
        assertEquals(2 * STEPS, strips.size() - flat.size() - onWall.size());
        // Nothing in the air beyond the edge, and nothing above the wall
        for (Halo.Strip strip : flat)
            assertTrue(Math.max(strip.corner().z(), strip.corner().plus(strip.right(), strip.width()).z()) <= 1);
        for (Halo.Strip strip : onWall)
            assertTrue(Math.max(strip.corner().y(), strip.corner().plus(strip.right(), strip.width()).y()) <= 1);
    }

    @Test
    void itClimbsAWall() {
        Halo.World world = solid(cell -> cell.y() <= 0 || cell.x() == 1);
        List<Halo.Strip> strips = around(world, HERE);
        assertEquals(4 * STEPS, strips.size());
        List<Halo.Strip> climbing = strips.stream().filter(strip -> strip.front().equals(spot(-1, 0, 0))).toList();
        assertEquals(STEPS, climbing.size());
        assertTrue(climbing.stream().allMatch(strip -> strip.up().equals(spot(0, 1, 0)) && strip.width() == 1
                && strip.corner().x() == 1 && strip.corner().y() >= 1));
        // Not on another block which keeps its color
        assertTrue(around(world, HERE, new Cell(1, 1, 0)).stream()
                .noneMatch(strip -> strip.front().equals(spot(-1, 0, 0))
                        && Math.min(strip.corner().z(), strip.corner().plus(strip.right(), strip.width()).z()) < 1
                        && Math.max(strip.corner().z(), strip.corner().plus(strip.right(), strip.width()).z()) > 0
                        && strip.corner().y() >= 1 && strip.corner().y() < 2 && strip.distance() < 0.5
                        && strip.corner().x() == 1));
    }

    /** Glass can be seen through, and light can lie on it. */
    @Test
    void glassIsAFloor() {
        Halo.World glass = world(cell -> false, cell -> cell.equals(new Cell(0, 0, 1)));
        List<Halo.Strip> strips = around(glass, HERE);
        assertEquals(STEPS, strips.stream().filter(strip -> strip.front().equals(spot(0, 1, 0))).count());
        // No fin inside the glass
        assertTrue(strips.stream().noneMatch(strip -> strip.up().z() > 0 && strip.up().y() != 0));
    }

    @Test
    void manyBlocksHaveFewerSteps() {
        // 24 sides: 192 strips with every step
        assertEquals(192, Halo.around(Set.of(HERE), AIR, 192).size());
        assertEquals(96, Halo.around(Set.of(HERE), AIR, 191).size());
        assertEquals(24, Halo.around(Set.of(HERE), AIR, 24).size());
        assertEquals(10, Halo.around(Set.of(HERE), AIR, 10).size());
        // Even then, it stays near the block
        for (Halo.Strip strip : Halo.around(Set.of(HERE), AIR, 10))
            assertEquals(0.5, strip.distance());
        assertEquals(List.of(), around(AIR));
    }

    private static Set<Cell> ring() {
        Set<Cell> ring = new HashSet<>();
        for (int x = 0; x < 3; x++)
            for (int z = 0; z < 3; z++)
                if (x != 1 || z != 1)
                    ring.add(new Cell(x, 0, z));
        return ring;
    }

    @Test
    void aHoleOfOneBlockHasNoEmptyStrip() {
        for (Halo.Strip strip : Halo.around(ring(), GROUND, PLENTY))
            assertTrue(strip.width() > 0, strip.toString());
    }

    /** On a flat ground, up to half a block, everything is lit once, by its distance. */
    @Property
    void theLightFollowsTheDistance(@ForAll("flat") Set<Cell> cells, @ForAll("steps") int most) {
        Map<Pixel, Double> lit = new HashMap<>();
        for (Halo.Strip strip : Halo.around(cells, GROUND, most)) {
            Halo.Spot end = strip.corner().plus(strip.right(), strip.width()).plus(strip.up(), strip.height());
            int fromX = (int) Math.round(Math.min(strip.corner().x(), end.x()) * Halo.PARTS);
            int toX = (int) Math.round(Math.max(strip.corner().x(), end.x()) * Halo.PARTS);
            int fromZ = (int) Math.round(Math.min(strip.corner().z(), end.z()) * Halo.PARTS);
            int toZ = (int) Math.round(Math.max(strip.corner().z(), end.z()) * Halo.PARTS);
            for (int x = fromX; x < toX; x++)
                for (int z = fromZ; z < toZ; z++)
                    // Twice would be brighter
                    assertEquals(null, lit.put(new Pixel(x, z), strip.distance()), "Lit twice");
        }
        int width = (int) Math.round(lit.values().stream().min(Double::compare).orElseThrow() * 2 * Halo.REACH);
        Map<Pixel, Double> wanted = new HashMap<>();
        for (int x = -Halo.PARTS; x < 5 * Halo.PARTS; x++) {
            for (int z = -Halo.PARTS; z < 5 * Halo.PARTS; z++) {
                int distance = distance(cells, x, z);
                if (distance >= 0 && distance < Halo.REACH)
                    wanted.put(new Pixel(x, z), (distance / width + 0.5) * width / Halo.REACH);
            }
        }
        assertEquals(wanted, lit);
    }

    /** From a place to the nearest block, or less than 0 on a block. */
    private static int distance(Set<Cell> cells, int x, int z) {
        int least = Integer.MAX_VALUE;
        for (Cell cell : cells)
            least = Math.min(least, Math.max(away(cell.x(), x), away(cell.z(), z)));
        return least;
    }

    private static int away(int cell, int at) {
        return Math.max(cell * Halo.PARTS - at - 1, at - (cell + 1) * Halo.PARTS);
    }

    /** The three axes are treated the same, whatever is around. */
    @Property
    void turningTheBlocksTurnsTheLight(@ForAll("cells") Set<Cell> cells, @ForAll("cells") Set<Cell> stones,
            @ForAll("cells") Set<Cell> glass) {
        Halo.World world = world(stones::contains, cell -> stones.contains(cell) || glass.contains(cell));
        Halo.World turnedWorld = world(cell -> world.isOpaque(turnBack(cell)), cell -> world.isFull(turnBack(cell)));
        Set<Cell> turned = new HashSet<>();
        cells.forEach(cell -> turned.add(new Cell(cell.z(), cell.x(), cell.y())));
        Set<Halo.Strip> wanted = new HashSet<>();
        for (Halo.Strip strip : Halo.around(cells, world, PLENTY))
            wanted.add(new Halo.Strip(turn(strip.corner()), turn(strip.right()), strip.width(), turn(strip.up()),
                    strip.height(), turn(strip.front()), strip.distance()));
        assertEquals(wanted, new HashSet<>(Halo.around(turned, turnedWorld, PLENTY)));
    }

    private static Halo.Spot turn(Halo.Spot spot) {
        return spot(spot.z(), spot.x(), spot.y());
    }

    private static Cell turnBack(Cell cell) {
        return new Cell(cell.y(), cell.z(), cell.x());
    }

    @Provide
    Arbitrary<Set<Cell>> cells() {
        Arbitrary<Integer> side = Arbitraries.integers().between(0, 3);
        return Combinators.combine(side, side, side).as(Cell::new).set().ofMinSize(1).ofMaxSize(20);
    }

    @Provide
    Arbitrary<Set<Cell>> flat() {
        Arbitrary<Integer> side = Arbitraries.integers().between(0, 3);
        return Combinators.combine(side, side).as((x, z) -> new Cell(x, 0, z)).set().ofMinSize(1).ofMaxSize(14);
    }

    @Provide
    Arbitrary<Integer> steps() {
        // Never fewer than the sides, which are at most 4 for each block
        return Arbitraries.of(4 * 14, 200, PLENTY);
    }
}
