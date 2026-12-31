/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.preview;

import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.ChangeSet;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.WorldPalette;
import it.unimi.dsi.fastutil.shorts.ShortOpenHashSet;
import it.unimi.dsi.fastutil.shorts.ShortSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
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
    static final Cover NONE = new Cover(null, Map.of());

    private final ServerLevel level;
    private final Map<BlockPos, Content> blocks;
    private final Map<SectionPos, Set<BlockPos>> sections = new HashMap<>();

    private Cover(ServerLevel level, Map<BlockPos, Content> blocks) {
        this.level = level;
        this.blocks = blocks;
        for (BlockPos pos : blocks.keySet())
            sections.computeIfAbsent(SectionPos.of(pos), section -> new HashSet<>()).add(pos);
    }

    static Cover of(ServerLevel level, ChangeSet<Content> changes, PreviewMode mode) {
        if (mode == PreviewMode.BEFORE)
            return NONE;
        Map<BlockPos, Content> blocks = new HashMap<>();
        WorldPalette palette = new WorldPalette(level);
        changes.changes().forEach((cell, change) -> blocks.put(Content.pos(cell),
                mode == PreviewMode.AFTER ? change.after() : new Content(glass(changes, cell, palette), null)));
        return new Cover(level, blocks);
    }

    private static BlockState glass(ChangeSet<Content> changes, Cell cell, WorldPalette palette) {
        return switch (changes.kind(cell, palette)) {
            case ADDED -> Blocks.STAINED_GLASS.lime().defaultBlockState();
            case REMOVED -> Blocks.STAINED_GLASS.red().defaultBlockState();
            case REPLACED -> Blocks.STAINED_GLASS.orange().defaultBlockState();
        };
    }

    boolean hides(BlockPos pos) {
        return blocks.containsKey(pos);
    }

    @Nullable
    Content get(BlockPos pos) {
        return blocks.get(pos);
    }

    boolean isEmpty() {
        return blocks.isEmpty();
    }

    /** Shows these blocks, and the real ones where another cover hid them. */
    void replace(Cover old, Consumer<Packet<?>> out) {
        Map<SectionPos, Set<BlockPos>> bare = new HashMap<>();
        for (BlockPos pos : old.blocks.keySet())
            if (!this.hides(pos))
                bare.computeIfAbsent(SectionPos.of(pos), section -> new HashSet<>()).add(pos);
        bare.forEach((section, positions) -> {
            LevelChunk chunk = old.level.getChunkSource().getChunkNow(section.x(), section.z());
            // Otherwise the player does not have it either
            if (chunk == null)
                return;
            Map<BlockPos, Content> real = new HashMap<>();
            for (BlockPos pos : positions)
                real.put(pos, Content.read(old.level, pos));
            send(old.level, section, real, out);
        });
        sections.keySet().forEach(section -> this.send(section, out));
    }

    private void send(SectionPos section, Consumer<Packet<?>> out) {
        Map<BlockPos, Content> covered = new HashMap<>();
        for (BlockPos pos : sections.get(section))
            covered.put(pos, blocks.get(pos));
        send(level, section, covered, out);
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
                out.accept(new ClientboundBlockUpdatePacket(update.getPos(), blocks.get(update.getPos()).state()));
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
                List<SectionPos> inside = sections.keySet().stream()
                        .filter(section -> section.x() == chunk.x() && section.z() == chunk.z()).toList();
                inside.forEach(section -> this.send(section, out));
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
