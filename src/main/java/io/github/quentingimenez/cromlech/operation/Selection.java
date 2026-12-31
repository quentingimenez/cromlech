/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.operation;

import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.Column;
import io.github.quentingimenez.cromlech.core.Layers;
import io.github.quentingimenez.cromlech.core.Polygon;
import io.github.quentingimenez.cromlech.project.Height;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.project.ShapeKind;
import io.github.quentingimenez.cromlech.world.BlockFilter;
import io.github.quentingimenez.cromlech.world.Content;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;

/** The blocks a project chooses in the world as it is now. */
public record Selection(Set<Column> columns, int bottom, int top, Set<Cell> cells) {
    /** The blocks next to the chosen ones tell which air is a room. */
    private static final int NEXT = 1;

    public static Selection of(Project project, ServerLevel level, int largestVolume) throws Refusal {
        List<BlockPos> points = project.points();
        if (points.size() < 2)
            throw new Refusal("too_few_points", points.size(), project.kind() == ShapeKind.BOX ? 2 : 3);
        Set<Column> columns = columns(project, largestVolume);
        checkLoaded(columns, NEXT, level);
        // They may be anywhere, whatever the shape
        checkLoaded(project.added().stream().map(pos -> Content.cell(pos).column()).toList(), NEXT, level);
        BlockFilter ignored = new BlockFilter(project.ignored());
        Height height = project.height().orElseGet(() -> guessHeight(points, columns, level, ignored));
        long volume = columns.size() * (height.top() - (long) height.bottom() + 1);
        if (volume > largestVolume)
            throw new Refusal("too_large", volume, largestVolume);

        Set<Cell> cells = new HashSet<>();
        for (Column column : columns)
            for (int y = height.bottom(); y <= height.top(); y++)
                if (!ignored.test(level.getBlockState(new BlockPos(column.x(), y, column.z()))))
                    cells.add(column.at(y));
        project.removed().forEach(pos -> cells.remove(Content.cell(pos)));
        project.added().forEach(pos -> cells.add(Content.cell(pos)));
        return new Selection(columns, height.bottom(), height.top(), cells);
    }

    /** Reading a far place would load it, or even create it, and stop the server for seconds. */
    public static void checkLoaded(Collection<Column> columns, ServerLevel level) throws Refusal {
        checkLoaded(columns, 0, level);
    }

    /**
     * @param around
     *            how far around these columns, less than a chunk
     */
    static void checkLoaded(Collection<Column> columns, int around, ServerLevel level) throws Refusal {
        Set<ChunkPos> chunks = new HashSet<>();
        for (Column column : columns)
            for (int x = column.x() - around >> 4; x <= column.x() + around >> 4; x++)
                for (int z = column.z() - around >> 4; z <= column.z() + around >> 4; z++)
                    chunks.add(new ChunkPos(x, z));
        checkChunks(chunks, level);
    }

    public static void checkChunks(Set<ChunkPos> chunks, ServerLevel level) throws Refusal {
        for (ChunkPos chunk : chunks)
            if (level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) == null)
                throw new NotLoaded(chunk);
    }

    private static Set<Column> columns(Project project, int largestVolume) throws Refusal {
        List<Column> corners = project.points().stream().map(pos -> new Column(pos.getX(), pos.getZ())).toList();
        if (project.kind() == ShapeKind.POLYGON) {
            Optional<Polygon.Problem> problem = Polygon.check(corners);
            if (problem.isPresent())
                throw new Refusal("polygon." + problem.get().name().toLowerCase(Locale.ROOT));
            Set<Column> columns = Polygon.columns(corners, largestVolume);
            // Before it is told to be too far: no walk would help
            if (columns.size() > largestVolume)
                throw new Refusal("polygon.too_large");
            return columns;
        }
        int west = corners.stream().mapToInt(Column::x).min().orElseThrow();
        int east = corners.stream().mapToInt(Column::x).max().orElseThrow();
        int north = corners.stream().mapToInt(Column::z).min().orElseThrow();
        int south = corners.stream().mapToInt(Column::z).max().orElseThrow();
        long area = (east - (long) west + 1) * (south - (long) north + 1);
        if (area > largestVolume)
            throw new Refusal("too_large", area, largestVolume);
        Set<Column> columns = new HashSet<>();
        for (int x = west; x <= east; x++)
            for (int z = north; z <= south; z++)
                columns.add(new Column(x, z));
        return columns;
    }

    // From the lowest point up to the first layer with nothing in it: the points are often all on the ground
    private static Height guessHeight(List<BlockPos> points, Set<Column> columns, ServerLevel level,
            BlockFilter ignored) {
        int bottom = points.stream().mapToInt(BlockPos::getY).min().orElseThrow();
        int highest = points.stream().mapToInt(BlockPos::getY).max().orElseThrow();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        return new Height(bottom, Layers.top(highest, level.getMaxY(), y -> columns.stream().anyMatch(column -> {
            BlockState state = level.getBlockState(pos.set(column.x(), y, column.z()));
            return !state.isAir() && !ignored.test(state);
        })));
    }

    /** What the building turns around: the middle of its lowest layer. */
    public Cell pivot() {
        int west = columns.stream().mapToInt(Column::x).min().orElseThrow();
        int east = columns.stream().mapToInt(Column::x).max().orElseThrow();
        int north = columns.stream().mapToInt(Column::z).min().orElseThrow();
        int south = columns.stream().mapToInt(Column::z).max().orElseThrow();
        return new Cell(Math.floorDiv(west + east, 2), bottom, Math.floorDiv(north + south, 2));
    }
}
