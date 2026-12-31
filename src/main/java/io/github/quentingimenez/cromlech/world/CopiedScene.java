/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.world;

import io.github.quentingimenez.cromlech.operation.Refusal;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.jetbrains.annotations.Nullable;

/**
 * Copies of what is read, for another thread than the one of the server. The server makes them when it is asked, a few
 * at each tick: it never waits for that thread, which waits for it.
 */
public final class CopiedScene extends Scene {
    /** A chunk went away while it was read. */
    public static final class Gone extends RuntimeException {
        private static final long serialVersionUID = 1;

        private final transient ChunkPos chunk;

        Gone(ChunkPos chunk) {
            this.chunk = chunk;
        }

        public ChunkPos getChunk() {
            return chunk;
        }
    }

    /** What the other thread waits for: done little by little. */
    private interface Request {
        /** Whether it is over. */
        boolean advance(long deadline);

        void cancel();
    }

    private final Consumer<ChunkPos> onCopy;
    // Written by the server before it answers, read by the other thread after the answer
    private final Long2ObjectOpenHashMap<PalettedContainer<BlockState>> copies = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<CompoundTag> data = new Long2ObjectOpenHashMap<>();
    private final LongOpenHashSet broken = new LongOpenHashSet();
    private @Nullable Request asked = null;
    private boolean isCancelled = false;

    /**
     * @param onCopy
     *            told each time before something of a chunk is read
     */
    public CopiedScene(ServerLevel level, Consumer<ChunkPos> onCopy) {
        super(level);
        this.onCopy = onCopy;
    }

    // --- The thread of the server

    @Override
    public void hold(ChunkPos chunk) {
        onCopy.accept(chunk);
    }

    /** Goes on with what is asked for. */
    public void serve(long deadline) {
        Request request;
        synchronized (this) {
            request = asked;
        }
        if (request == null || !request.advance(deadline))
            return;
        synchronized (this) {
            if (asked == request)
                asked = null;
        }
    }

    /** Whoever waits stops at once, and whoever works at the next section. */
    public void cancel() {
        Request request;
        synchronized (this) {
            isCancelled = true;
            request = asked;
            asked = null;
        }
        if (request != null)
            request.cancel();
    }

    private final class Copying implements Request {
        private final Deque<ChunkPos> left;
        private final int lowest;
        private final int highest;
        private final CompletableFuture<@Nullable ChunkPos> missing = new CompletableFuture<>();
        private final Deque<BlockEntity> holders = new ArrayDeque<>();

        private Copying(Set<ChunkPos> chunks, int lowest, int highest) {
            this.left = new ArrayDeque<>(chunks);
            this.lowest = lowest;
            this.highest = highest;
        }

        @Override
        public boolean advance(long deadline) {
            try {
                return this.copy(deadline);
            } catch (RuntimeException failure) {
                // What cannot be read is a defect for whoever asked, and must not stop the server
                missing.completeExceptionally(failure);
                return true;
            }
        }

        private boolean copy(long deadline) {
            // At least one at each tick, however late it is
            do {
                if (!holders.isEmpty()) {
                    BlockEntity holder = holders.pop();
                    data.put(holder.getBlockPos().asLong(), Content.save(holder, CopiedScene.this.level()));
                    if (!Content.canBeSaved(holder, CopiedScene.this.level()))
                        broken.add(holder.getBlockPos().asLong());
                    continue;
                }
                if (left.isEmpty()) {
                    missing.complete(null);
                    return true;
                }
                ChunkPos chunk = left.pop();
                if (!this.copy(chunk)) {
                    missing.complete(chunk);
                    return true;
                }
            } while (System.nanoTime() < deadline);
            return false;
        }

        private boolean copy(ChunkPos pos) {
            LevelChunk chunk = CopiedScene.this.level().getChunkSource().getChunkNow(pos.x(), pos.z());
            if (chunk == null)
                return false;
            onCopy.accept(pos);
            boolean isNew = false;
            for (int y = lowest; y <= highest; y++) {
                long key = SectionPos.asLong(pos.x(), y, pos.z());
                if (copies.containsKey(key))
                    continue;
                copies.put(key, chunk.getSection(chunk.getSectionIndexFromSectionY(y)).getStates().copy());
                isNew = true;
            }
            if (isNew)
                for (Map.Entry<BlockPos, BlockEntity> holder : chunk.getBlockEntities().entrySet()) {
                    int y = holder.getKey().getY() >> 4;
                    if (y >= lowest && y <= highest && !data.containsKey(holder.getKey().asLong()))
                        holders.add(holder.getValue());
                }
            return true;
        }

        @Override
        public void cancel() {
            missing.cancel(false);
        }
    }

    // --- The other thread

    private <T> T await(Request request, CompletableFuture<T> answer) throws ExecutionException {
        synchronized (this) {
            if (isCancelled)
                throw new CancellationException();
            asked = request;
        }
        try {
            return answer.get();
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new CancellationException();
        }
    }

    @Override
    public @Nullable ChunkPos prepare(Set<ChunkPos> chunks, int bottom, int top) {
        int lowest = Math.max(bottom, this.level().getMinY()) >> 4;
        int highest = Math.min(top, this.level().getMaxY()) >> 4;
        Set<ChunkPos> wanted = new LinkedHashSet<>();
        for (ChunkPos chunk : chunks) {
            // Asked all the same without any section: whether it is loaded matters too
            boolean isKnown = lowest <= highest;
            for (int y = lowest; y <= highest && isKnown; y++)
                isKnown = copies.containsKey(SectionPos.asLong(chunk.x(), y, chunk.z()));
            if (!isKnown)
                wanted.add(chunk);
        }
        if (wanted.isEmpty())
            return null;
        Copying copying = new Copying(wanted, lowest, highest);
        try {
            return this.await(copying, copying.missing);
        } catch (ExecutionException failure) {
            throw new IllegalStateException(failure.getCause());
        }
    }

    @Override
    public <T> T ask(Task<T> task) throws Refusal {
        CompletableFuture<T> answer = new CompletableFuture<>();
        try {
            return this.await(new Request() {
                @Override
                public boolean advance(long deadline) {
                    try {
                        answer.complete(task.run());
                    } catch (Refusal | RuntimeException failure) {
                        answer.completeExceptionally(failure);
                    }
                    return true;
                }

                @Override
                public void cancel() {
                    answer.cancel(false);
                }
            }, answer);
        } catch (ExecutionException failure) {
            if (failure.getCause() instanceof Refusal refusal)
                throw refusal;
            throw new IllegalStateException(failure.getCause());
        }
    }

    @Override
    PalettedContainer<BlockState> find(int x, int y, int z) {
        synchronized (this) {
            if (isCancelled)
                throw new CancellationException();
        }
        long key = SectionPos.asLong(x, y, z);
        if (!copies.containsKey(key)) {
            ChunkPos gone = this.prepare(Set.of(new ChunkPos(x, z)), y << 4, y << 4);
            if (gone != null)
                throw new Gone(gone);
        }
        return copies.get(key);
    }

    @Override
    public boolean canBeSaved(BlockPos pos) {
        return !broken.contains(pos.asLong());
    }

    @Override
    Content readHolder(BlockState state, BlockPos pos) {
        return new Content(state, data.get(pos.asLong()));
    }
}
