/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.quentingimenez.cromlech.world.Frozen;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** A block drops what it is before it goes away: where it may not, it would be there twice. */
@Mixin(ServerExplosion.class)
public abstract class ServerExplosionMixin {
    @Shadow
    @Final
    private ServerLevel level;

    @ModifyReturnValue(method = "calculateExplodedPositions", at = @At("RETURN"))
    private List<BlockPos> cromlech$leaveAlone(List<BlockPos> places) {
        places.removeIf(pos -> Frozen.refuses(level, pos));
        return places;
    }
}
