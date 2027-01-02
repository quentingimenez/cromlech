/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.operation;

import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.CellSet;
import io.github.quentingimenez.cromlech.core.Column;
import io.github.quentingimenez.cromlech.core.ColumnSet;
import io.github.quentingimenez.cromlech.core.Layers;
import io.github.quentingimenez.cromlech.core.Motion;
import io.github.quentingimenez.cromlech.core.Polygon;
import io.github.quentingimenez.cromlech.core.Straight;
import io.github.quentingimenez.cromlech.project.Height;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.project.ShapeKind;
import io.github.quentingimenez.cromlech.world.BlockFilter;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.Scene;
import io.github.quentingimenez.cromlech.world.WorldPalette;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** The blocks a project chooses in the world as it is now. */
public record Selection(Shape shape, Set<Cell> cells) {
    /** What the points draw, before looking at each block. */
    public record Shape(Set<Column> columns, int bottom, int top) {
        boolean holds(BlockPos pos) {
            return pos.getY() >= bottom && pos.getY() <= top && columns.contains(new Column(pos.getX(), pos.getZ()));
        }

        Shape moved(Cell by) {
            if (by.equals(Cell.ZERO))
                return this;
            ColumnSet moved = new ColumnSet();
            columns.forEach(column -> moved.add(column.x() + by.x(), column.z() + by.z()));
            return new Shape(moved, bottom + by.y(), top + by.y());
        }
    }

    /** The blocks next to the chosen ones tell which air is a room. */
    private static final int NEXT = 1;

    public static Selection of(Project project, Scene scene, int largestVolume) throws Refusal {
        ServerLevel level = scene.level();
        List<BlockPos> points = project.points();
        if (points.size() < 2)
            throw new Refusal("too_few_points", points.size(), project.kind() == ShapeKind.BOX ? 2 : 3);
        Set<Column> columns = columns(project, scene, largestVolume);
        int lowest = project.height().map(Height::bottom)
                .orElseGet(() -> points.stream().mapToInt(BlockPos::getY).min().orElseThrow());
        prepare(scene, columns, NEXT, lowest - NEXT, project.height().map(Height::top).orElse(level.getMaxY()) + NEXT);
        // They may be anywhere, whatever the shape
        for (BlockPos pos : project.added())
            prepare(scene, Set.of(Content.cell(pos).column()), NEXT, pos.getY() - NEXT, pos.getY() + NEXT);
        Predicate<BlockPos> isLeft = left(project, scene);
        Height height = project.height().orElseGet(() -> guessHeight(points, columns, scene, isLeft, largestVolume));
        long volume = columns.size() * (height.top() - (long) height.bottom() + 1);
        if (volume > largestVolume)
            throw new TooLarge("too_large", largestVolume);

        CellSet cells = new CellSet();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (Column column : columns)
            for (int y = height.bottom(); y <= height.top(); y++)
                if (!isLeft.test(pos.set(column.x(), y, column.z())))
                    cells.add(column.x(), y, column.z());
        project.removed().forEach(one -> cells.remove(Content.cell(one)));
        project.added().forEach(one -> cells.add(Content.cell(one)));
        return new Selection(new Shape(columns, height.bottom(), height.top()), cells);
    }

    public Set<Column> columns() {
        return shape.columns();
    }

    public int bottom() {
        return shape.bottom();
    }

    public int top() {
        return shape.top();
    }

    /** Whether a block is chosen, without looking at the others. */
    static boolean isChosen(Project project, Shape shape, Scene scene, BlockPos pos) {
        return project.added().contains(pos)
                || shape.holds(pos) && !project.removed().contains(pos) && !left(project, scene).test(pos);
    }

    /** Whether a block is not of the building: ignored everywhere, or there before it came, and still there. */
    private static Predicate<BlockPos> left(Project project, Scene scene) {
        BlockFilter ignored = new BlockFilter(project.ignored());
        Map<Cell, Block> land = new HashMap<>();
        project.land()
                .forEach((name, places) -> Optional.ofNullable(Identifier.tryParse(name))
                        .flatMap(BuiltInRegistries.BLOCK::getOptional)
                        .ifPresent(block -> places.forEach(cell -> land.put(cell, block))));
        // The same few blocks come again and again
        Map<BlockState, Boolean> known = new IdentityHashMap<>();
        return pos -> {
            BlockState state = scene.state(pos);
            if (known.computeIfAbsent(state, ignored::test))
                return true;
            Block before = land.isEmpty() ? null : land.get(Content.cell(pos));
            return before != null && WorldPalette.isSame(before, state.getBlock());
        };
    }

    /** Reading a far place would load it, or even create it, and stop the server for seconds. */
    public static void checkChunks(Set<ChunkPos> chunks, ServerLevel level) throws Refusal {
        ChunkPos missing = new Scene(level).prepare(chunks, 0, 0);
        if (missing != null)
            throw new NotLoaded(missing);
    }

    /**
     * Makes these columns ready to be read, between two heights.
     *
     * @param around
     *            how far around them, less than a chunk
     */
    public static void prepare(Scene scene, Collection<Column> columns, int around, int bottom, int top)
            throws Refusal {
        Set<ChunkPos> chunks = new HashSet<>();
        for (Column column : columns)
            for (int x = column.x() - around >> 4; x <= column.x() + around >> 4; x++)
                for (int z = column.z() - around >> 4; z <= column.z() + around >> 4; z++)
                    chunks.add(new ChunkPos(x, z));
        ChunkPos missing = scene.prepare(chunks, bottom, top);
        if (missing != null)
            throw new NotLoaded(missing);
    }

    private static Set<Column> columns(Project project, Scene scene, int largestVolume) throws Refusal {
        ShapeKind kind = project.kind();
        List<Column> corners = corners(project, kind);
        if (kind != ShapeKind.BOX) {
            // Before it is told to be too far: no walk would help
            if (Polygon.area(corners) > largestVolume)
                throw new TooLarge("polygon.too_large");
            // Asked again each second as long as they are too far: the other columns can wait
            checkLoaded(scene, corners);
            Set<Column> columns = Polygon.columns(corners, largestVolume);
            if (columns.size() > largestVolume)
                throw new TooLarge("polygon.too_large");
            return columns;
        }
        int west = corners.stream().mapToInt(Column::x).min().orElseThrow();
        int east = corners.stream().mapToInt(Column::x).max().orElseThrow();
        int north = corners.stream().mapToInt(Column::z).min().orElseThrow();
        int south = corners.stream().mapToInt(Column::z).max().orElseThrow();
        long area = (east - (long) west + 1) * (south - (long) north + 1);
        if (area > largestVolume)
            throw new TooLarge("too_large", largestVolume);
        checkLoaded(scene, corners);
        ColumnSet columns = new ColumnSet();
        for (int x = west; x <= east; x++)
            for (int z = north; z <= south; z++)
                columns.add(x, z);
        return columns;
    }

    /** The corners of a shape, or why the points do not draw it. */
    static List<Column> corners(Project project, ShapeKind kind) throws Refusal {
        List<Column> corners = project.corners();
        if (kind == ShapeKind.BOX)
            return corners;
        Optional<Polygon.Problem> problem = Polygon.check(corners);
        if (problem.isPresent())
            throw new Refusal("polygon." + problem.get().name().toLowerCase(Locale.ROOT));
        return kind == ShapeKind.POLYGON
                ? corners
                : Straight.around(corners).orElseThrow(() -> new Refusal("straight.unclear"));
    }

    private static void checkLoaded(Scene scene, List<Column> corners) throws Refusal {
        prepare(scene, corners, NEXT, scene.level().getMinY(), scene.level().getMinY());
    }

    // From the lowest point up to the first layer with nothing in it: the points are often all on the ground
    private static Height guessHeight(List<BlockPos> points, Set<Column> columns, Scene scene,
            Predicate<BlockPos> isLeft, int largestVolume) {
        int bottom = points.stream().mapToInt(BlockPos::getY).min().orElseThrow();
        int highest = points.stream().mapToInt(BlockPos::getY).max().orElseThrow();
        // One layer more than allowed is enough to refuse it
        int enough = Math.max(highest, bottom + largestVolume / columns.size());
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        return new Height(bottom, Layers.top(highest, Math.min(scene.level().getMaxY(), enough),
                y -> columns.stream().anyMatch(column -> {
                    pos.set(column.x(), y, column.z());
                    return !scene.state(pos).isAir() && !isLeft.test(pos);
                })));
    }

    /** What the building turns around, in half blocks. */
    public Cell pivot() {
        return Motion.pivot(shape.columns());
    }
}
