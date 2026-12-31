/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.mixin;

import io.github.quentingimenez.cromlech.world.Frozen;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Players still walk where a large change is under way, but the items there are already written down. */
@Mixin(Player.class)
public abstract class PlayerMixin {
    @Inject(method = "touch", at = @At("HEAD"), cancellable = true)
    private void cromlech$leaveAlone(Entity entity, CallbackInfo info) {
        if (Frozen.refuses(entity.level(), entity.blockPosition()))
            info.cancel();
    }
}
