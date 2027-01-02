/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.operation;

import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.Motion;
import io.github.quentingimenez.cromlech.project.Height;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.project.ShapeKind;
import io.github.quentingimenez.cromlech.world.BlockFilter;
import io.github.quentingimenez.cromlech.world.Content;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.level.Level;

/** One step of the work on a project. The commands, the wand, the menus and the programs all use these. */
@FunctionalInterface
public interface Edit {
    int MOST_POINTS = 200;
    int MOST_IGNORED = 50;
    int MOST_EXCEPTIONS = 5000;
    int MOST_GUESTS = 50;
    /** The width of the world: no sum of two moves goes over the numbers of the game. */
    int FURTHEST = 60_000_000;

    Project apply(Project project) throws Refusal;

    static Edit addPoint(BlockPos pos, ResourceKey<Level> dimension) {
        return project -> {
            if (project.points().size() >= MOST_POINTS)
                throw new Refusal("too_many_points", MOST_POINTS);
            if (project.points().contains(pos))
                throw new Refusal("point_exists", pos.toShortString());
            Project here = inDimension(project, dimension);
            return here.withPoints(points -> with(points, pos));
        };
    }

    // The first point tells where the project is
    private static Project inDimension(Project project, ResourceKey<Level> dimension) throws Refusal {
        if (project.points().isEmpty())
            return project.withDimension(dimension);
        if (!project.dimension().equals(dimension))
            throw new Refusal("other_dimension", project.dimension().identifier().toString());
        return project;
    }

    private static <T> List<T> with(List<T> list, T added) {
        list.add(added);
        return list;
    }

    static Edit removePoint(int index) {
        return project -> {
            checkPoint(project, index);
            if (project.points().size() == 1)
                return clearPoints().apply(project);
            return project.withPoints(points -> {
                points.remove(index);
                return points;
            });
        };
    }

    static Edit removeLastPoint() {
        return project -> {
            if (project.points().isEmpty())
                throw new Refusal("no_point_left");
            return removePoint(project.points().size() - 1).apply(project);
        };
    }

    static Edit movePoint(int index, BlockPos pos, ResourceKey<Level> dimension) {
        return project -> {
            checkPoint(project, index);
            int same = project.points().indexOf(pos);
            if (same >= 0 && same != index)
                throw new Refusal("point_exists", pos.toShortString());
            return inDimension(project, dimension).withPoints(points -> {
                points.set(index, pos);
                return points;
            });
        };
    }

    private static void checkPoint(Project project, int index) throws Refusal {
        if (index < 0 || index >= project.points().size())
            throw new Refusal("no_such_point", index + 1);
    }

    /** Starts the selection again. What was chosen block by block only made sense with it. */
    /** Without any point, what was decided for the last selection is over. What is ignored everywhere stays. */
    static Edit clearPoints() {
        return project -> project.withPoints(List.of()).withExceptions(List.of(), List.of())
                .withHeight(Optional.empty()).withMotion(Motion.NONE, false).withLand(Map.of())
                .withChosenShape(Optional.empty());
    }

    /** What the points draw, or nothing to let them tell. */
    static Edit shape(Optional<ShapeKind> kind) {
        return project -> project.withChosenShape(kind);
    }

    /** The next shape the points can draw. Once it is what they tell, they decide again. */
    static Edit nextShape() {
        return project -> {
            ShapeKind[] kinds = ShapeKind.values();
            Refusal refusal = null;
            for (int step = 1; step < kinds.length; step++) {
                ShapeKind next = kinds[(project.kind().ordinal() + step) % kinds.length];
                try {
                    // Otherwise the outline would disappear
                    Selection.corners(project, next);
                } catch (Refusal impossible) {
                    refusal = refusal == null ? impossible : refusal;
                    continue;
                }
                Project told = project.withChosenShape(Optional.empty());
                return told.kind() == next ? told : project.withChosenShape(Optional.of(next));
            }
            throw refusal;
        };
    }

    static Edit height(Optional<Height> height) {
        return project -> project.withHeight(height);
    }

    static Edit ignore(String name) {
        return project -> {
            String block = BlockFilter.check(name);
            if (project.ignored().contains(block))
                return project;
            if (project.ignored().size() >= MOST_IGNORED)
                throw new Refusal("too_many_ignored", MOST_IGNORED);
            return project.withIgnored(with(new ArrayList<>(project.ignored()), block));
        };
    }

    static Edit stopIgnoring(String name) {
        return project -> {
            // Without a check: the block may not exist any more
            String full = name.contains(":")
                    ? name
                    : name.startsWith("#") ? "#minecraft:" + name.substring(1) : "minecraft:" + name;
            if (!project.ignored().contains(full))
                throw new Refusal("not_ignored", full);
            return project.withIgnored(project.ignored().stream().filter(other -> !other.equals(full)).toList());
        };
    }

    /** Lets the shape decide for a block again. */
    static Edit forgetBlock(BlockPos pos) {
        return project -> project.withExceptions(without(project.added(), pos), without(project.removed(), pos));
    }

    private static List<BlockPos> without(List<BlockPos> list, BlockPos pos) {
        return list.stream().filter(other -> !other.equals(pos)).toList();
    }

    /** Takes a block in, or leaves it out, whatever the shape says. */
    static Edit chooseBlock(BlockPos pos, boolean isIn) {
        return project -> {
            List<BlockPos> added = new ArrayList<>(project.added());
            List<BlockPos> removed = new ArrayList<>(project.removed());
            added.remove(pos);
            removed.remove(pos);
            (isIn ? added : removed).add(pos);
            if (added.size() + removed.size() > MOST_EXCEPTIONS)
                throw new Refusal("too_many_exceptions", MOST_EXCEPTIONS);
            return project.withExceptions(added, removed);
        };
    }

    /** Moves the frame, not the blocks: other ones are chosen. */
    static Edit moveFrame(BlockPos by) {
        return project -> {
            for (BlockPos point : project.points())
                checkInReach(Content.cell(point.offset(by)));
            Optional<Height> height = project.height().map(old -> old.moved(by.getY()));
            if (height.isPresent() && !height.get().isInAWorld())
                throw new Refusal("out_of_world");
            return project.withPoints(moved(project.points(), by)).withHeight(height)
                    .withExceptions(moved(project.added(), by), moved(project.removed(), by));
        };
    }

    private static List<BlockPos> moved(List<BlockPos> list, BlockPos by) {
        return list.stream().map(pos -> pos.offset(by)).toList();
    }

    /** Puts the frame and the building back where they were. */
    static Edit putBack(Project before) {
        return project -> project.withPoints(before.points()).withHeight(before.height())
                .withExceptions(before.added(), before.removed()).withMotion(before.motion(), project.isCopy());
    }

    private static void checkInReach(Cell cell) throws Refusal {
        if (Math.abs((long) cell.x()) > FURTHEST || Math.abs((long) cell.y()) > FURTHEST
                || Math.abs((long) cell.z()) > FURTHEST)
            throw new Refusal("out_of_world");
    }

    static Edit move(BlockPos by, boolean isCopy) {
        return motion(motion -> motion.moved(new Cell(by.getX(), by.getY(), by.getZ())), Optional.of(isCopy));
    }

    static Edit turn(int quarters) {
        return motion(motion -> motion.turned(quarters), Optional.empty());
    }

    static Edit mirror(boolean isEastWest) {
        return motion(motion -> isEastWest ? motion.mirroredEastWest() : motion.mirroredNorthSouth(), Optional.empty());
    }

    static Edit resetMotion() {
        return motion(motion -> Motion.NONE, Optional.of(false));
    }

    private static Edit motion(UnaryOperator<Motion> change, Optional<Boolean> isCopy) {
        return project -> {
            Motion motion = change.apply(project.motion());
            checkInReach(motion.shift());
            return project.withMotion(motion, isCopy.orElse(project.isCopy()));
        };
    }

    static Edit healGround(boolean heals) {
        return project -> project.withHealing(heals);
    }

    static Edit invite(NameAndId guest) {
        return project -> {
            if (project.isSeenBy(guest.id()))
                throw new Refusal("already_invited", guest.name());
            if (project.guests().size() >= MOST_GUESTS)
                throw new Refusal("too_many_guests", MOST_GUESTS);
            return project.withGuests(with(new ArrayList<>(project.guests()), guest));
        };
    }

    static Edit uninvite(String name) {
        return project -> {
            List<NameAndId> left = project.guests().stream().filter(guest -> !guest.name().equalsIgnoreCase(name))
                    .toList();
            if (left.size() == project.guests().size())
                throw new Refusal("not_invited", name);
            return project.withGuests(left);
        };
    }
}
