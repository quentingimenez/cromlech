/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.project;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.world.item.DyeColor;

/** Whether a player sees an outline, and its color. */
public record OutlineStyle(boolean isShown, DyeColor color) {
    public static final Codec<OutlineStyle> CODEC = RecordCodecBuilder
            .create(instance -> instance
                    .group(Codec.BOOL.fieldOf("shown").forGetter(OutlineStyle::isShown),
                            DyeColor.CODEC.fieldOf("color").forGetter(OutlineStyle::color))
                    .apply(instance, OutlineStyle::new));
}
