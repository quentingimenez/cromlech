/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import io.github.quentingimenez.cromlech.core.ChangeSet.Change;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import org.jetbrains.annotations.Nullable;

/** Fills the hole a building leaves like the land around it, and holds the building up where it arrives. */
public final class Landscape<B> {
    /** How far around a building the land is read. */
    public static final int AROUND = 3;
    /** How far above or under a selection the land may be. */
    private static final int REACH = 8;
    /** Further from the middle height, it is a cliff or a wall next to the building, not its ground. */
    private static final int STEEPEST = 4;
    private static final int SMOOTHINGS = 64;
    /** Over a deeper place, the building stays in the air. */
    private static final int DEEPEST = 12;

    private record Surface(Column column, int height, boolean isNatural) {
        Cell cell() {
            return column.at(height);
        }
    }

    private final Soil<B> soil;
    private final Function<Cell, B> world;
    private final Map<Cell, Change<B>> changes;

    Landscape(Soil<B> soil, Function<Cell, B> world, Map<Cell, Change<B>> changes) {
        this.soil = soil;
        this.world = world;
        this.changes = changes;
    }

    private void put(Cell cell, B block) {
        changes.put(cell, new Change<>(world.apply(cell), block, null));
    }

    private B after(Cell cell) {
        Change<B> change = changes.get(cell);
        return change == null ? world.apply(cell) : change.after();
    }

    // --- Where it was

    /**
     * @param taken
     *            the part of the selection which goes away
     * @param arrivals
     *            where it goes: a cellar which moves by one block keeps its room
     */
    void mend(Set<Cell> selected, Set<Cell> taken, Set<Cell> arrivals) {
        Set<Column> left = new HashSet<>();
        taken.forEach(cell -> left.add(cell.column()));
        int bottom = selected.stream().mapToInt(Cell::y).min().orElse(0);
        int top = selected.stream().mapToInt(Cell::y).max().orElse(0);
        for (Set<Column> hole : pieces(left)) {
            Set<Column> around = around(hole);
            around.removeAll(left);
            Map<Column, Surface> land = this.land(around, bottom, top);
            Map<Column, Surface> natural = new LinkedHashMap<>(land);
            natural.values().removeIf(surface -> !surface.isNatural);
            if (natural.isEmpty())
                continue;
            Set<Column> region = new HashSet<>(hole);
            region.addAll(around);
            Map<Column, Double> heights = heights(region, land);
            Map<Column, Surface> models = spread(region, natural, List::getFirst);
            for (Column column : hole) {
                int ground = (int) Math.round(heights.get(column));
                this.fill(column, ground, bottom, models.get(column),
                        cell -> selected.contains(cell) && !arrivals.contains(cell));
            }
        }
    }

    private void fill(Column column, int ground, int bottom, Surface model, Predicate<Cell> isLeft) {
        Integer surface = null;
        for (int y = ground; y >= bottom; y--) {
            Cell cell = column.at(y);
            if (!isLeft.test(cell))
                continue;
            if (surface == null)
                // No grass right under a floor, nor in the filled cellar of a garden
                surface = soil.isOpen(this.after(column.at(y + 1))) ? y : Math.max(ground, y + 1);
            this.put(cell, this.layer(model, surface - y));
        }
    }

    /** What there is that deep in the land next to it. */
    private B layer(Surface model, int depth) {
        B layer = world.apply(model.cell());
        for (int down = 1; down <= depth; down++) {
            B next = world.apply(model.column.at(model.height - down));
            if (soil.isNatural(next))
                layer = next;
        }
        return soil.bare(layer);
    }

    /** The columns around where the land can be seen: neither under a tree nor under another building. */
    private Map<Column, Surface> land(Set<Column> around, int bottom, int top) {
        List<Surface> seen = new ArrayList<>();
        for (Column column : around) {
            Surface surface = this.surface(column, bottom, top);
            if (surface != null)
                seen.add(surface);
        }
        Map<Column, Surface> land = new LinkedHashMap<>();
        if (seen.isEmpty())
            return land;
        int middle = seen.stream().mapToInt(Surface::height).sorted().skip(seen.size() / 2).findFirst().orElseThrow();
        for (Surface surface : seen)
            if (Math.abs(surface.height - middle) <= STEEPEST)
                land.put(surface.column, surface);
        return land;
    }

    private @Nullable Surface surface(Column column, int bottom, int top) {
        for (int y = top + REACH; y >= bottom - REACH; y--) {
            B block = world.apply(column.at(y));
            if (soil.isNatural(block) || soil.isWorked(block))
                return soil.isOpen(world.apply(column.at(y + 1)))
                        ? new Surface(column, y, soil.isNatural(block))
                        : null;
        }
        return null;
    }

    /** From one side to the other without a step. */
    private static Map<Column, Double> heights(Set<Column> region, Map<Column, Surface> land) {
        Map<Column, Double> known = new LinkedHashMap<>();
        land.forEach((column, surface) -> known.put(column, (double) surface.height));
        Map<Column, Double> first = spread(region, known, Landscape::average);
        List<Column> columns = new ArrayList<>(first.keySet());
        Map<Column, Integer> places = new HashMap<>();
        for (Column column : columns)
            places.put(column, places.size());
        // Those which are known come first and stay as they are
        double[] heights = columns.stream().mapToDouble(first::get).toArray();
        int[][] sides = columns.stream()
                .map(column -> sides(column).stream().filter(places::containsKey).mapToInt(places::get).toArray())
                .toArray(int[][]::new);
        for (int i = 0; i < SMOOTHINGS; i++) {
            double[] before = heights.clone();
            for (int at = known.size(); at < heights.length; at++) {
                double sum = 0;
                for (int side : sides[at])
                    sum += before[side];
                heights[at] = sides[at].length == 0 ? before[at] : sum / sides[at].length;
            }
        }
        Map<Column, Double> smooth = new HashMap<>();
        for (int at = 0; at < heights.length; at++)
            smooth.put(columns.get(at), heights[at]);
        return smooth;
    }

    private static double average(List<Double> numbers) {
        return numbers.stream().mapToDouble(number -> number).average().orElseThrow();
    }

    /** Gives every column something, from the nearest ones which have it. */
    private static <T> Map<Column, T> spread(Set<Column> region, Map<Column, T> known, Function<List<T>, T> pick) {
        Map<Column, T> all = new LinkedHashMap<>(known);
        Collection<Column> last = known.keySet();
        while (!last.isEmpty()) {
            Map<Column, T> next = new LinkedHashMap<>();
            for (Column column : last)
                for (Column near : near(column))
                    if (region.contains(near) && !all.containsKey(near) && !next.containsKey(near))
                        next.put(near, pick.apply(near(near).stream().filter(all::containsKey).map(all::get).toList()));
            all.putAll(next);
            last = next.keySet();
        }
        return all;
    }

    // --- Where it goes

    /** Only what stood on something is held up: there is no pillar under the edge of a roof. */
    void holdUp(Set<Cell> taken, UnaryOperator<Cell> motion) {
        Map<Column, Cell> lowest = new LinkedHashMap<>();
        for (Cell cell : taken)
            if (!soil.isOpen(world.apply(cell)))
                lowest.merge(cell.column(), cell, (one, other) -> one.y() < other.y() ? one : other);
        for (Cell foot : lowest.values()) {
            Cell under = below(foot);
            if (soil.isOpen(world.apply(under)))
                continue;
            List<Cell> gap = new ArrayList<>();
            Cell base = below(motion.apply(foot));
            for (; gap.size() <= DEEPEST && soil.isOpen(this.after(base)); base = below(base))
                gap.add(base);
            B filler = gap.size() > DEEPEST ? null : this.filler(base, under);
            if (filler != null)
                gap.forEach(cell -> this.put(cell, filler));
        }
    }

    /** What is inside the land where it arrives, or inside the one it comes from. */
    private @Nullable B filler(Cell base, Cell under) {
        for (B block : List.of(this.after(below(base)), this.after(base), world.apply(below(under)),
                world.apply(under)))
            if (soil.isNatural(block))
                return soil.bare(block);
        return null;
    }

    private static Cell below(Cell cell) {
        return new Cell(cell.x(), cell.y() - 1, cell.z());
    }

    // --- Columns

    /** The columns next to these ones. */
    public static Set<Column> around(Set<Column> columns) {
        Set<Column> around = new HashSet<>();
        Collection<Column> last = columns;
        for (int distance = 1; distance <= AROUND; distance++) {
            Set<Column> next = new HashSet<>();
            for (Column column : last)
                for (Column near : near(column))
                    if (!columns.contains(near) && around.add(near))
                        next.add(near);
            last = next;
        }
        return around;
    }

    /** Each building on its own: the land may be higher around the next one. */
    private static List<Set<Column>> pieces(Set<Column> columns) {
        List<Set<Column>> pieces = new ArrayList<>();
        Set<Column> left = new HashSet<>(columns);
        for (Column first : columns) {
            if (!left.remove(first))
                continue;
            Set<Column> piece = new HashSet<>(Set.of(first));
            List<Column> open = new ArrayList<>(List.of(first));
            while (!open.isEmpty())
                for (Column near : near(open.removeLast()))
                    if (left.remove(near)) {
                        piece.add(near);
                        open.add(near);
                    }
            pieces.add(piece);
        }
        return pieces;
    }

    private static List<Column> sides(Column column) {
        return List.of(column.plus(1, 0), column.plus(-1, 0), column.plus(0, 1), column.plus(0, -1));
    }

    private static List<Column> near(Column column) {
        return List.of(column.plus(1, 0), column.plus(-1, 0), column.plus(0, 1), column.plus(0, -1), column.plus(1, 1),
                column.plus(1, -1), column.plus(-1, 1), column.plus(-1, -1));
    }
}
