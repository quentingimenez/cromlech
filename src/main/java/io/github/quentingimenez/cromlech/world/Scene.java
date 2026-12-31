/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.world;

import io.github.quentingimenez.cromlech.core.Cell;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.jetbrains.annotations.Nullable;

/**
 * The world as it is now, for a work which reads many blocks: each section is looked up once, and each kind of block is
 * one object. It is worth nothing any more once the world changes.
 */
public final class Scene {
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

    private PalettedContainer<BlockState> section(int x, int y, int z) {
        long key = SectionPos.asLong(x >> 4, y >> 4, z >> 4);
        if (last != null && lastKey == key)
            return last;
        PalettedContainer<BlockState> section = sections.get(key);
        if (section == null) {
            LevelChunk chunk = level.getChunk(x >> 4, z >> 4);
            section = chunk.getSection(chunk.getSectionIndex(y)).getStates();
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
        if (level.isOutsideBuildHeight(cell.y()))
            return OUTSIDE;
        BlockState state = this.state(cell.x(), cell.y(), cell.z());
        if (lastPlain.state() == state)
            return lastPlain;
        if (state.hasBlockEntity())
            return holders.computeIfAbsent(BlockPos.asLong(cell.x(), cell.y(), cell.z()),
                    any -> Content.read(level, Content.pos(cell)));
        lastPlain = plain.computeIfAbsent(state, any -> new Content(state, null));
        return lastPlain;
    }
}
