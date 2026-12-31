/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.world;

import io.github.quentingimenez.cromlech.core.Cell;
import java.util.Collection;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

/** A block and all it holds: the items of a chest, the text of a sign. It does not know its place. */
public record Content(BlockState state, @Nullable CompoundTag data) {
    public static final Content AIR = new Content(Blocks.AIR.defaultBlockState(), null);

    // Nothing falls, drops, flows or lights up because of a move: the blocks are put as they are
    private static final int AS_IT_IS = Block.UPDATE_SKIP_ALL_SIDEEFFECTS | Block.UPDATE_CLIENTS;

    public static BlockPos pos(Cell cell) {
        return new BlockPos(cell.x(), cell.y(), cell.z());
    }

    public static Cell cell(BlockPos pos) {
        return new Cell(pos.getX(), pos.getY(), pos.getZ());
    }

    /** Around all of them. */
    public static AABB box(Collection<Cell> cells) {
        return cells.stream().map(cell -> new AABB(pos(cell))).reduce(AABB::minmax).orElseThrow();
    }

    public static Content read(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        BlockEntity holder = state.hasBlockEntity() ? level.getBlockEntity(pos) : null;
        return new Content(state, holder == null ? null : save(holder, level));
    }

    /** The game drops an item which it cannot write: a stack which is too large, for instance. */
    public static boolean canBeSaved(ServerLevel level, BlockPos pos) {
        BlockEntity holder = level.getBlockEntity(pos);
        ProblemReporter.Collector problems = new ProblemReporter.Collector();
        if (holder != null)
            holder.saveWithFullMetadata(TagValueOutput.createWithContext(problems, level.registryAccess()));
        return !problems.hasAnyProblems();
    }

    /** Whether nothing gets lost on the way back: the game drops what it does not understand. */
    public boolean canBeRead(ServerLevel level, BlockPos pos) {
        BlockEntity holder = this.createHolder(level, pos);
        if (holder == null)
            return data == null;
        ProblemReporter.Collector problems = new ProblemReporter.Collector();
        holder.loadWithComponents(TagValueInput.create(problems, level.registryAccess(), data));
        return !problems.hasAnyProblems();
    }

    static CompoundTag save(BlockEntity holder, ServerLevel level) {
        CompoundTag data = holder.saveWithFullMetadata(level.registryAccess());
        for (String axis : new String[]{"x", "y", "z"})
            data.remove(axis);
        return data;
    }

    /** What holds the data, as if it was in this place. */
    public @Nullable BlockEntity createHolder(ServerLevel level, BlockPos pos) {
        if (data == null)
            return null;
        BlockEntity holder = BlockEntity.loadStatic(pos, state, data, level.registryAccess());
        if (holder != null)
            holder.setLevel(level);
        return holder;
    }

    public void write(ServerLevel level, BlockPos pos) {
        // Nobody looks in this one yet: nothing would ever close it
        if (state.is(Blocks.BARREL) && state.getValue(BlockStateProperties.OPEN)) {
            new Content(state.setValue(BlockStateProperties.OPEN, false), data).write(level, pos);
            return;
        }
        level.setBlock(pos, state, AS_IT_IS);
        BlockEntity holder = this.createHolder(level, pos);
        if (holder != null) {
            level.setBlockEntity(holder);
            // Not told to the comparators yet: their floor may still be missing
            level.blockEntityChanged(pos);
            level.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS);
        }
    }
}
