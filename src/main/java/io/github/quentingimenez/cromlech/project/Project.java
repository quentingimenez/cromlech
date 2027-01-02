/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.project;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.Column;
import io.github.quentingimenez.cromlech.core.Motion;
import io.github.quentingimenez.cromlech.core.Polygon;
import io.github.quentingimenez.cromlech.core.Runs;
import io.github.quentingimenez.cromlech.core.Straight;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.UnaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.level.Level;

/**
 * What to change, not yet changed: a selection and what to do with it. It never changes itself: each step gives a new
 * one, so that everybody who looks at it sees the same.
 *
 * @param chosenShape
 *            what the player wants the points to draw, or nothing to let the points tell
 * @param land
 *            what was inside the outline before the building came, by the name of the block: it stays when it leaves
 */
public record Project(String name, UUID owner, String ownerName, List<NameAndId> guests, ResourceKey<Level> dimension,
        Optional<ShapeKind> chosenShape, List<BlockPos> points, Optional<Height> height, List<String> ignored,
        List<BlockPos> added, List<BlockPos> removed, Motion motion, boolean isCopy, boolean healsGround,
        Map<String, Runs> land) {
    private static final Codec<Motion> MOTION_CODEC = RecordCodecBuilder.create(instance -> instance
            .group(Codec.intRange(0, 3).optionalFieldOf("turns", 0).forGetter(Motion::turns),
                    Codec.BOOL.optionalFieldOf("mirrored", false).forGetter(Motion::isMirrored),
                    BlockPos.CODEC.optionalFieldOf("shift", BlockPos.ZERO).forGetter(
                            motion -> new BlockPos(motion.shift().x(), motion.shift().y(), motion.shift().z())))
            .apply(instance, (turns, isMirrored, shift) -> new Motion(turns, isMirrored,
                    new Cell(shift.getX(), shift.getY(), shift.getZ()))));
    public static final Codec<Project> CODEC = RecordCodecBuilder
            .create(instance -> instance
                    .group(Codec.STRING.fieldOf("name").forGetter(Project::name),
                            UUIDUtil.CODEC.fieldOf("owner").forGetter(Project::owner),
                            Codec.STRING.fieldOf("owner_name").forGetter(Project::ownerName),
                            NameAndId.CODEC.listOf().optionalFieldOf("guests", List.of()).forGetter(Project::guests),
                            ResourceKey.codec(Registries.DIMENSION).fieldOf("dimension").forGetter(Project::dimension),
                            // Old files have a "shape", which was a box even when nobody had chosen it: it is not read
                            ShapeKind.CODEC.optionalFieldOf("chosen_shape").forGetter(Project::chosenShape),
                            BlockPos.CODEC.listOf().fieldOf("points").forGetter(Project::points),
                            Height.CODEC.optionalFieldOf("height").forGetter(Project::height),
                            Codec.STRING.listOf().optionalFieldOf("ignored", List.of()).forGetter(Project::ignored),
                            BlockPos.CODEC.listOf().optionalFieldOf("added", List.of()).forGetter(Project::added),
                            BlockPos.CODEC.listOf().optionalFieldOf("removed", List.of()).forGetter(Project::removed),
                            MOTION_CODEC.optionalFieldOf("motion", Motion.NONE).forGetter(Project::motion),
                            Codec.BOOL.optionalFieldOf("copy", false).forGetter(Project::isCopy),
                            Codec.BOOL.optionalFieldOf("heals_ground", false).forGetter(Project::healsGround),
                            Codec.unboundedMap(Codec.STRING, Codec.INT.listOf().xmap(Runs::new, Runs::numbers))
                                    .optionalFieldOf("land", Map.of()).forGetter(Project::land))
                    .apply(instance, Project::new));

    public Project {
        guests = List.copyOf(guests);
        points = List.copyOf(points);
        ignored = List.copyOf(ignored);
        added = List.copyOf(added);
        removed = List.copyOf(removed);
        land = Map.copyOf(land);
    }

    public static Project empty(String name, NameAndId owner, ResourceKey<Level> dimension) {
        return new Project(name, owner.id(), owner.name(), List.of(), dimension, Optional.empty(), List.of(),
                Optional.empty(), List.of(), List.of(), List.of(), Motion.NONE, false, false, Map.of());
    }

    public boolean isSeenBy(UUID player) {
        return owner.equals(player) || guests.stream().anyMatch(guest -> guest.id().equals(player));
    }

    public Project withGuests(List<NameAndId> guests) {
        return new Project(name, owner, ownerName, guests, dimension, chosenShape, points, height, ignored, added,
                removed, motion, isCopy, healsGround, land);
    }

    public Project withDimension(ResourceKey<Level> dimension) {
        return new Project(name, owner, ownerName, guests, dimension, chosenShape, points, height, ignored, added,
                removed, motion, isCopy, healsGround, land);
    }

    /** What the points draw: what the player wants, or what the points tell by themselves. */
    public ShapeKind kind() {
        return chosenShape.orElseGet(() -> Straight.isDrawnBy(this.corners()) ? ShapeKind.STRAIGHT : ShapeKind.BOX);
    }

    /** The points seen from above, as corners. */
    public List<Column> corners() {
        return Polygon.corners(points.stream().map(pos -> new Column(pos.getX(), pos.getZ())).toList());
    }

    public Project withChosenShape(Optional<ShapeKind> chosenShape) {
        return new Project(name, owner, ownerName, guests, dimension, chosenShape, points, height, ignored, added,
                removed, motion, isCopy, healsGround, land);
    }

    public Project withPoints(List<BlockPos> points) {
        return new Project(name, owner, ownerName, guests, dimension, chosenShape, points, height, ignored, added,
                removed, motion, isCopy, healsGround, land);
    }

    public Project withPoints(UnaryOperator<List<BlockPos>> change) {
        return this.withPoints(change.apply(new ArrayList<>(points)));
    }

    public Project withHeight(Optional<Height> height) {
        return new Project(name, owner, ownerName, guests, dimension, chosenShape, points, height, ignored, added,
                removed, motion, isCopy, healsGround, land);
    }

    public Project withIgnored(List<String> ignored) {
        return new Project(name, owner, ownerName, guests, dimension, chosenShape, points, height, ignored, added,
                removed, motion, isCopy, healsGround, land);
    }

    /** Blocks chosen one by one, whatever the shape says. */
    public Project withExceptions(List<BlockPos> added, List<BlockPos> removed) {
        return new Project(name, owner, ownerName, guests, dimension, chosenShape, points, height, ignored, added,
                removed, motion, isCopy, healsGround, land);
    }

    public Project withMotion(Motion motion, boolean isCopy) {
        return new Project(name, owner, ownerName, guests, dimension, chosenShape, points, height, ignored, added,
                removed, motion, isCopy, healsGround, land);
    }

    public Project withHealing(boolean healsGround) {
        return new Project(name, owner, ownerName, guests, dimension, chosenShape, points, height, ignored, added,
                removed, motion, isCopy, healsGround, land);
    }

    /** Whether both choose the same blocks. Who sees them and what is still to do with them does not matter. */
    public boolean isWhere(Project other) {
        return dimension.equals(other.dimension) && this.kind() == other.kind() && points.equals(other.points)
                && height.equals(other.height) && added.equals(other.added) && removed.equals(other.removed);
    }

    /** With the same blocks as another one, and the same thing to do with them. */
    public Project movedTo(Project other) {
        return this.withPoints(other.points).withHeight(other.height).withExceptions(other.added, other.removed)
                .withLand(other.land).withMotion(other.motion, other.isCopy);
    }

    public Project withLand(Map<String, Runs> land) {
        return new Project(name, owner, ownerName, guests, dimension, chosenShape, points, height, ignored, added,
                removed, motion, isCopy, healsGround, land);
    }
}
