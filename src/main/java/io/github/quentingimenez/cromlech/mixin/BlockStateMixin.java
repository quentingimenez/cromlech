/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.mixin;

import io.github.quentingimenez.cromlech.world.Frozen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.redstone.Orientation;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** TNT which is lit from outside of a large change could not go away: it would be there twice. */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class BlockStateMixin {
    @Inject(method = "handleNeighborChanged", at = @At("HEAD"), cancellable = true)
    private void cromlech$tellItLater(Level level, BlockPos pos, Block changed, @Nullable Orientation orientation,
            boolean isPushed, CallbackInfo info) {
        if (Frozen.tellsLater(level, pos, changed))
            info.cancel();
    }
}
