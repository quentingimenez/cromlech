/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.quentingimenez.cromlech.tool.Stillness;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The game does not tell which block a bucket is used on, and fills it even when the lava has to stay. */
@Mixin(BucketItem.class)
public abstract class BucketItemMixin {
    @ModifyExpressionValue(method = "use", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;mayInteract(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/BlockPos;)Z"))
    private boolean cromlech$leaveAlone(boolean isAllowed, @Local(argsOnly = true) Player player,
            @Local BlockHitResult hit) {
        return isAllowed && !Stillness.protects(player, hit.getBlockPos())
                && !Stillness.protects(player, hit.getBlockPos().relative(hit.getDirection()));
    }
}
