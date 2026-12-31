/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.world.Pending;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.IntStream;
import net.minecraft.nbt.CompoundTag;

/**
 * What a change has to know besides the blocks.
 *
 * @param rooms
 *            inside the outlines, where nothing was and where nothing changes: what is put there since stays behind
 * @param before
 *            what the game had to do soon to these blocks, for the way back
 * @param after
 *            what it has to do once they changed
 */
record Extras(Set<Cell> rooms, Pending before, Pending after) {
    static final Extras NONE = new Extras(Set.of(), Pending.NONE, Pending.NONE);
    private static final int NUMBERS = 3;

    CompoundTag write() {
        CompoundTag tag = new CompoundTag();
        tag.putIntArray("rooms",
                rooms.stream().flatMapToInt(cell -> IntStream.of(cell.x(), cell.y(), cell.z())).toArray());
        tag.store("before", Pending.CODEC, before);
        tag.store("after", Pending.CODEC, after);
        return tag;
    }

    static Extras read(CompoundTag tag) {
        int[] numbers = tag.getIntArray("rooms").orElseThrow();
        Set<Cell> rooms = new LinkedHashSet<>();
        for (int at = 0; at < numbers.length; at += NUMBERS)
            rooms.add(new Cell(numbers[at], numbers[at + 1], numbers[at + 2]));
        return new Extras(rooms, tag.read("before", Pending.CODEC).orElseThrow(),
                tag.read("after", Pending.CODEC).orElseThrow());
    }
}
