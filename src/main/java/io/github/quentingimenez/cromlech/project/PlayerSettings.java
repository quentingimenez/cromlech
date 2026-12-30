/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.project;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Optional;
import net.minecraft.world.item.DyeColor;

/** What a player works on, whether it is shown to them, and how they like to see it. */
public record PlayerSettings(Optional<String> project, boolean isShown, OutlineStyle before, OutlineStyle after) {
    public static final PlayerSettings DEFAULT = new PlayerSettings(Optional.empty(), true,
            new OutlineStyle(true, DyeColor.RED), new OutlineStyle(true, DyeColor.LIME));
    public static final Codec<PlayerSettings> CODEC = RecordCodecBuilder
            .create(instance -> instance
                    .group(Codec.STRING.optionalFieldOf("project").forGetter(PlayerSettings::project),
                            Codec.BOOL.optionalFieldOf("shown", DEFAULT.isShown).forGetter(PlayerSettings::isShown),
                            OutlineStyle.CODEC.optionalFieldOf("before", DEFAULT.before)
                                    .forGetter(PlayerSettings::before),
                            OutlineStyle.CODEC.optionalFieldOf("after", DEFAULT.after).forGetter(PlayerSettings::after))
                    .apply(instance, PlayerSettings::new));

    public PlayerSettings withProject(Optional<String> project) {
        return new PlayerSettings(project, isShown, before, after);
    }

    public PlayerSettings withShown(boolean isShown) {
        return new PlayerSettings(project, isShown, before, after);
    }

    public PlayerSettings withOutline(boolean isAfter, OutlineStyle style) {
        return isAfter
                ? new PlayerSettings(project, isShown, before, style)
                : new PlayerSettings(project, isShown, style, after);
    }
}
