/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.quentingimenez.cromlech.core.Chain;
import io.github.quentingimenez.cromlech.core.Footprint;
import io.github.quentingimenez.cromlech.project.Project;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import net.minecraft.core.UUIDUtil;

/**
 * One change of the world, which can be undone and done again.
 *
 * @param step
 *            grows each time something is applied, undone or done again: the last one is the first to undo
 * @param size
 *            how many places are looked at to go back: the blocks which change and the rooms. The first files did not
 *            tell
 * @param dataVersion
 *            the version of the game: another one may not have the same blocks
 * @param place
 *            roughly where it is. The first files did not tell it here: they go with no other one
 * @param over
 *            the numbers of those which were done at the same place when this one was made
 */
public record Entry(int number, int step, UUID owner, String ownerName, long time, boolean isUndone, int dataVersion,
        Project before, Project after, int size, Footprint place, List<Integer> over) {
    private static final Codec<Footprint> PLACE = Codec.INT_STREAM.xmap(numbers -> Footprint.of(numbers.toArray()),
            place -> IntStream.of(place.numbers()));
    static final Codec<Entry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.fieldOf("number").forGetter(Entry::number), Codec.INT.fieldOf("step").forGetter(Entry::step),
            UUIDUtil.CODEC.fieldOf("owner").forGetter(Entry::owner),
            Codec.STRING.fieldOf("owner_name").forGetter(Entry::ownerName),
            Codec.LONG.fieldOf("time").forGetter(Entry::time), Codec.BOOL.fieldOf("undone").forGetter(Entry::isUndone),
            Codec.INT.fieldOf("data_version").forGetter(Entry::dataVersion),
            Project.CODEC.fieldOf("before").forGetter(Entry::before),
            Project.CODEC.fieldOf("after").forGetter(Entry::after),
            Codec.INT.optionalFieldOf("size", 0).forGetter(Entry::size),
            PLACE.optionalFieldOf("place", Footprint.NOWHERE).forGetter(Entry::place),
            Codec.INT.listOf().optionalFieldOf("over", List.of()).forGetter(Entry::over)).apply(instance, Entry::new));

    /** One which goes with no other one. */
    Entry(int number, int step, UUID owner, String ownerName, long time, boolean isUndone, int dataVersion,
            Project before, Project after, int size) {
        this(number, step, owner, ownerName, time, isUndone, dataVersion, before, after, size, Footprint.NOWHERE,
                List.of());
    }

    /** What changes it: to undo it, or to do it again. */
    public Order.Kind back() {
        return isUndone ? Order.Kind.REDO : Order.Kind.UNDO;
    }

    Chain.Link link() {
        return new Chain.Link(number, isUndone, place, over);
    }

    Entry flipped(int step, long time) {
        return new Entry(number, step, owner, ownerName, time, !isUndone, dataVersion, before, after, size, place,
                over);
    }
}
