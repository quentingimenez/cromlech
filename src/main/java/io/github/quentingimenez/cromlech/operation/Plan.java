/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.operation;

import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.ChangeSet;
import io.github.quentingimenez.cromlech.core.Column;
import io.github.quentingimenez.cromlech.core.Landscape;
import io.github.quentingimenez.cromlech.core.Motion;
import io.github.quentingimenez.cromlech.core.Outline;
import io.github.quentingimenez.cromlech.core.Planner;
import io.github.quentingimenez.cromlech.core.Segment;
import io.github.quentingimenez.cromlech.project.Height;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.WorldPalette;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** A project with the world as it is now: what is chosen, and what would change. */
public record Plan(Project project, ServerLevel level, Selection selection, Cell pivot, ChangeSet<Content> changes) {
    public static Plan of(Project project, ServerLevel level, int largestVolume) throws Refusal {
        Selection selection = Selection.of(project, level, largestVolume);
        Cell pivot = selection.pivot();
        Selection.checkLoaded(arrival(project.motion(), selection, pivot), level);
        Selection.checkLoaded(
                project.added().stream().map(pos -> project.motion().apply(Content.cell(pos), pivot).column()).toList(),
                level);
        if (project.healsGround() && !project.isCopy())
            Selection.checkLoaded(columns(selection), Landscape.AROUND, level);
        WorldPalette palette = new WorldPalette(level);
        ChangeSet<Content> changes = Planner.plan(selection.cells(), pivot, project.motion(), project.isCopy(), palette,
                cell -> Content.read(level, Content.pos(cell)), project.healsGround() ? palette : null);
        // A move changes twice what is chosen at most: the rest is ground
        if (changes.changes().size() > 2L * largestVolume)
            throw new Refusal("too_large", changes.changes().size(), 2L * largestVolume);
        for (Cell cell : changes.changes().keySet())
            if (level.isOutsideBuildHeight(cell.y()))
                throw new Refusal("out_of_world");
        return new Plan(project, level, selection, pivot, changes);
    }

    /** The project once applied: around the building where it is now, with nothing left to do. */
    public Project projectAfter() {
        // Another copy may be wanted a little further
        if (project.isCopy())
            return project;
        Motion motion = project.motion();
        Function<List<BlockPos>, List<BlockPos>> moved = positions -> positions.stream()
                .map(pos -> Content.pos(motion.apply(Content.cell(pos), pivot))).toList();
        int up = motion.shift().y();
        return project.withPoints(moved.apply(project.points()))
                .withExceptions(moved.apply(project.added()), moved.apply(project.removed()))
                .withHeight(Optional.of(new Height(selection.bottom() + up, selection.top() + up)))
                .withMotion(Motion.NONE, false);
    }

    /** Also those of the blocks chosen one by one, out of the shape. */
    private static Set<Column> columns(Selection selection) {
        return selection.cells().stream().map(Cell::column).collect(Collectors.toSet());
    }

    private static Set<Column> arrival(Motion motion, Selection selection, Cell pivot) {
        Set<Column> columns = new HashSet<>();
        for (Column column : selection.columns())
            columns.add(motion.apply(column.at(0), pivot).column());
        return columns;
    }

    public List<Segment> outlineBefore() {
        return Outline.of(selection.columns(), selection.bottom(), selection.top());
    }

    public List<Segment> outlineAfter() {
        Set<Column> columns = arrival(project.motion(), selection, pivot);
        int up = project.motion().shift().y();
        return Outline.of(columns, selection.bottom() + up, selection.top() + up);
    }
}
