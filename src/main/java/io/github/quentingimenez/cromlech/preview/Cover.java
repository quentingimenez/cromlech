/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.preview;

import io.github.quentingimenez.cromlech.core.ChangeSet;
import io.github.quentingimenez.cromlech.core.Changes;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.WorldPalette;
import it.unimi.dsi.fastutil.shorts.ShortOpenHashSet;
import it.unimi.dsi.fastutil.shorts.ShortSet;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.jetbrains.annotations.Nullable;

/**
 * Blocks one player sees and which are not there. The world never knows: every packet of the game goes through
 * {@link #filter} on its way to the player. It does not change once made, because packets come from several threads.
 */
public final class Cover {
    private static final int SECTION = 4096;

    private final ServerLevel level;
    private final Changes<Content> changes;
    private final WorldPalette palette;
    private final boolean isColored;
    /** By chunk. */
    private final Map<ChunkPos, Set<SectionPos>> sections = new LinkedHashMap<>();

    public Cover(ServerLevel level, ChangeSet<Content> changes, PreviewMode mode) {
        this.level = level;
        this.changes = mode == PreviewMode.BEFORE ? new Changes<>() : changes.changes();
        this.palette = new WorldPalette(level);
        this.isColored = mode == PreviewMode.CHANGES;
        this.changes.visitBoxes(
                (x, y, z) -> sections.computeIfAbsent(new ChunkPos(x >> 4, z >> 4), chunk -> new LinkedHashSet<>())
                        .add(SectionPos.of(x >> 4, y >> 4, z >> 4)));
    }

    public static Cover none(ServerLevel level) {
        return new Cover(level, new ChangeSet<>(new Changes<>()), PreviewMode.BEFORE);
    }

    private static BlockState glass(Content before, Content after, WorldPalette palette) {
        return switch (ChangeSet.kind(before, after, palette)) {
            case ADDED -> Blocks.STAINED_GLASS.lime().defaultBlockState();
            case REMOVED -> Blocks.STAINED_GLASS.red().defaultBlockState();
            case REPLACED -> Blocks.STAINED_GLASS.orange().defaultBlockState();
        };
    }

    ServerLevel level() {
        return level;
    }

    boolean hides(BlockPos pos) {
        return changes.contains(pos.getX(), pos.getY(), pos.getZ());
    }

    @Nullable
    Content get(int x, int y, int z) {
        if (!isColored)
            return changes.after(x, y, z);
        ChangeSet.Change<Content> change = changes.get(x, y, z);
        return change == null ? null : new Content(glass(change.before(), change.after(), palette), null);
    }

    private Content get(BlockPos pos) {
        return Objects.requireNonNull(this.get(pos.getX(), pos.getY(), pos.getZ()));
    }

    boolean isEmpty() {
        return changes.isEmpty();
    }

    Stream<SectionPos> sections() {
        return sections.values().stream().flatMap(Set::stream);
    }

    /**
     * Shows what is here in a section, and the real blocks where another cover hid them.
     *
     * @param before
     *            what the player may see there now. When it is only one, what does not change is not sent again
     */
    void show(SectionPos section, List<Cover> before, Consumer<Packet<?>> out) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(section.x(), section.z());
        Map<BlockPos, Content> blocks = new LinkedHashMap<>();
        for (int number = 0; number < SECTION; number++) {
            int x = section.minBlockX() + (number & 15);
            int y = section.minBlockY() + (number >> 8);
            int z = section.minBlockZ() + (number >> 4 & 15);
            Content now = this.get(x, y, z);
            boolean wasHidden = false;
            boolean isTheSame = before.size() == 1;
            for (Cover old : before) {
                Content was = old.get(x, y, z);
                wasHidden |= was != null;
                isTheSame &= Objects.equals(was, now);
            }
            if (isTheSame)
                continue;
            BlockPos pos = new BlockPos(x, y, z);
            if (now != null)
                blocks.put(pos, now);
            // Without its chunk, the player does not have the real one either
            else if (wasHidden && chunk != null)
                blocks.put(pos, Content.read(level, pos));
        }
        if (!blocks.isEmpty())
            send(level, section, blocks, out);
    }

    private void send(SectionPos section, Consumer<Packet<?>> out) {
        this.show(section, List.of(), out);
    }

    private static void send(ServerLevel level, SectionPos section, Map<BlockPos, Content> blocks,
            Consumer<Packet<?>> out) {
        ShortSet positions = new ShortOpenHashSet();
        LevelChunkSection drawn = new LevelChunkSection(level.palettedContainerFactory());
        blocks.forEach((pos, content) -> {
            positions.add(SectionPos.sectionRelativePos(pos));
            drawn.setBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15, content.state(), false);
        });
        out.accept(new ClientboundSectionBlocksUpdatePacket(section, positions, drawn));
        blocks.forEach((pos, content) -> {
            BlockEntity holder = content.createHolder(level, pos);
            if (holder != null)
                out.accept(ClientboundBlockEntityDataPacket.create(holder));
        });
    }

    /** Sends a packet of the game, then hides again what it uncovered. */
    void filter(Packet<?> packet, Consumer<Packet<?>> out) {
        switch (packet) {
            case ClientboundBlockUpdatePacket update when this.hides(update.getPos()) ->
                out.accept(new ClientboundBlockUpdatePacket(update.getPos(), this.get(update.getPos()).state()));
            case ClientboundBlockEntityDataPacket data when this.hides(data.getPos()) -> {
                // The one of the hidden block: ours are not sent through here
            }
            case ClientboundSectionBlocksUpdatePacket update -> {
                out.accept(packet);
                Set<SectionPos> touched = new HashSet<>();
                update.runUpdates((pos, state) -> {
                    if (this.hides(pos))
                        touched.add(SectionPos.of(pos));
                });
                touched.forEach(section -> this.send(section, out));
            }
            case ClientboundLevelChunkWithLightPacket chunk -> {
                out.accept(packet);
                sections.getOrDefault(new ChunkPos(chunk.x(), chunk.z()), Set.of())
                        .forEach(section -> this.send(section, out));
            }
            case ClientboundBundlePacket bundle -> {
                // The same one goes to other players: it is not changed
                List<Packet<?>> before = new ArrayList<>();
                List<Packet<? super ClientGamePacketListener>> after = new ArrayList<>();
                for (Packet<? super ClientGamePacketListener> part : bundle.subPackets()) {
                    before.add(part);
                    this.filter(part, sent -> after.add(forTheGame(sent)));
                }
                out.accept(after.equals(before) ? packet : new ClientboundBundlePacket(after));
            }
            default -> out.accept(packet);
        }
    }

    // What replaces a part of a bundle is for the game too
    @SuppressWarnings("unchecked")
    private static Packet<? super ClientGamePacketListener> forTheGame(Packet<?> packet) {
        return (Packet<? super ClientGamePacketListener>) packet;
    }
}
