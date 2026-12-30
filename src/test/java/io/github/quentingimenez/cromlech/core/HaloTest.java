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
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import org.junit.jupiter.api.Test;

class HaloTest {
    private static final int PLENTY = 1_000_000;
    private static final Cell HERE = new Cell(3, -2, 7);

    private record Pixel(Halo.Plane plane, int u, int v) {
    }

    private static List<Halo.Strip> around(Set<Cell> cells) {
        return Halo.around(cells, cell -> false, PLENTY);
    }

    /** How far the light is at each place. No place is lit twice: it would be brighter there. */
    private static Map<Pixel, Double> pixels(List<Halo.Strip> strips) {
        Map<Pixel, Double> lit = new HashMap<>();
        for (Halo.Strip strip : strips)
            for (int u = strip.fromU(); u < strip.toU(); u++)
                for (int v = strip.fromV(); v < strip.toV(); v++)
                    assertEquals(null, lit.put(new Pixel(strip.plane(), u, v), strip.distance()), "Lit twice");
        return lit;
    }

    @Test
    void aBlockAloneIsLitOnItsSixSides() {
        List<Halo.Strip> strips = around(Set.of(HERE));
        assertEquals(6 * 4 * Halo.REACH, strips.size());
        assertEquals(
                Set.of(new Halo.Plane(0, false, 3), new Halo.Plane(0, true, 4), new Halo.Plane(1, false, -2),
                        new Halo.Plane(1, true, -1), new Halo.Plane(2, false, 7), new Halo.Plane(2, true, 8)),
                new HashSet<>(strips.stream().map(Halo.Strip::plane).toList()));
        // On top, z then x follow
        Halo.Plane top = new Halo.Plane(1, true, -1);
        assertTrue(strips.contains(new Halo.Strip(top, 7 * 16 - 1, 8 * 16 + 1, 4 * 16, 4 * 16 + 1, 0.5 / 8)));
        assertTrue(strips.contains(new Halo.Strip(top, 7 * 16 - 1, 7 * 16, 3 * 16, 4 * 16, 0.5 / 8)));
    }

    @Test
    void aHiddenSideIsNotLit() {
        List<Halo.Strip> strips = Halo.around(Set.of(HERE), new Cell(3, -1, 7)::equals, PLENTY);
        assertEquals(5 * 4 * Halo.REACH, strips.size());
        assertTrue(strips.stream().noneMatch(strip -> strip.plane().axis() == 1 && strip.plane().isUp()));
    }

    @Test
    void manyBlocksHaveFewerSteps() {
        // 24 sides: 192 strips with every step
        assertEquals(192, Halo.around(Set.of(HERE), cell -> false, 192).size());
        assertEquals(96, Halo.around(Set.of(HERE), cell -> false, 191).size());
        assertEquals(24, Halo.around(Set.of(HERE), cell -> false, 24).size());
        assertEquals(10, Halo.around(Set.of(HERE), cell -> false, 10).size());
        // Even then, it stays near the block
        for (Halo.Strip strip : Halo.around(Set.of(HERE), cell -> false, 10))
            assertEquals(0.5, strip.distance());
        assertEquals(List.of(), around(Set.of()));
    }

    @Test
    void aHoleOfOneBlockHasNoEmptyStrip() {
        Set<Cell> ring = new HashSet<>();
        for (int x = 0; x < 3; x++)
            for (int z = 0; z < 3; z++)
                if (x != 1 || z != 1)
                    ring.add(new Cell(x, 0, z));
        for (Halo.Strip strip : around(ring))
            assertTrue(strip.fromU() < strip.toU() && strip.fromV() < strip.toV(), strip.toString());
    }

    /** Around the faces of each plane, up to half a block, everything is lit once, by its distance. */
    @Property
    void theLightFollowsTheDistance(@ForAll("cells") Set<Cell> cells, @ForAll("steps") int most) {
        Map<Pixel, Double> lit = pixels(Halo.around(cells, cell -> false, most));
        int width = (int) Math.round(lit.values().stream().min(Double::compare).orElseThrow() * 2 * Halo.REACH);
        Map<Halo.Plane, Set<Column>> faces = new HashMap<>();
        for (Cell cell : cells) {
            for (int side = 0; side <= 1; side++) {
                if (!cells.contains(new Cell(cell.x(), cell.y() + 2 * side - 1, cell.z())))
                    faces.computeIfAbsent(new Halo.Plane(1, side == 1, cell.y() + side), plane -> new HashSet<>())
                            .add(new Column(cell.z(), cell.x()));
            }
        }
        Map<Pixel, Double> wanted = new HashMap<>();
        faces.forEach((plane, set) -> {
            for (int u = -Halo.PARTS; u < 5 * Halo.PARTS; u++)
                for (int v = -Halo.PARTS; v < 5 * Halo.PARTS; v++) {
                    int distance = distance(set, u, v);
                    if (distance >= 0 && distance < Halo.REACH)
                        wanted.put(new Pixel(plane, u, v), (distance / width + 0.5) * width / Halo.REACH);
                }
        });
        lit.keySet().removeIf(pixel -> pixel.plane().axis() != 1);
        assertEquals(wanted, lit);
    }

    /** From a place to the nearest face, or less than 0 on a face. */
    private static int distance(Set<Column> faces, int u, int v) {
        int least = Integer.MAX_VALUE;
        for (Column face : faces)
            least = Math.min(least, Math.max(away(face.x(), u), away(face.z(), v)));
        return least;
    }

    private static int away(int face, int at) {
        return Math.max(face * Halo.PARTS - at - 1, at - (face + 1) * Halo.PARTS);
    }

    /** The three axes are treated the same. */
    @Property
    void turningTheBlocksTurnsTheLight(@ForAll("cells") Set<Cell> cells) {
        Set<Cell> turned = new HashSet<>();
        cells.forEach(cell -> turned.add(new Cell(cell.z(), cell.x(), cell.y())));
        Set<Halo.Strip> wanted = new HashSet<>();
        for (Halo.Strip strip : around(cells))
            wanted.add(new Halo.Strip(
                    new Halo.Plane((strip.plane().axis() + 1) % 3, strip.plane().isUp(), strip.plane().layer()),
                    strip.fromU(), strip.toU(), strip.fromV(), strip.toV(), strip.distance()));
        assertEquals(wanted, new HashSet<>(around(turned)));
    }

    @Provide
    Arbitrary<Set<Cell>> cells() {
        Arbitrary<Integer> side = Arbitraries.integers().between(0, 3);
        return Combinators.combine(side, side.map(y -> y / 2), side).as(Cell::new).set().ofMinSize(1).ofMaxSize(14);
    }

    @Provide
    Arbitrary<Integer> steps() {
        // Never fewer than the sides, which are at most 24 for each block
        return Arbitraries.of(24 * 14, 1000, PLENTY);
    }
}
