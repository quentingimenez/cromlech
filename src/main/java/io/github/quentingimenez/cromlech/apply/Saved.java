/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.ChangeSet;
import io.github.quentingimenez.cromlech.core.Changes;
import io.github.quentingimenez.cromlech.core.Hops;
import io.github.quentingimenez.cromlech.core.Space;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.Decoration;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.visitors.FieldSelector;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.util.datafix.DataFixers;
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
    private static final String STATES = "states";
    private static final String CHANGES = "blocks";
    private static final String SAME = "same";
    private static final Set<String> AIR = Set.of("minecraft:air", "minecraft:cave_air", "minecraft:void_air");
    private static final String EXTRAS = "extras";
    /** For each block: its place, what is there before and after (a state, what it holds) and where it comes from. */
    private static final int NUMBERS = 11;
    private static final int NOTHING = -1;
    /** How a structure names what a block or an entity holds. */
    private static final String WRAPPED = "nbt";

    /** Where something changes, or was: after a crash, the disk may still have it there. */
    Set<ChunkPos> chunks() {
        return chunks(Touched.of(changes).chunks(), decorations);
    }

    static Set<ChunkPos> chunks(Set<ChunkPos> touched, List<Decoration> decorations) {
        Set<ChunkPos> chunks = places(touched, decorations);
        decorations.forEach(decoration -> decoration.takenFrom().ifPresent(chunks::add));
        return chunks;
    }

    /** Without where a cart rolled away. A painting may be in the chunk next to its wall. */
    static Set<ChunkPos> places(Set<ChunkPos> touched, List<Decoration> decorations) {
        Set<ChunkPos> chunks = new HashSet<>(touched);
        decorations.forEach(decoration -> chunks.addAll(decoration.chunks()));
        return chunks;
    }

    CompoundTag write() {
        Blocks blocks = new Blocks(new ListTag(), new HashMap<>(), new ListTag());
        CompoundTag tag = new CompoundTag();
        tag.store(HEADER, Entry.CODEC, entry);
        tag.putIntArray(CHANGES, blocks.numbers(changes.changes()));
        tag.putIntArray(SAME, blocks.numbers(changes.same()));
        tag.put(STATES, blocks.states);
        tag.put("contents", blocks.contents);
        tag.store("decorations", Decoration.CODEC.listOf(), decorations);
        tag.putIntArray("space", space.numbers());
        if (extras != null)
            tag.put(EXTRAS, extras.write());
        return tag;
    }

    /** Each kind of block is written once. */
    private record Blocks(ListTag states, Map<BlockState, Integer> known, ListTag contents) {
        int[] numbers(Changes<Content> changes) {
            int[] blocks = new int[changes.size() * NUMBERS];
            int at = 0;
            for (Map.Entry<Cell, ChangeSet.Change<Content>> entry : changes.entrySet()) {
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
            return blocks;
        }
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
            List<BlockState> states = states(tag, registries);
            ListTag contents = tag.getListOrEmpty("contents");
            Changes<Content> changes = changes(states, contents, tag.getIntArray(CHANGES).orElseThrow());
            // The first files did not tell
            Changes<Content> same = changes(states, contents, tag.getIntArray(SAME).orElse(new int[0]));
            return new Saved(tag.read(HEADER, Entry.CODEC).orElseThrow(), new ChangeSet<>(changes, same),
                    tag.read("decorations", Decoration.CODEC.listOf()).orElseThrow(),
                    // The first files did not tell
                    tag.getIntArray("space").map(Space::new).orElseGet(() -> new Space(List.of(changes.keySet()))),
                    tag.getCompound(EXTRAS).map(Extras::read).orElse(null));
        } catch (RuntimeException broken) {
            throw new IOException("Not an entry of the history", broken);
        }
    }

    private static List<BlockState> states(CompoundTag tag, HolderLookup.Provider registries) {
        HolderGetter<Block> known = registries.lookupOrThrow(Registries.BLOCK);
        return tag.getListOrEmpty(STATES).compoundStream().map(state -> NbtUtils.readBlockState(known, state)).toList();
    }

    private static Changes<Content> changes(List<BlockState> states, ListTag contents, int[] blocks)
            throws IOException {
        checkLength(blocks);
        Changes<Content> changes = new Changes<>();
        for (int at = 0; at < blocks.length; at += NUMBERS)
            changes.put(cell(blocks, at), new ChangeSet.Change<>(content(states, contents, blocks, at + 3),
                    content(states, contents, blocks, at + 5), from(blocks, at)));
        return changes;
    }

    private static @Nullable Cell from(int[] blocks, int at) {
        return blocks[at + 7] == NOTHING ? null : cell(blocks, at + 8);
    }

    private static void checkLength(int[] blocks) throws IOException {
        if (blocks.length % NUMBERS != 0)
            throw new IOException("A block is cut");
    }

    /** What is needed for the hops: nothing of what the blocks hold. */
    static final FieldSelector[] FOR_HOPS = {new FieldSelector(CompoundTag.TYPE, HEADER),
            new FieldSelector(ListTag.TYPE, STATES), new FieldSelector(IntArrayTag.TYPE, CHANGES),
            new FieldSelector(IntArrayTag.TYPE, SAME), new FieldSelector(EXTRAS, ListTag.TYPE, Extras.PAST)};

    /** What each of its steps did to the blocks, the first one first. */
    static List<Hops> readHops(CompoundTag tag) throws IOException {
        try {
            // An older game wrote them another way, and gave other names to some of them
            List<Boolean> areAir = tag.getListOrEmpty(STATES).compoundStream()
                    .map(state -> AIR.contains(state.getStringOr("id", state.getStringOr("Name", "")))).toList();
            Hops.Builder last = new Hops.Builder();
            for (String name : List.of(CHANGES, SAME)) {
                int[] blocks = tag.getIntArray(name).orElse(new int[0]);
                checkLength(blocks);
                for (int at = 0; at < blocks.length; at += NUMBERS)
                    last.add(cell(blocks, at), !areAir.get(blocks[at + 3]), !areAir.get(blocks[at + 5]),
                            from(blocks, at));
            }
            List<Hops> hops = new ArrayList<>(List.of(last.build()));
            for (Hops.Difference difference : Extras.readPast(tag.getCompoundOrEmpty(EXTRAS)))
                hops.addFirst(difference.before(hops.getFirst()));
            return hops;
        } catch (RuntimeException broken) {
            throw new IOException("Not an entry of the history", broken);
        }
    }

    static Saved readToFinish(CompoundTag tag, HolderLookup.Provider registries) throws IOException {
        int from = tag.read(HEADER, Entry.CODEC).orElseThrow(() -> new IOException("Without its header")).dataVersion();
        int now = SharedConstants.getCurrentVersion().dataVersion().version();
        if (from > now)
            throw new IOException("From a newer version of the game");
        if (from == now)
            return read(tag, registries);
        try {
            // The game knows how to update a building of a structure block
            CompoundTag building = new CompoundTag();
            building.put("palette", tag.getListOrEmpty(STATES));
            building.put("blocks", wrapped(tag.getListOrEmpty("contents").compoundStream()));
            building = DataFixTypes.STRUCTURE.updateToCurrentVersion(DataFixers.getDataFixer(), building, from);
            CompoundTag updated = tag.copy();
            updated.put(STATES, building.getListOrEmpty("palette"));
            ListTag contents = new ListTag();
            building.getListOrEmpty("blocks").compoundStream().map(block -> block.getCompoundOrEmpty(WRAPPED))
                    .forEach(contents::add);
            updated.put("contents", contents);
            Saved saved = read(updated, registries);
            return new Saved(saved.entry, saved.changes,
                    saved.decorations.stream().map(one -> one.updated(data -> updated(data, from))).toList(),
                    saved.space, saved.extras);
        } catch (RuntimeException broken) {
            throw new IOException("Cannot be updated", broken);
        }
    }

    private static CompoundTag updated(CompoundTag entity, int from) {
        CompoundTag building = new CompoundTag();
        building.put("entities", wrapped(Stream.of(entity)));
        return DataFixTypes.STRUCTURE.updateToCurrentVersion(DataFixers.getDataFixer(), building, from)
                .getListOrEmpty("entities").getCompoundOrEmpty(0).getCompoundOrEmpty(WRAPPED);
    }

    private static ListTag wrapped(Stream<CompoundTag> all) {
        ListTag list = new ListTag();
        all.forEach(one -> {
            CompoundTag around = new CompoundTag();
            around.put(WRAPPED, one);
            list.add(around);
        });
        return list;
    }

    private static Content content(List<BlockState> states, ListTag contents, int[] blocks, int at) {
        return new Content(states.get(blocks[at]),
                blocks[at + 1] == NOTHING ? null : contents.getCompound(blocks[at + 1]).orElseThrow());
    }
}
