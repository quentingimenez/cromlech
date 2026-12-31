/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import io.github.quentingimenez.cromlech.core.ChangeSet.Change;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import org.jetbrains.annotations.Nullable;

/** Fills the hole a building leaves like the land around it, and holds the building up where it arrives. */
public final class Landscape<B> {
    /** How far around a building the land is read. */
    public static final int AROUND = 3;
    /** How far above or under a selection the land may be. */
    private static final int REACH = 8;
    /** Further from the middle height, it is a cliff or a wall next to the building, unless a slope goes there. */
    private static final int STEEPEST = 4;
    /** Land which is that much higher than the one next to it, and thin, is a wall. */
    private static final int WALL = 2;
    /** Numbers of {@link Grid#near}: a side, another side, and the corner between them. */
    private static final int[][] SQUARES = {{0, 2, 4}, {0, 3, 5}, {1, 2, 6}, {1, 3, 7}};
    private static final List<Cell> SIDES = List.of(new Cell(1, 0, 0), new Cell(-1, 0, 0), new Cell(0, 0, 1),
            new Cell(0, 0, -1));
    private static final int SMOOTHINGS = 64;
    /** Higher than everything: nothing was built over it. */
    private static final int NO_COVER = Integer.MAX_VALUE;
    /** Over a deeper place, the building stays in the air. */
    private static final int DEEPEST = 12;

    /**
     * @param cover
     *            how high what was built over it is: a floor, or a roof
     * @param isRock
     *            whether there is nothing but rock as far as one looks up and down: this is not its top
     */
    private record Surface(Column column, int height, int cover, boolean isNatural, boolean isRock) {
        Cell cell() {
            return column.at(height);
        }
    }

    private final Soil<B> soil;
    private final Function<Cell, B> world;
    private final Map<Cell, Change<B>> changes;
    /** What is under each surface which was needed, from the top down. */
    private final Map<Surface, List<B>> layers = new HashMap<>();
    private final Map<Column, Optional<Surface>> surfaces = new HashMap<>();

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
            boolean isInside = hole.stream().noneMatch(column -> soil.givesWay(world.apply(column.at(top + 1))));
            @Nullable
            Surface[] seen = this.land(grid, left, taken, bottom, top, isInside, false);
            // In the middle of a square or of a field
            boolean isPaved = Arrays.stream(seen, grid.inside(), seen.length)
                    .noneMatch(surface -> surface != null && surface.isNatural);
            @Nullable
            Surface[] land = isPaved ? this.land(grid, left, taken, bottom, top, isInside, true) : seen;
            // Under what is left of the hole itself, there is only what goes away
            int[] models = grid
                    .nearest(number -> number >= grid.inside() && land[number] != null && land[number].isNatural);
            // Nothing to be seen: under a ship, the sea is too deep
            if (models[0] == Grid.NOTHING)
                continue;
            double[] heights = Arrays.stream(grid.nearest(number -> land[number] != null))
                    .mapToDouble(number -> land[number].height).toArray();
            grid.smooth(heights, number -> land[number] != null, SMOOTHINGS);
            for (int number = 0; number < grid.inside(); number++) {
                Column column = grid.column(number);
                int ground = (int) Math.round(heights[number]);
                // At the edge of a cliff, it would hang in the air
                if (this.untouched(column, taken, bottom, top)
                        .filter(surface -> surface.height < bottom - 1 && surface.cover > ground + WALL).isEmpty())
                    this.fill(column, ground, bottom, land[models[number]], isLeft);
            }
        }
        this.flood(selected, isLeft);
    }

    /** Water comes back where nothing dry touches it: elsewhere it would run away. */
    private void flood(Set<Cell> selected, Predicate<Cell> isLeft) {
        Set<Cell> empty = new HashSet<>();
        for (Cell cell : selected)
            if (isLeft.test(cell) && this.isDry(cell))
                empty.add(cell);
        // From the bottom up: water lies on water
        List<Cell> cells = new ArrayList<>(empty);
        Set<Cell> left = new HashSet<>(empty);
        cells.sort(Comparator.comparingInt(Cell::y));
        for (Cell first : cells) {
            if (!left.remove(first))
                continue;
            List<Cell> pool = new ArrayList<>(List.of(first));
            B liquid = null;
            boolean isKept = true;
            for (int at = 0; at < pool.size(); at++) {
                Cell cell = pool.get(at);
                isKept &= !this.isDry(below(cell));
                for (Cell side : SIDES) {
                    Cell next = cell.plus(side);
                    if (empty.contains(next)) {
                        if (left.remove(next))
                            pool.add(next);
                        continue;
                    }
                    isKept &= !this.isDry(next);
                    B there = soil.liquid(this.after(next));
                    liquid = there == null ? liquid : there;
                }
            }
            if (liquid != null && isKept)
                for (Cell cell : pool)
                    this.put(cell, liquid);
        }
    }

    private boolean isDry(Cell cell) {
        B block = this.after(cell);
        return soil.isOpen(block) && soil.liquid(block) == null;
    }

    private void fill(Column column, int ground, int bottom, Surface model, Predicate<Cell> isLeft) {
        Integer surface = null;
        for (int y = ground; y >= bottom; y--) {
            Cell cell = column.at(y);
            if (!isLeft.test(cell))
                continue;
            if (surface == null)
                // No grass right under a floor, nor in the filled cellar of a garden
                surface = soil.givesWay(this.after(column.at(y + 1))) ? y : Math.max(ground, y + 1);
            this.put(cell, this.layer(model, surface - y));
        }
    }

    /** What there is that deep in the land next to it. */
    private B layer(Surface model, int depth) {
        List<B> under = layers.computeIfAbsent(model, surface -> new ArrayList<>(List.of(this.top(surface))));
        while (under.size() <= depth) {
            B next = world.apply(model.column.at(model.height - under.size()));
            under.add(soil.isNatural(next) ? soil.bare(next) : under.getLast());
        }
        return under.get(depth);
    }

    /** What the land is made of: right under a path or a pavement, if there is one. */
    private B top(Surface surface) {
        B top = world.apply(surface.cell());
        return soil.bare(soil.isNatural(top) ? top : world.apply(below(surface.cell())));
    }

    /**
     * The land around, where it can be seen: neither under a tree nor under another building. Also under the edges of
     * what leaves, where nothing of it was in the land.
     */
    private @Nullable Surface[] land(Grid grid, Set<Column> left, Set<Cell> taken, int bottom, int top,
            boolean isInside, boolean isPaved) {
        @Nullable
        Surface[] all = new Surface[grid.size()];
        for (int number = 0; number < all.length; number++) {
            Column column = grid.column(number);
            if (number < grid.inside() || !left.contains(column))
                all[number] = (isPaved && number >= grid.inside()
                        ? this.pavement(column, bottom, top)
                        : this.untouched(column, taken, bottom, top)).orElse(null);
        }
        // A room has a floor next to it, at its own level. What is inside the rock has none
        boolean isInRock = isInside && Arrays.stream(all, grid.inside(), all.length).noneMatch(
                surface -> surface != null && !surface.isRock && surface.height >= bottom - 1 && surface.height < top);
        for (int number = 0; number < all.length; number++)
            if (all[number] != null
                    && (isInRock ? all[number].height < top : all[number].isRock || all[number].height > top + 1))
                all[number] = null;
        // Under a floor which is as low as the land, there is a cave: one walks on the floor
        int middle = middle(sure(grid, all));
        for (int number = 0; number < all.length; number++)
            // The building itself has land under it only where one can stand there
            if (all[number] != null && all[number].cover <= (number < grid.inside() ? middle + WALL : middle))
                all[number] = null;
        @Nullable
        Surface[] seen = new Surface[all.length];
        for (int number = 0; number < all.length; number++)
            // Nobody builds a wall as low as the land: this is the bank of a canal
            if (all[number] != null && (all[number].height <= middle || !this.isWall(number, grid, all)))
                seen[number] = all[number];
        return hill(grid, seen);
    }

    /**
     * Around the hole, what is under the sky, or under a roof which is high over it: under a floor, it may be a cellar.
     */
    private static Set<Surface> sure(Grid grid, @Nullable Surface[] land) {
        Set<Surface> all = Arrays.stream(land, grid.inside(), land.length).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Surface> open = all.stream().filter(surface -> surface.cover == NO_COVER).collect(Collectors.toSet());
        int floor = middle(open.isEmpty() ? all : open) + WALL;
        Set<Surface> sure = all.stream().filter(surface -> surface.cover > floor).collect(Collectors.toSet());
        return sure.isEmpty() ? all : sure;
    }

    private static int middle(Set<Surface> land) {
        int[] sorted = land.stream().mapToInt(Surface::height).sorted().toArray();
        return sorted.length == 0 ? 0 : sorted[sorted.length / 2];
    }

    /**
     * What is near the middle height, and all that goes on from there without a cliff: a steep hill is still land, and
     * so is what one walks to under a roof.
     */
    private static @Nullable Surface[] hill(Grid grid, @Nullable Surface[] seen) {
        Set<Surface> sure = sure(grid, seen);
        int middle = middle(sure);
        @Nullable
        Surface[] hill = new Surface[seen.length];
        List<Integer> open = new ArrayList<>();
        for (int number = 0; number < seen.length; number++)
            if (sure.contains(seen[number]) && Math.abs(seen[number].height - middle) <= STEEPEST) {
                hill[number] = seen[number];
                open.add(number);
            }
        while (!open.isEmpty()) {
            int number = open.removeLast();
            for (int next : grid.near(number))
                if (next != Grid.NOTHING && seen[next] != null && hill[next] == null
                        && Math.abs(seen[next].height - seen[number].height) <= WALL) {
                    hill[next] = seen[next];
                    open.add(next);
                }
        }
        return hill;
    }

    /**
     * Somebody may build with stone too: it is higher than what is next to it, of something else, and nothing behind it
     * is as high.
     */
    private boolean isWall(int number, Grid grid, @Nullable Surface[] all) {
        int height = all[number].height;
        int[] near = grid.near(number);
        List<Surface> lower = Arrays.stream(near).filter(next -> next != Grid.NOTHING).mapToObj(next -> all[next])
                .filter(next -> next != null && next.height <= height - WALL).toList();
        B top = this.layer(all[number], 0);
        if (lower.isEmpty() || lower.stream().anyMatch(next -> this.layer(next, 0).equals(top)))
            return false;
        // Two sides and the corner between them
        for (int[] square : SQUARES)
            if (Arrays.stream(square).map(side -> near[side])
                    .allMatch(next -> next != Grid.NOTHING && all[next] != null && all[next].height > height - WALL))
                return false;
        return true;
    }

    /** Nothing where something which leaves was in the land, or lay on it. */
    private Optional<Surface> untouched(Column column, Set<Cell> taken, int bottom, int top) {
        return surfaces.computeIfAbsent(column, any -> this.surface(any, bottom, top))
                .filter(surface -> !taken.contains(surface.cell()) && !taken.contains(column.at(surface.height + 1)));
    }

    private Optional<Surface> surface(Column column, int bottom, int top) {
        int highest = top + REACH;
        int cover = NO_COVER;
        B above = world.apply(column.at(highest + 1));
        for (int y = highest; y >= bottom - REACH; y--) {
            B block = world.apply(column.at(y));
            if (this.isGround(block)) {
                if (soil.givesWay(above))
                    return Optional.of(new Surface(column, y, cover, soil.isNatural(block), false));
                // From the rock over a cave, down to its floor
                if (!this.isGround(above))
                    return Optional.empty();
            } else if (soil.covers(block)) {
                cover = y;
            }
            above = block;
        }
        return this.isGround(above)
                ? Optional.of(
                        new Surface(column, highest, NO_COVER, soil.isNatural(world.apply(column.at(highest))), true))
                : Optional.empty();
    }

    /** Where one walks without seeing the land right under it: on a pavement, or between the plants of a field. */
    private Optional<Surface> pavement(Column column, int bottom, int top) {
        int y = top + REACH;
        while (y > bottom - REACH && soil.givesWay(world.apply(column.at(y))))
            y--;
        if (!soil.holds(world.apply(column.at(y))))
            y--;
        return soil.isNatural(world.apply(column.at(y - 1)))
                ? Optional.of(new Surface(column, y, NO_COVER, true, false))
                : Optional.empty();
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
            for (; gap.size() <= DEEPEST && soil.givesWay(this.after(base)); base = below(base))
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
