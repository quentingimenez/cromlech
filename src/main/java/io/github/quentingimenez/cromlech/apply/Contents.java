/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.ChangeSet;
import io.github.quentingimenez.cromlech.operation.Refusal;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.Decoration;
import io.github.quentingimenez.cromlech.world.Scene;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Refuses what the game would drop without a word, and what it could not send to whoever comes near: contents may be
 * broken, or made to harm.
 */
final class Contents {
    /** What the blocks of one chunk hold comes at once, with the blocks: above 8 MiB in all, players are thrown out. */
    private static final int MOST_SENT = 6 << 20;

    private record Arriving(long size, BlockPos first) {
        Arriving and(Arriving other) {
            return new Arriving(size + other.size, first);
        }
    }

    private Contents() {
    }

    static void check(Scene scene, Order order) throws Refusal {
        ServerLevel level = order.level();
        Map<ChunkPos, Arriving> arriving = new HashMap<>();
        for (Map.Entry<Cell, ChangeSet.Change<Content>> entry : order.changes().changes().entrySet()) {
            ChangeSet.Change<Content> change = entry.getValue();
            BlockPos pos = Content.pos(entry.getKey());
            if (change.before().data() != null && !scene.canBeSaved(pos))
                throw unreadable(change.before().state().getBlock().getName(), pos);
            if (change.after().data() == null)
                continue;
            if (!change.after().canBeRead(level, pos))
                throw unreadable(change.after().state().getBlock().getName(), pos);
            long size = sent(change.after().createHolder(level, pos));
            if (size > 0)
                arriving.merge(ChunkPos.containing(pos), new Arriving(size, pos), Arriving::and);
        }
        scene.ask(() -> {
            for (Decoration decoration : order.decorations())
                if (!decoration.canBeRead(level))
                    throw unreadable(decoration.name(), decoration.pos());
            for (Map.Entry<ChunkPos, Arriving> entry : arriving.entrySet())
                checkSize(order, entry.getKey(), entry.getValue());
            return null;
        });
    }

    private static Refusal unreadable(Component name, BlockPos pos) {
        return new Refusal("unreadable", name, pos.toShortString());
    }

    private static void checkSize(Order order, ChunkPos chunk, Arriving arriving) throws Refusal {
        long now = 0;
        long after = arriving.size();
        for (BlockEntity there : order.level().getChunk(chunk.x(), chunk.z()).getBlockEntities().values()) {
            long size = sent(there);
            now += size;
            if (!order.changes().changes().containsKey(Content.cell(there.getBlockPos())))
                after += size;
        }
        // One which is too heavy already may still get lighter
        if (after > MOST_SENT && after > now)
            throw new Refusal("too_heavy", arriving.first().toShortString());
    }

    /** How much every player who comes near receives. Most blocks send nothing: a chest only does once it is open. */
    private static long sent(BlockEntity holder) {
        CompoundTag tag = holder.getUpdateTag(holder.getLevel().registryAccess());
        if (tag.isEmpty())
            return 0;
        DataOutputStream counted = new DataOutputStream(OutputStream.nullOutputStream());
        try {
            NbtIo.write(tag, counted);
        } catch (IOException impossible) {
            throw new UncheckedIOException(impossible);
        }
        return counted.size();
    }
}
