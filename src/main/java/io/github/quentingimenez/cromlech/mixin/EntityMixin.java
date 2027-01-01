/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.quentingimenez.cromlech.world.Frozen;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Whoever hits from outside makes a stand or a frame drop what it holds, which is already written down. */
@Mixin(Entity.class)
public abstract class EntityMixin {
    @ModifyReturnValue(method = "isInvulnerableToBase", at = @At("RETURN"))
    private boolean cromlech$leaveAlone(boolean isInvulnerable) {
        return isInvulnerable || Frozen.refuses((Entity) (Object) this);
    }
}
