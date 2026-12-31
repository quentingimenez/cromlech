/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.world;

import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.operation.Refusal;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.jetbrains.annotations.Nullable;

/**
 * The world as it is now, for a work which reads many blocks: each section is looked up once, and each kind of block is
 * one object. It is worth nothing any more once the world changes. This one is for the thread of the server.
 */
public class Scene {
    /** Something which only the server may do. */
    @FunctionalInterface
    public interface Task<T> {
        T run() throws Refusal;
    }

    private static final Content OUTSIDE = new Content(Blocks.VOID_AIR.defaultBlockState(), null);

    private final ServerLevel level;
    private final Long2ObjectOpenHashMap<PalettedContainer<BlockState>> sections = new Long2ObjectOpenHashMap<>();
    /** Those which hold nothing. */
    private final Map<BlockState, Content> plain = new IdentityHashMap<>();
    private final Long2ObjectOpenHashMap<Content> holders = new Long2ObjectOpenHashMap<>();
    private long lastKey = 0;
    private @Nullable PalettedContainer<BlockState> last = null;
    private Content lastPlain = Content.AIR;

    public Scene(ServerLevel level) {
        this.level = level;
    }

    public ServerLevel level() {
        return level;
    }

    // --- What depends on the thread

    /**
     * Makes some chunks ready to be read, between two heights.
     *
     * @return one which is not loaded: reading it would load it, or even create it, and stop the server for seconds
     */
    public @Nullable ChunkPos prepare(Set<ChunkPos> chunks, int bottom, int top) {
        for (ChunkPos chunk : chunks)
            if (level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) == null)
                return chunk;
        return null;
    }

    /** What is there must not change either, until the change is done. Only for the thread of the server. */
    public void hold(ChunkPos chunk) {
        // It is done at once
    }

    /** Has the server do something. */
    public <T> T ask(Task<T> task) throws Refusal {
        return task.run();
    }

    PalettedContainer<BlockState> find(int x, int y, int z) {
        LevelChunk chunk = level.getChunk(x, z);
        return chunk.getSection(chunk.getSectionIndexFromSectionY(y)).getStates();
    }

    Content readHolder(BlockState state, BlockPos pos) {
        return Content.read(level, pos);
    }

    /** Whether the game can write all that a block holds: it drops the rest. */
    public boolean canBeSaved(BlockPos pos) {
        return Content.canBeSaved(level, pos);
    }

    // --- The blocks

    private PalettedContainer<BlockState> section(int x, int y, int z) {
        long key = SectionPos.asLong(x >> 4, y >> 4, z >> 4);
        if (last != null && lastKey == key)
            return last;
        PalettedContainer<BlockState> section = sections.get(key);
        if (section == null) {
            section = this.find(x >> 4, y >> 4, z >> 4);
            sections.put(key, section);
        }
        lastKey = key;
        last = section;
        return section;
    }

    public BlockState state(int x, int y, int z) {
        return level.isOutsideBuildHeight(y) ? OUTSIDE.state() : this.section(x, y, z).get(x & 15, y & 15, z & 15);
    }

    public BlockState state(BlockPos pos) {
        return this.state(pos.getX(), pos.getY(), pos.getZ());
    }

    public Content read(Cell cell) {
        return this.read(cell.x(), cell.y(), cell.z());
    }

    public Content read(int x, int y, int z) {
        if (level.isOutsideBuildHeight(y))
            return OUTSIDE;
        BlockState state = this.state(x, y, z);
        if (lastPlain.state() == state)
            return lastPlain;
        if (state.hasBlockEntity())
            return holders.computeIfAbsent(BlockPos.asLong(x, y, z),
                    any -> this.readHolder(state, new BlockPos(x, y, z)));
        lastPlain = plain.computeIfAbsent(state, any -> new Content(state, null));
        return lastPlain;
    }
}
