/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.quentingimenez.cromlech.Cromlech;
import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.Motion;
import io.github.quentingimenez.cromlech.core.Spot;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityProcessor;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntitySpawnRequest;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.vehicle.minecart.MinecartFurnace;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * A painting, an item frame or an armor stand which goes along with the building: all it is, and the part of it which
 * tells where it is, before and after. A copy was nowhere before.
 */
public record Decoration(UUID id, CompoundTag data, CompoundTag before, CompoundTag after) {
    public static final Codec<Decoration> CODEC = RecordCodecBuilder
            .create(instance -> instance
                    .group(UUIDUtil.CODEC.fieldOf("id").forGetter(Decoration::id),
                            CompoundTag.CODEC.fieldOf("data").forGetter(Decoration::data),
                            CompoundTag.CODEC.fieldOf("before").forGetter(Decoration::before),
                            CompoundTag.CODEC.fieldOf("after").forGetter(Decoration::after))
                    .apply(instance, Decoration::new));
    private static final TagKey<EntityType<?>> MOVES_ALONG = TagKey.create(Registries.ENTITY_TYPE,
            Cromlech.id("moves_along"));
    /** Items on the ground, for instance: a copy would double them. */
    private static final TagKey<EntityType<?>> NEVER_COPIED = TagKey.create(Registries.ENTITY_TYPE,
            Cromlech.id("never_copied"));
    /** The block which falls. */
    private static final String FALLING = "BlockState";
    /** Where an entity is, where it looks and where it goes. The last ones are of a cart which pushes itself. */
    private static final List<String> PLACE = List.of(Entity.TAG_POS, Entity.TAG_MOTION, "Rotation", "block_pos",
            "Facing", "facing", "PushX", "PushZ", FALLING);

    /** An armor stand may have been pushed a little. */
    private static final double SAME_PLACE = 0.5;

    /** What a frame shows, what an armor stand wears and what a cart holds. */
    private static final List<String> ITEMS = List.of("Item", "equipment", "Items");
    /** What a copy does not have either: what a chest or a falling one will hold, the coal of a furnace, a lead. */
    private static final List<String> MORE_TO_LOSE = List.of("LootTable", "LootTableSeed", "TileEntityData", "Fuel",
            "leash");

    /** Those of the chosen blocks: on one of them, or in the rooms. */
    public static List<Entity> find(ServerLevel level, AABB around, Set<Cell> chosen) {
        return level.getEntities((Entity) null, around.inflate(2), entity -> entity.is(MOVES_ALONG)
                && !entity.isPassenger() && !entity.isVehicle() && isOn(entity, chosen));
    }

    private static boolean isOn(Entity entity, Set<Cell> chosen) {
        // What hangs goes with its wall, whichever side the selection stops at
        if (entity instanceof HangingEntity hanging)
            return chosen.contains(Content.cell(hanging.getPos().relative(hanging.getDirection().getOpposite())));
        BlockPos pos = entity.blockPosition();
        return chosen.contains(Content.cell(pos)) || chosen.contains(Content.cell(pos.below()));
    }

    public static List<Decoration> moved(ServerLevel level, List<Entity> entities, Cell pivot, Motion motion) {
        List<Decoration> decorations = new ArrayList<>();
        for (Entity entity : entities) {
            CompoundTag data = save(entity);
            if (data == null)
                continue;
            Entity moved = create(level, data);
            // One which cannot be read back does not move: this is refused
            if (moved != null)
                move(moved, pivot, motion);
            CompoundTag after = place(save(moved == null ? entity : moved));
            // An anvil lands as it fell
            after.read(FALLING, BlockState.CODEC)
                    .ifPresent(falling -> after.store(FALLING, BlockState.CODEC, WorldPalette.turned(falling, motion)));
            decorations.add(new Decoration(entity.getUUID(), data, place(data), after));
        }
        return decorations;
    }

    /**
     * Others like these, where a copy arrives. What they hold would exist twice: they are empty. Those which are there
     * already, from the same copy done before, are not put once more.
     */
    public static List<Decoration> copied(ServerLevel level, List<Entity> entities, Cell pivot, Motion motion) {
        List<Entity> wanted = entities.stream().filter(entity -> !entity.is(NEVER_COPIED)).toList();
        return moved(level, wanted, pivot, motion).stream().filter(one -> !one.isThereAlready(level)).map(one -> {
            UUID id = UUID.randomUUID();
            CompoundTag data = one.data.copy();
            ITEMS.forEach(data::remove);
            MORE_TO_LOSE.forEach(data::remove);
            data.store(Entity.TAG_UUID, UUIDUtil.CODEC, id);
            return new Decoration(id, data, new CompoundTag(), one.after);
        }).toList();
    }

    private boolean isThereAlready(ServerLevel level) {
        Entity wanted = create(level, data.copy().merge(after));
        return wanted != null
                && !level.getEntities((Entity) null, wanted.getBoundingBox().inflate(1),
                        there -> there.is(wanted.getType())
                                && there.position().closerThan(wanted.position(), SAME_PLACE)
                                && there.getDirection() == wanted.getDirection())
                        .isEmpty();
    }

    /** Where it was and where it goes. */
    public List<ChunkPos> chunks() {
        return Stream.of(before, after).flatMap(place -> place.read(Entity.TAG_POS, Vec3.CODEC).stream())
                .map(place -> ChunkPos.containing(BlockPos.containing(place))).toList();
    }

    /** Where it was taken: it may have rolled away since the last change. A copy was nowhere. */
    public Optional<ChunkPos> takenFrom() {
        return before.isEmpty()
                ? Optional.empty()
                : data.read(Entity.TAG_POS, Vec3.CODEC).map(BlockPos::containing).map(ChunkPos::containing);
    }

    /** Whether it will be in the world. */
    public boolean arrives(ServerLevel level) {
        return !after.isEmpty() && (before.isEmpty() || level.getEntity(id) != null);
    }

    /** Where it goes away with something in it, as a copy does which got something since. */
    public Optional<Cell> lost(ServerLevel level) {
        Entity entity = after.isEmpty() ? level.getEntity(id) : null;
        CompoundTag now = entity == null ? null : save(entity);
        return now == null || ITEMS.stream()
                .allMatch(key -> now.getListOrEmpty(key).isEmpty() && now.getCompoundOrEmpty(key).isEmpty())
                        ? Optional.empty()
                        : Optional.of(Content.cell(entity.blockPosition()));
    }

    private static void move(Entity entity, Cell pivot, Motion motion) {
        Vec3 middle = entity instanceof HangingEntity ? entity.getBoundingBox().getCenter() : entity.position();
        Spot target = motion.apply(new Spot(middle.x, middle.y, middle.z), pivot);
        entity.setDeltaMovement(turned(entity.getDeltaMovement(), motion));
        // It remembers where its coal pushes it: with the old way, it stops or comes back
        if (entity instanceof MinecartFurnace cart)
            cart.push = turned(cart.push, motion);
        entity.setYRot(entity.mirror(WorldPalette.mirror(motion)));
        entity.setYRot(entity.rotate(WorldPalette.rotation(motion)));
        if (entity instanceof HangingEntity hanging) {
            Vec3 at = Vec3.atCenterOf(Content.pos(motion.apply(Content.cell(hanging.getPos()), pivot)));
            hanging.setPos(at);
            // A wide painting in a mirror is not on the same side of its place any more
            Vec3 now = hanging.getBoundingBox().getCenter();
            hanging.setPos(at.add(Math.rint(target.x() - now.x), Math.rint(target.y() - now.y),
                    Math.rint(target.z() - now.z)));
        } else
            entity.setPos(target.x(), target.y(), target.z());
    }

    private static Vec3 turned(Vec3 way, Motion motion) {
        Spot still = motion.apply(new Spot(0, 0, 0), Cell.ZERO);
        Spot end = motion.apply(new Spot(way.x, way.y, way.z), Cell.ZERO);
        return new Vec3(end.x() - still.x(), end.y() - still.y(), end.z() - still.z());
    }

    private static @Nullable CompoundTag save(Entity entity) {
        TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, entity.registryAccess());
        return entity.save(output) ? output.buildResult() : null;
    }

    private static @Nullable Entity create(ServerLevel level, CompoundTag data) {
        return EntityType.loadEntityRecursive(data, level, new EntitySpawnRequest(EntitySpawnReason.LOAD, false),
                EntityProcessor.NOP);
    }

    /** Whether nothing gets lost on the way: the game drops an item which it cannot write or read. */
    public boolean canBeRead(ServerLevel level) {
        ProblemReporter.Collector problems = new ProblemReporter.Collector();
        CompoundTag wanted = data.copy().merge(after);
        if (!before.isEmpty()) {
            Entity entity = level.getEntity(id);
            // Gone since
            if (entity == null)
                return true;
            TagValueOutput output = TagValueOutput.createWithContext(problems, level.registryAccess());
            entity.save(output);
            wanted = output.buildResult();
        }
        Entity back = create(level, wanted);
        if (back != null)
            back.load(TagValueInput.create(problems, level.registryAccess(), wanted));
        return back != null && !problems.hasAnyProblems();
    }

    public Component name() {
        return data.read("id", EntityType.CODEC).map(EntityType::getDescription).orElse(Component.literal("?"));
    }

    /** Where it is, or where it goes when it is new. */
    public BlockPos pos() {
        return (before.isEmpty() ? after : before).read(Entity.TAG_POS, Vec3.CODEC).map(BlockPos::containing)
                .orElse(BlockPos.ZERO);
    }

    private static CompoundTag place(CompoundTag data) {
        CompoundTag place = new CompoundTag();
        for (String key : PLACE) {
            Tag value = data.get(key);
            if (value != null)
                place.put(key, value.copy());
        }
        return place;
    }

    /** The first versions did not write everything. */
    private static boolean isAt(CompoundTag now, CompoundTag place) {
        return place.keySet().stream().allMatch(key -> place.get(key).equals(now.get(key)));
    }

    public Decoration undone() {
        return new Decoration(id, data, after, before);
    }

    /** As it is now, or nothing when it is gone: a frame may be empty since. A copy only starts to be. */
    public @Nullable Decoration now(ServerLevel level) {
        if (before.isEmpty())
            return this;
        Entity entity = level.getEntity(id);
        CompoundTag now = entity == null ? null : save(entity);
        return now == null ? null : new Decoration(id, now, before, after);
    }

    /** Another change took its wall further, and the frame along: it only hangs where its wall is. */
    public boolean hangsElsewhere(Entity entity) {
        return entity instanceof HangingEntity && before.read(Entity.TAG_POS, Vec3.CODEC)
                .filter(place -> !place.closerThan(entity.position(), SAME_PLACE)).isPresent();
    }

    /** Each time it is written down somewhere, for a newer game. */
    public Decoration updated(UnaryOperator<CompoundTag> update) {
        return new Decoration(id, update.apply(data), updated(update, before), updated(update, after));
    }

    private CompoundTag updated(UnaryOperator<CompoundTag> update, CompoundTag place) {
        return place.isEmpty() ? place : place(update.apply(data.copy().merge(place)));
    }

    /** Takes it out of the world and gives it as it is now, or nothing when it is gone. A copy only starts to be. */
    public @Nullable Decoration take(ServerLevel level) {
        Decoration now = this.now(level);
        Entity entity = before.isEmpty() ? null : level.getEntity(id);
        if (entity != null && now != null)
            takeAway(entity);
        return now;
    }

    /** As when it goes to another dimension: a cart which is discarded drops all it holds, and a boat its lead. */
    public static void takeAway(Entity entity) {
        entity.stopRiding();
        entity.remove(Entity.RemovalReason.CHANGED_DIMENSION);
    }

    /** Puts it where it goes. */
    public void put(ServerLevel level, int step) {
        this.add(level, after, step);
    }

    /** Puts it where it was taken. */
    public void putBack(ServerLevel level) {
        if (!before.isEmpty())
            this.add(level, place(data), 0);
    }

    private void add(ServerLevel level, CompoundTag place, int step) {
        if (place.isEmpty())
            return;
        Entity entity = create(level, data.copy().merge(place));
        if (entity == null)
            return;
        if (step > 0)
            Mark.set(entity, step);
        level.addFreshEntity(entity);
        // A frame does not tell them when it is read, and the one of a copy is empty
        if (entity instanceof ItemFrame frame)
            Comparators.tellAround(level, frame.getPos(), Blocks.AIR);
    }

    /**
     * After a crash: puts it where it goes, unless the disk had it.
     *
     * @param isMarked
     *            the first versions only knew it from its place
     */
    public void recover(ServerLevel level, int step, boolean isMarked) {
        Entity entity = level.getEntity(id);
        if (entity != null) {
            CompoundTag now = save(entity);
            if (isMarked ? Mark.of(entity) >= step : now != null && isAt(now, after)) {
                Mark.set(entity, Math.max(step, Mark.of(entity)));
                return;
            }
            takeAway(entity);
        }
        this.put(level, step);
    }
}
