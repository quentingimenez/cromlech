/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.quentingimenez.cromlech.project.Project;
import java.util.UUID;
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
 */
public record Entry(int number, int step, UUID owner, String ownerName, long time, boolean isUndone, int dataVersion,
        Project before, Project after, int size) {
    static final Codec<Entry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.fieldOf("number").forGetter(Entry::number), Codec.INT.fieldOf("step").forGetter(Entry::step),
            UUIDUtil.CODEC.fieldOf("owner").forGetter(Entry::owner),
            Codec.STRING.fieldOf("owner_name").forGetter(Entry::ownerName),
            Codec.LONG.fieldOf("time").forGetter(Entry::time), Codec.BOOL.fieldOf("undone").forGetter(Entry::isUndone),
            Codec.INT.fieldOf("data_version").forGetter(Entry::dataVersion),
            Project.CODEC.fieldOf("before").forGetter(Entry::before),
            Project.CODEC.fieldOf("after").forGetter(Entry::after),
            Codec.INT.optionalFieldOf("size", 0).forGetter(Entry::size)).apply(instance, Entry::new));

    Entry flipped(int step, long time) {
        return new Entry(number, step, owner, ownerName, time, !isUndone, dataVersion, before, after, size);
    }
}
