/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.operation;

import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.Motion;
import io.github.quentingimenez.cromlech.core.Segment;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.world.Content;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.jetbrains.annotations.Nullable;

/** The outlines of a project, which are still right when it is only pushed: nothing has to be worked out again. */
public record Sketch(Project project, Selection.Shape shape, List<Segment> before, List<Segment> after) {
    static Sketch of(Plan plan) {
        return new Sketch(plan.project(), plan.selection().shape(), plan.outlineBefore(), plan.outlineAfter());
    }

    /** The same shape in the same place: only blocks in it may be chosen or not. */
    boolean isShapeOf(Project now) {
        return now.points().equals(project.points()) && now.kind() == project.kind()
                && now.height().equals(project.height()) && now.dimension().equals(project.dimension());
    }

    /** The outlines of the project as it is now, or nothing when it does not have the same shape any more. */
    @Nullable
    Sketch on(Project now) {
        if (now.points().size() != project.points().size() || now.points().isEmpty() || now.kind() != project.kind()
                || !now.dimension().equals(project.dimension()))
            return null;
        BlockPos by = now.points().getFirst().subtract(project.points().getFirst());
        if (!now.points().equals(project.points().stream().map(pos -> pos.offset(by)).toList())
                || !now.height().equals(project.height().map(height -> height.moved(by.getY()))))
            return null;
        Motion motion = now.motion();
        Motion old = project.motion();
        if (motion.turns() != old.turns() || motion.isMirrored() != old.isMirrored())
            return null;
        Cell moved = Content.cell(by);
        Cell pushed = moved.plus(new Cell(motion.shift().x() - old.shift().x(), motion.shift().y() - old.shift().y(),
                motion.shift().z() - old.shift().z()));
        return new Sketch(now, shape.moved(moved), moved(before, moved), moved(after, pushed));
    }

    private static List<Segment> moved(List<Segment> lines, Cell by) {
        if (by.equals(Cell.ZERO))
            return lines;
        return lines.stream().map(line -> new Segment(line.from().plus(by), line.to().plus(by))).toList();
    }

    /** What can be told before anything is worked out. */
    void check(ServerLevel level) throws Refusal {
        Set<ChunkPos> chunks = new HashSet<>();
        Stream.concat(before.stream(), after.stream()).flatMap(line -> Stream.of(line.from(), line.to()))
                .forEach(corner -> chunks.add(new ChunkPos(corner.x() >> 4, corner.z() >> 4)));
        int bottom = after.stream().mapToInt(line -> line.from().y()).min().orElse(level.getMinY());
        int top = after.stream().mapToInt(line -> line.to().y()).max().orElse(bottom) - 1;
        if (bottom > level.getMaxY() || top < level.getMinY())
            throw new Refusal("out_of_world");
        for (ChunkPos chunk : chunks)
            if (level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) == null)
                throw new NotLoaded(chunk);
    }
}
