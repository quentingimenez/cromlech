/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import io.github.quentingimenez.cromlech.core.ChangeSet.Change;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;
import org.jetbrains.annotations.Nullable;

/** Fills the hole a building leaves like the land around it, and holds the building up where it arrives. */
public final class Landscape<B> {
    /** How far around a building the land is read. */
    public static final int AROUND = 3;
    /** How far above or under a selection the land may be. */
    private static final int REACH = 8;
    /** Further from the middle height, it is a cliff or a wall next to the building, not its ground. */
    private static final int STEEPEST = 4;
    /** Land which is that much higher than the one next to it, and thin, is a wall. */
    private static final int WALL = 2;
    /** Numbers of {@link Grid#near}: a side, another side, and the corner between them. */
    private static final int[][] SQUARES = {{0, 2, 4}, {0, 3, 5}, {1, 2, 6}, {1, 3, 7}};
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
    /** What is under each surface which was needed, from the top down. */
    private final Map<Surface, List<B>> layers = new HashMap<>();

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
        Predicate<Cell> isLeft = cell -> selected.contains(cell) && !arrivals.contains(cell);
        for (List<Column> hole : new Grid(left, 0).pieces()) {
            // The other holes are in it too: the land may be beyond them
            Grid grid = new Grid(hole, AROUND);
            boolean isInside = hole.stream().noneMatch(column -> soil.isOpen(world.apply(column.at(top + 1))));
            @Nullable
            Surface[] land = this.land(grid, left, bottom, top, isInside);
            int[] models = grid.nearest(number -> land[number] != null && land[number].isNatural);
            if (models[0] == Grid.NOTHING)
                continue;
            double[] heights = Arrays.stream(grid.nearest(number -> land[number] != null))
                    .mapToDouble(number -> land[number].height).toArray();
            grid.smooth(heights, number -> land[number] != null, SMOOTHINGS);
            for (int number = 0; number < grid.inside(); number++)
                this.fill(grid.column(number), (int) Math.round(heights[number]), bottom, land[models[number]], isLeft);
            List<Column> around = IntStream.range(grid.inside(), grid.size()).mapToObj(grid::column)
                    .filter(column -> !left.contains(column)).toList();
            for (int y = bottom; y <= top; y++)
                this.flood(hole, around, y, isLeft);
        }
    }

    /** Water comes back where it is nearly all around: on one side only, it would run over the land. */
    private void flood(List<Column> hole, List<Column> around, int y, Predicate<Cell> isLeft) {
        List<B> liquids = around.stream().map(column -> world.apply(column.at(y))).filter(soil::isLiquid).toList();
        if (liquids.size() * 2 <= around.size())
            return;
        for (Column column : hole) {
            Cell cell = column.at(y);
            if (isLeft.test(cell) && soil.isOpen(this.after(cell)))
                this.put(cell, liquids.getFirst());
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
        List<B> under = layers.computeIfAbsent(model,
                surface -> new ArrayList<>(List.of(soil.bare(world.apply(surface.cell())))));
        while (under.size() <= depth) {
            B next = world.apply(model.column.at(model.height - under.size()));
            under.add(soil.isNatural(next) ? soil.bare(next) : under.getLast());
        }
        return under.get(depth);
    }

    /** The land around, where it can be seen: neither under a tree nor under another building. */
    private @Nullable Surface[] land(Grid grid, Set<Column> left, int bottom, int top, boolean isInside) {
        @Nullable
        Surface[] all = new Surface[grid.size()];
        for (int number = grid.inside(); number < all.length; number++)
            if (!left.contains(grid.column(number)))
                all[number] = this.surface(grid.column(number), bottom, top, isInside);
        @Nullable
        Surface[] seen = new Surface[all.length];
        for (int number = grid.inside(); number < all.length; number++)
            if (all[number] != null && !isWall(number, grid, all))
                seen[number] = all[number];
        int[] sorted = Arrays.stream(seen).filter(Objects::nonNull).mapToInt(Surface::height).sorted().toArray();
        for (int number = 0; number < seen.length; number++)
            if (seen[number] != null && Math.abs(seen[number].height - sorted[sorted.length / 2]) > STEEPEST)
                seen[number] = null;
        return seen;
    }

    /** Somebody may build with stone too: it is higher than what is next to it, and nothing behind it is as high. */
    private static boolean isWall(int number, Grid grid, @Nullable Surface[] all) {
        int height = all[number].height;
        int[] near = grid.near(number);
        if (Arrays.stream(near)
                .noneMatch(next -> next != Grid.NOTHING && all[next] != null && all[next].height <= height - WALL))
            return false;
        // Two sides and the corner between them
        for (int[] square : SQUARES)
            if (Arrays.stream(square).map(side -> near[side])
                    .allMatch(next -> next != Grid.NOTHING && all[next] != null && all[next].height > height - WALL))
                return false;
        return true;
    }

    /**
     * @param isInside
     *            whether the building was inside the rock: what is around it may have no top
     */
    private @Nullable Surface surface(Column column, int bottom, int top, boolean isInside) {
        int highest = top + REACH;
        B above = world.apply(column.at(highest + 1));
        for (int y = highest; y >= bottom - REACH; y--) {
            B block = world.apply(column.at(y));
            if (this.isGround(block)) {
                if (soil.isOpen(above))
                    return new Surface(column, y, soil.isNatural(block));
                // From the rock over a cave, down to its floor
                if (!this.isGround(above))
                    return null;
            }
            above = block;
        }
        return isInside && this.isGround(above)
                ? new Surface(column, highest, soil.isNatural(world.apply(column.at(highest))))
                : null;
    }

    private boolean isGround(B block) {
        return soil.isNatural(block) || soil.isWorked(block);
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
            B filler = gap.size() > DEEPEST || !soil.holds(this.after(base)) ? null : this.filler(base, under);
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
}
