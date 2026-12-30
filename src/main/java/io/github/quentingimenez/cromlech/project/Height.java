/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.project;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/** The first and the last layer, when they are not guessed. */
public record Height(int bottom, int top) {
    public static final Codec<Height> CODEC = RecordCodecBuilder
            .create(instance -> instance.group(Codec.INT.fieldOf("bottom").forGetter(Height::bottom),
                    Codec.INT.fieldOf("top").forGetter(Height::top)).apply(instance, Height::new));

    public Height {
        if (bottom > top) {
            int higher = bottom;
            bottom = top;
            top = higher;
        }
    }
}
