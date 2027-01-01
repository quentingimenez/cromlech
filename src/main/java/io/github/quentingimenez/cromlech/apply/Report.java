/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.Cromlech;
import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.CellSet;
import io.github.quentingimenez.cromlech.core.ChangeSet;
import io.github.quentingimenez.cromlech.core.Space;
import io.github.quentingimenez.cromlech.core.Spot;
import io.github.quentingimenez.cromlech.world.ChangedLevel;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.Decoration;
import io.github.quentingimenez.cromlech.world.Scene;
import io.github.quentingimenez.cromlech.world.WorldPalette;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * What to know before the world changes. The lists are what may be regretted, and have to be confirmed; the numbers are
 * only told.
 *
 * @param lost
 *            blocks which go away with the items they hold
 * @param loose
 *            blocks which would break or fall at the first change next to them, and did not before
 * @param changedSince
 *            to go back: where somebody built since
 * @param missing
 *            to go back: where blocks were put which are not there any more. They do not come back
 * @param movedOn
 *            which later changes took some of them away. Only told
 * @param left
 *            to go back: where somebody put something in the rooms since, or climbed in a boat, which stays behind
 * @param bound
 *            blocks which cannot be moved, for the mod they come from
 * @param creatures
 *            those which are inside or in the way, and stay where they are
 */
public record Report(int added, int removed, int replaced, int decorations, int beds, int portals, int creatures,
        List<Cell> lost, List<Cell> loose, List<Cell> changedSince, List<Cell> missing, List<MovedOn> movedOn,
        List<Cell> left, List<Cell> bound) {
    /** How many blocks another change took away. */
    public record MovedOn(Entry entry, int count) {
    }

    private static final TagKey<Block> BOUND_TO_PLACE = TagKey.create(Registries.BLOCK, Cromlech.id("bound_to_place"));
    private static final Direction[] SIDES = Direction.values();

    /** The part which is about the blocks. It does not need the thread of the server. */
    record Blocks(ChangeSet<Content> changes, int beds, int portals, List<Cell> bound, Set<Cell> filled,
            List<Cell> loose, List<Cell> lost, Map<ChangeSet.Kind, Integer> counts, AABB around, AABB inside) {
    }

    /** What happened since the change which is undone. */
    record Since(List<Cell> changed, List<Cell> missing, List<MovedOn> movedOn, List<Cell> left) {
        static final Since NOTHING = new Since(List.of(), List.of(), List.of(), List.of());
    }

    static Blocks blocks(Scene scene, ChangeSet<Content> changes, Space space) {
        WorldPalette palette = new WorldPalette(scene.level());
        int beds = 0;
        int portals = 0;
        List<Cell> bound = new ArrayList<>();
        CellSet filled = new CellSet();
        for (var entry : changes.changes().entrySet()) {
            BlockState before = entry.getValue().before().state();
            if (before.is(BlockTags.BEDS))
                beds++;
            if (before.is(BlockTags.PORTALS))
                portals++;
            if (before.is(BOUND_TO_PLACE) || entry.getValue().after().state().is(BOUND_TO_PLACE))
                bound.add(entry.getKey());
            if (!palette.isAir(entry.getValue().after()))
                filled.add(entry.getKey());
        }
        return new Blocks(changes, beds, portals, List.copyOf(bound), filled,
                loose(scene, new ChangedLevel(scene, changes)), changes.lost(palette), changes.count(palette),
                Content.box(changes.changes().keySet()), box(space));
    }

    /** With what the server knows of the entities. */
    static Report of(ServerLevel level, Blocks blocks, List<Decoration> decorations, Set<Entity> moved, Space space,
            Since since) {
        ChangedLevel after = new ChangedLevel(new Scene(level), blocks.changes());
        List<Cell> loose = new ArrayList<>(blocks.loose());
        List<Cell> lost = new ArrayList<>(blocks.lost());
        decorations.forEach(decoration -> decoration.lost(level).ifPresent(lost::add));
        int going = (int) decorations.stream().filter(decoration -> decoration.arrives(level)).count();
        for (Entity entity : level.getEntities((Entity) null, blocks.around().inflate(2),
                entity -> entity instanceof BlockAttachedEntity && !moved.contains(entity)))
            // The game breaks it as soon as it finds a block there, or none to hang on
            if (isIn(entity, blocks.filled()) || isHeld(entity, level) && !isHeld(entity, after))
                loose.add(Content.cell(entity.blockPosition()));
        int creatures = level.getEntities((Entity) null, blocks.inside(), entity -> entity instanceof LivingEntity
                && !(entity instanceof Player) && !moved.contains(entity) && isIn(entity, space)).size();
        Map<ChangeSet.Kind, Integer> counts = blocks.counts();
        return new Report(counts.get(ChangeSet.Kind.ADDED), counts.get(ChangeSet.Kind.REMOVED),
                counts.get(ChangeSet.Kind.REPLACED), going, blocks.beds(), blocks.portals(), creatures,
                List.copyOf(lost), List.copyOf(loose), since.changed(), since.missing(), since.movedOn(), since.left(),
                blocks.bound());
    }

    private static boolean isIn(Entity entity, Set<Cell> filled) {
        return BlockPos.betweenClosedStream(entity.getBoundingBox().deflate(0.01))
                .anyMatch(pos -> filled.contains(Content.cell(pos)));
    }

    static boolean isIn(Entity entity, Space space) {
        AABB box = entity.getBoundingBox();
        return space.holds(new Spot(box.minX, box.minY, box.minZ), new Spot(box.maxX, box.maxY, box.maxZ));
    }

    /** Around all of it, and what stands right on top. */
    static AABB box(Space space) {
        int[] numbers = space.numbers();
        AABB box = null;
        for (int at = 0; at < numbers.length; at += 4) {
            AABB column = new AABB(numbers[at], numbers[at + 2], numbers[at + 1], numbers[at] + 1, numbers[at + 3] + 2,
                    numbers[at + 1] + 1);
            box = box == null ? column : box.minmax(column);
        }
        return box == null ? AABB.ofSize(Vec3.ZERO, 0, 0, 0) : box;
    }

    /** As the game does: a frame or a painting needs all the blocks behind it, a leash its fence. */
    private static boolean isHeld(Entity entity, LevelReader level) {
        if (!(entity instanceof HangingEntity hanging))
            return !(entity instanceof LeashFenceKnotEntity knot)
                    || level.getBlockState(knot.getPos()).is(BlockTags.FENCES);
        Vec3 behind = hanging.getDirection().getUnitVec3().scale(-0.5);
        return BlockPos.betweenClosedStream(hanging.getBoundingBox().move(behind).deflate(1.0E-7))
                .map(level::getBlockState).allMatch(state -> state.isSolid() || DiodeBlock.isDiode(state));
    }

    private static List<Cell> loose(Scene scene, ChangedLevel after) {
        ChangedLevel now = ChangedLevel.unchanged(scene);
        ChangeSet<Content> changes = after.changes();
        CellSet touched = new CellSet();
        for (Cell cell : changes.changes().keySet()) {
            touched.add(cell);
            for (Direction side : SIDES)
                touched.add(cell.x() + side.getStepX(), cell.y() + side.getStepY(), cell.z() + side.getStepZ());
        }
        List<Cell> loose = new ArrayList<>();
        for (Cell cell : touched) {
            BlockPos pos = Content.pos(cell);
            BlockState state = after.getBlockState(pos);
            if (state.isAir() || !ChangedLevel.isLoose(after, pos, state))
                continue;
            ChangeSet.Change<Content> change = changes.changes().get(cell);
            BlockPos from = change == null || change.from() == null ? pos : Content.pos(change.from());
            BlockState there = scene.state(from);
            // Some builders hang things in the air on purpose
            if (!there.is(state.getBlock()) || !ChangedLevel.isLoose(now, from, there))
                loose.add(cell);
        }
        return loose;
    }

    public boolean mustBeConfirmed() {
        return !lost.isEmpty() || !loose.isEmpty() || !changedSince.isEmpty() || !missing.isEmpty() || !left.isEmpty();
    }

    /** The same things to regret, but for what a machine pushes meanwhile. */
    boolean warnsLike(Report other, Predicate<Cell> isReached) {
        return Set.copyOf(lost).equals(Set.copyOf(other.lost)) && Set.copyOf(loose).equals(Set.copyOf(other.loose))
                && isLike(changedSince, other.changedSince, isReached) && isLike(missing, other.missing, isReached)
                && isLike(left, other.left, isReached);
    }

    private static boolean isLike(List<Cell> one, List<Cell> other, Predicate<Cell> isReached) {
        Set<Cell> all = Set.copyOf(one);
        Set<Cell> others = Set.copyOf(other);
        return Stream.concat(all.stream().filter(cell -> !others.contains(cell)),
                others.stream().filter(cell -> !all.contains(cell))).allMatch(isReached);
    }
}
