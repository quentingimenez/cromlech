/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.ChangeSet;
import io.github.quentingimenez.cromlech.core.Space;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.Decoration;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/**
 * An entry with all its blocks, as it is on the disk.
 *
 * @param extras
 *            the first files did not have them
 */
record Saved(Entry entry, ChangeSet<Content> changes, List<Decoration> decorations, Space space,
        @Nullable Extras extras) {
    /** The part which is read alone, to list the entries. */
    static final String HEADER = "entry";
    /** For each block: its place, what is there before and after (a state, what it holds) and where it comes from. */
    private static final int NUMBERS = 11;
    private static final int NOTHING = -1;

    /** Where something changes. A painting may be in the chunk next to its wall. */
    Set<ChunkPos> chunks() {
        return chunks(changes, decorations);
    }

    static Set<ChunkPos> chunks(ChangeSet<Content> changes, List<Decoration> decorations) {
        Set<ChunkPos> chunks = new HashSet<>();
        changes.changes().keySet().forEach(cell -> chunks.add(new ChunkPos(cell.x() >> 4, cell.z() >> 4)));
        decorations.forEach(decoration -> chunks.addAll(decoration.chunks()));
        return chunks;
    }

    CompoundTag write() {
        ListTag states = new ListTag();
        ListTag contents = new ListTag();
        Map<BlockState, Integer> known = new HashMap<>();
        int[] blocks = new int[changes.changes().size() * NUMBERS];
        int at = 0;
        for (Map.Entry<Cell, ChangeSet.Change<Content>> entry : changes.changes().entrySet()) {
            ChangeSet.Change<Content> change = entry.getValue();
            at = put(blocks, at, entry.getKey());
            for (Content content : List.of(change.before(), change.after())) {
                Integer state = known.get(content.state());
                if (state == null) {
                    state = states.size();
                    known.put(content.state(), state);
                    states.add(NbtUtils.writeBlockState(content.state()));
                }
                blocks[at++] = state;
                blocks[at++] = content.data() == null ? NOTHING : contents.size();
                if (content.data() != null)
                    contents.add(content.data());
            }
            blocks[at++] = change.from() == null ? NOTHING : 1;
            at = put(blocks, at, change.from() == null ? Cell.ZERO : change.from());
        }
        CompoundTag tag = new CompoundTag();
        tag.store(HEADER, Entry.CODEC, entry);
        tag.put("states", states);
        tag.put("contents", contents);
        tag.putIntArray("blocks", blocks);
        tag.store("decorations", Decoration.CODEC.listOf(), decorations);
        tag.putIntArray("space", space.numbers());
        if (extras != null)
            tag.put("extras", extras.write());
        return tag;
    }

    private static int put(int[] numbers, int at, Cell cell) {
        numbers[at] = cell.x();
        numbers[at + 1] = cell.y();
        numbers[at + 2] = cell.z();
        return at + 3;
    }

    private static Cell cell(int[] numbers, int at) {
        return new Cell(numbers[at], numbers[at + 1], numbers[at + 2]);
    }

    static Saved read(CompoundTag tag, HolderLookup.Provider registries) throws IOException {
        try {
            HolderGetter<Block> known = registries.lookupOrThrow(Registries.BLOCK);
            List<BlockState> states = tag.getListOrEmpty("states").compoundStream()
                    .map(state -> NbtUtils.readBlockState(known, state)).toList();
            ListTag contents = tag.getListOrEmpty("contents");
            int[] blocks = tag.getIntArray("blocks").orElseThrow();
            if (blocks.length % NUMBERS != 0)
                throw new IOException("A block is cut");
            Map<Cell, ChangeSet.Change<Content>> changes = new LinkedHashMap<>();
            for (int at = 0; at < blocks.length; at += NUMBERS)
                changes.put(cell(blocks, at),
                        new ChangeSet.Change<>(content(states, contents, blocks, at + 3),
                                content(states, contents, blocks, at + 5),
                                blocks[at + 7] == NOTHING ? null : cell(blocks, at + 8)));
            return new Saved(tag.read(HEADER, Entry.CODEC).orElseThrow(), new ChangeSet<>(changes),
                    tag.read("decorations", Decoration.CODEC.listOf()).orElseThrow(),
                    // The first files did not tell
                    tag.getIntArray("space").map(Space::new).orElseGet(() -> new Space(List.of(changes.keySet()))),
                    tag.getCompound("extras").map(Extras::read).orElse(null));
        } catch (RuntimeException broken) {
            throw new IOException("Not an entry of the history", broken);
        }
    }

    private static Content content(List<BlockState> states, ListTag contents, int[] blocks, int at) {
        return new Content(states.get(blocks[at]),
                blocks[at + 1] == NOTHING ? null : contents.getCompound(blocks[at + 1]).orElseThrow());
    }
}
