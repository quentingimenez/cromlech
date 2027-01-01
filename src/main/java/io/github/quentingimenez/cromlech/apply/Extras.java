/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.CellSet;
import io.github.quentingimenez.cromlech.core.Hops;
import io.github.quentingimenez.cromlech.world.Pending;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;

/**
 * What a change has to know besides the blocks.
 *
 * @param rooms
 *            inside the outlines, where nothing was and where nothing changes: what is put there since stays behind
 * @param before
 *            what the game had to do soon to these blocks, for the way back
 * @param after
 *            what it has to do once they changed
 * @param gone
 *            the decorations which are not there any more: the disk may still have them
 * @param past
 *            what the steps before did to the blocks, each one from the next one, the last one first
 */
record Extras(Set<Cell> rooms, Pending before, Pending after, List<UUID> gone, List<Hops.Difference> past) {
    static final Extras NONE = new Extras(Set.of(), Pending.NONE, Pending.NONE, List.of(), List.of());
    /** Most of the time, a step is just the opposite of the next one: it is only counted. */
    static final String PAST = "past";
    private static final int NUMBERS = 3;
    private static final long[] NOTHING = new long[0];

    CompoundTag write() {
        CompoundTag tag = new CompoundTag();
        tag.putIntArray("rooms",
                rooms.stream().flatMapToInt(cell -> IntStream.of(cell.x(), cell.y(), cell.z())).toArray());
        tag.store("before", Pending.CODEC, before);
        tag.store("after", Pending.CODEC, after);
        tag.store("gone", UUIDUtil.CODEC.listOf(), gone);
        ListTag steps = new ListTag();
        past.forEach(difference -> steps.add(write(difference)));
        tag.put(PAST, steps);
        return tag;
    }

    static Extras read(CompoundTag tag) {
        int[] numbers = tag.getIntArray("rooms").orElseThrow();
        Set<Cell> rooms = new CellSet();
        for (int at = 0; at < numbers.length; at += NUMBERS)
            rooms.add(new Cell(numbers[at], numbers[at + 1], numbers[at + 2]));
        return new Extras(rooms, tag.read("before", Pending.CODEC).orElse(Pending.NONE),
                tag.read("after", Pending.CODEC).orElse(Pending.NONE),
                tag.read("gone", UUIDUtil.CODEC.listOf()).orElse(List.of()), readPast(tag));
    }

    /** From the same tag, or from one which only has this. */
    static List<Hops.Difference> readPast(CompoundTag tag) {
        return tag.getListOrEmpty(PAST).compoundStream()
                .map(step -> step.isEmpty()
                        ? Hops.Difference.NONE
                        : new Hops.Difference(read(step, "less"), read(step, "more")))
                .toList();
    }

    private static CompoundTag write(Hops.Difference difference) {
        CompoundTag tag = new CompoundTag();
        write(tag, "less", difference.less());
        write(tag, "more", difference.more());
        return tag;
    }

    private static void write(CompoundTag tag, String name, Hops hops) {
        if (hops.isNothing())
            return;
        tag.putLongArray(name + "_moves", hops.numbersOfMoves());
        tag.putLongArray(name + "_gone", hops.gone().toLongArray());
        tag.putLongArray(name + "_come", hops.come().toLongArray());
    }

    private static Hops read(CompoundTag tag, String name) {
        return Hops.of(tag.getLongArray(name + "_moves").orElse(NOTHING),
                tag.getLongArray(name + "_gone").orElse(NOTHING), tag.getLongArray(name + "_come").orElse(NOTHING));
    }
}
