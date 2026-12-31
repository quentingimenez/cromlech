/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.operation;

import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.ChangeSet;
import io.github.quentingimenez.cromlech.core.Column;
import io.github.quentingimenez.cromlech.core.ColumnSet;
import io.github.quentingimenez.cromlech.core.Landscape;
import io.github.quentingimenez.cromlech.core.Motion;
import io.github.quentingimenez.cromlech.core.Outline;
import io.github.quentingimenez.cromlech.core.Planner;
import io.github.quentingimenez.cromlech.core.Runs;
import io.github.quentingimenez.cromlech.core.Segment;
import io.github.quentingimenez.cromlech.project.Height;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.Scene;
import io.github.quentingimenez.cromlech.world.WorldPalette;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

/** A project with the world as it is now: what is chosen, and what would change. */
public record Plan(Project project, Scene scene, Selection selection, Cell pivot, ChangeSet<Content> changes) {
    /** The blocks next to those which change tell whether they hold. */
    private static final int NEXT = 1;
    /** How far the ground is looked at, up and down: the rest is only read when it is needed. */
    private static final int GROUND = 24;

    public static Plan of(Project project, Scene scene, int largestVolume) throws Refusal {
        ServerLevel level = scene.level();
        Selection selection = Selection.of(project, scene, largestVolume);
        Cell pivot = selection.pivot();
        // Nothing of it can be in the world: said before the far places are looked for
        int up = project.motion().shift().y();
        if (selection.bottom() + (long) up > level.getMaxY() || selection.top() + (long) up < level.getMinY())
            throw new Refusal("out_of_world");
        int under = project.healsGround() ? GROUND : NEXT;
        Selection.prepare(scene, arrival(project.motion(), selection, pivot), NEXT, selection.bottom() + up - under,
                selection.top() + up + NEXT);
        for (BlockPos pos : project.added()) {
            Cell to = project.motion().apply(Content.cell(pos), pivot);
            Selection.prepare(scene, Set.of(to.column()), NEXT, to.y() - under, to.y() + NEXT);
        }
        if (project.healsGround() && !project.isCopy())
            Selection.prepare(scene, columns(selection), Landscape.AROUND, selection.bottom() - GROUND,
                    selection.top() + GROUND);
        WorldPalette palette = new WorldPalette(level);
        ChangeSet<Content> changes = Planner.plan(selection.cells(), pivot, project.motion(), project.isCopy(), palette,
                scene::read, project.healsGround() ? palette : null);
        // A move changes twice what is chosen at most: the rest is ground
        if (changes.changes().size() > 2L * largestVolume)
            throw new TooLarge("too_large", largestVolume);
        for (Cell cell : changes.changes().keySet())
            if (level.isOutsideBuildHeight(cell.y()))
                throw new Refusal("out_of_world");
        return new Plan(project, scene, selection, pivot, changes);
    }

    public ServerLevel level() {
        return scene.level();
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
                .withMotion(Motion.NONE, false).withLand(this.landAfter());
    }

    /** What will be inside the outline without having come with the building. */
    private Map<String, Runs> landAfter() {
        Map<String, List<Cell>> land = new HashMap<>();
        for (Column column : selection.columns())
            for (int y = selection.bottom(); y <= selection.top(); y++) {
                Cell from = column.at(y);
                if (selection.cells().contains(from) && !scene.state(from.x(), y, from.z()).isAir())
                    continue;
                Cell to = project.motion().apply(from, pivot);
                Content after = changes.changes().after(to.x(), to.y(), to.z());
                BlockState there = after == null ? scene.state(to.x(), to.y(), to.z()) : after.state();
                if (!there.isAir())
                    land.computeIfAbsent(BuiltInRegistries.BLOCK.getKey(there.getBlock()).toString(),
                            name -> new ArrayList<>()).add(to);
            }
        return land.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, places -> Runs.of(places.getValue())));
    }

    /** Also those of the blocks chosen one by one, out of the shape. */
    private static Set<Column> columns(Selection selection) {
        ColumnSet columns = new ColumnSet();
        selection.cells().forEach(cell -> columns.add(cell.x(), cell.z()));
        return columns;
    }

    private static Set<Column> arrival(Motion motion, Selection selection, Cell pivot) {
        ColumnSet columns = new ColumnSet();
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
