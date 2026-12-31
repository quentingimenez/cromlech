/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.project;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.level.dimension.DimensionType;

/** The first and the last layer, when they are not guessed. */
public record Height(int bottom, int top) {
    /** No world goes further. */
    public static final int LOWEST = DimensionType.MIN_Y;
    public static final int HIGHEST = DimensionType.MAX_Y;
    /** What is too far is brought back, not refused: the other projects are in the same file. */
    private static final Codec<Integer> LAYER = Codec.INT.xmap(y -> Math.clamp(y, LOWEST, HIGHEST), y -> y);
    public static final Codec<Height> CODEC = RecordCodecBuilder.create(instance -> instance
            .group(LAYER.fieldOf("bottom").forGetter(Height::bottom), LAYER.fieldOf("top").forGetter(Height::top))
            .apply(instance, Height::new));

    public Height {
        if (bottom > top) {
            int higher = bottom;
            bottom = top;
            top = higher;
        }
    }

    public Height moved(int up) {
        return new Height(bottom + up, top + up);
    }

    public boolean isInAWorld() {
        return bottom >= LOWEST && top <= HIGHEST;
    }
}
