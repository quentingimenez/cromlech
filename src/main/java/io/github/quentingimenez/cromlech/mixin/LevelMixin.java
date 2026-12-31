/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.mixin;

import io.github.quentingimenez.cromlech.world.Frozen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A block which is put where a large change is under way would be lost, or in the way: it is refused. */
@Mixin(Level.class)
public abstract class LevelMixin {
    @Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z", at = @At("HEAD"), cancellable = true)
    private void cromlech$refuse(BlockPos pos, BlockState state, int flags, int limit,
            CallbackInfoReturnable<Boolean> info) {
        if (Frozen.refuses((Level) (Object) this, pos))
            info.setReturnValue(false);
    }

    /** It drops what it is before it goes away: a torch without its wall, for instance. */
    @Inject(method = "destroyBlock(Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/entity/Entity;I)Z", at = @At("HEAD"), cancellable = true)
    private void cromlech$leaveAlone(BlockPos pos, boolean isDropped, @Nullable Entity breaker, int limit,
            CallbackInfoReturnable<Boolean> info) {
        if (Frozen.refuses((Level) (Object) this, pos))
            info.setReturnValue(false);
    }
}
