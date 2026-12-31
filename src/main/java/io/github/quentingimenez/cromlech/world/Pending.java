/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.Motion;
import io.github.quentingimenez.cromlech.mixin.ServerLevelAccessor;
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockEventData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.BellBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.SavedTick;
import net.minecraft.world.ticks.ScheduledTick;
import net.minecraft.world.ticks.TickContainerAccess;
import org.jspecify.annotations.Nullable;

/**
 * What the game has to do soon to some blocks: a button comes back up, water flows on. Without it, a button stays
 * pressed for ever.
 */
public record Pending(List<SavedTick<Block>> blocks, List<SavedTick<Fluid>> liquids, List<BlockEventData> events) {
    public static final Pending NONE = new Pending(List.of(), List.of(), List.of());
    private static final Codec<BlockEventData> EVENT = RecordCodecBuilder
            .create(instance -> instance
                    .group(BlockPos.CODEC.fieldOf("pos").forGetter(BlockEventData::pos),
                            BuiltInRegistries.BLOCK.byNameCodec().fieldOf("block").forGetter(BlockEventData::block),
                            Codec.INT.fieldOf("a").forGetter(BlockEventData::paramA),
                            Codec.INT.fieldOf("b").forGetter(BlockEventData::paramB))
                    .apply(instance, BlockEventData::new));
    public static final Codec<Pending> CODEC = RecordCodecBuilder.create(instance -> instance
            .group(SavedTick.codec(BuiltInRegistries.BLOCK.byNameCodec()).listOf().fieldOf("blocks")
                    .forGetter(Pending::blocks),
                    SavedTick.codec(BuiltInRegistries.FLUID.byNameCodec()).listOf().fieldOf("liquids")
                            .forGetter(Pending::liquids),
                    EVENT.listOf().optionalFieldOf("events", List.of()).forGetter(Pending::events))
            .apply(instance, Pending::new));

    /**
     * @param chunks
     *            those of the cells
     */
    public static Pending of(ServerLevel level, Set<ChunkPos> chunks, Set<Cell> cells) {
        List<LevelChunk> all = chunks.stream().map(chunk -> level.getChunk(chunk.x(), chunk.z())).toList();
        long now = level.getGameTime();
        return new Pending(inOrder(all.stream().map(LevelChunk::getBlockTicks).toList(), now),
                inOrder(all.stream().map(LevelChunk::getFluidTicks).toList(), now),
                List.copyOf(((ServerLevelAccessor) level).getBlockEvents()))
                .to(cell -> cells.contains(cell) ? cell : null);
    }

    /** The game does first what was asked for first, whatever the chunk: otherwise a clock would change its pace. */
    private static <T> List<SavedTick<T>> inOrder(List<TickContainerAccess<T>> chunks, long now) {
        List<SavedTick<T>> all = new ArrayList<>();
        List<ScheduledTick<T>> known = new ArrayList<>();
        for (TickContainerAccess<T> chunk : chunks)
            if (chunk instanceof LevelChunkTicks<T> ticks) {
                List<ScheduledTick<T>> there = ticks.getAll().toList();
                known.addAll(there);
                // Those which were just read from the disk come first
                List<SavedTick<T>> packed = ticks.pack(now);
                all.addAll(packed.subList(0, packed.size() - there.size()));
            }
        known.sort(Comparator.comparingLong(ScheduledTick::subTickOrder));
        known.forEach(tick -> all.add(tick.toSavedTick(now)));
        return all;
    }

    /** The same at other places, or nowhere. */
    public Pending to(Function<Cell, @Nullable Cell> place) {
        List<BlockEventData> there = new ArrayList<>();
        for (BlockEventData event : events) {
            Cell cell = place.apply(Content.cell(event.pos()));
            if (cell != null)
                there.add(new BlockEventData(Content.pos(cell), event.block(), event.paramA(), event.paramB()));
        }
        return new Pending(to(blocks, place), to(liquids, place), List.copyOf(there));
    }

    /** A piston is told where to push, and a bell where it was hit. */
    public Pending turned(Motion motion) {
        return new Pending(blocks, liquids,
                events.stream()
                        .map(event -> event.block() instanceof PistonBaseBlock || event.block() instanceof BellBlock
                                ? new BlockEventData(event.pos(), event.block(), event.paramA(),
                                        WorldPalette.turned(Direction.from3DDataValue(event.paramB()), motion)
                                                .get3DDataValue())
                                : event)
                        .toList());
    }

    public Pending and(Pending other) {
        return new Pending(Stream.concat(blocks.stream(), other.blocks.stream()).toList(),
                Stream.concat(liquids.stream(), other.liquids.stream()).toList(),
                Stream.concat(events.stream(), other.events.stream()).toList());
    }

    private static <T> List<SavedTick<T>> to(List<SavedTick<T>> ticks, Function<Cell, @Nullable Cell> place) {
        List<SavedTick<T>> there = new ArrayList<>();
        for (SavedTick<T> tick : ticks) {
            Cell cell = place.apply(Content.cell(tick.pos()));
            if (cell != null)
                there.add(new SavedTick<>(tick.type(), Content.pos(cell), tick.delay(), tick.priority()));
        }
        return List.copyOf(there);
    }

    /** Instead of whatever was to happen to these blocks. */
    public void put(ServerLevel level, Set<ChunkPos> chunks, Set<Cell> cells) {
        for (ChunkPos chunk : chunks) {
            LevelChunk there = level.getChunk(chunk.x(), chunk.z());
            forget(there.getBlockTicks(), cells);
            forget(there.getFluidTicks(), cells);
            there.markUnsaved();
        }
        ObjectLinkedOpenHashSet<BlockEventData> next = ((ServerLevelAccessor) level).getBlockEvents();
        next.removeIf(event -> cells.contains(Content.cell(event.pos())));
        next.addAll(events);
        long now = level.getGameTime();
        blocks.forEach(tick -> level.getBlockTicks().schedule(tick.unpack(now, level.nextSubTickCount())));
        liquids.forEach(tick -> level.getFluidTicks().schedule(tick.unpack(now, level.nextSubTickCount())));
    }

    private static void forget(Object ticks, Set<Cell> cells) {
        if (ticks instanceof LevelChunkTicks<?> known)
            known.removeIf(tick -> cells.contains(Content.cell(tick.pos())));
    }
}
