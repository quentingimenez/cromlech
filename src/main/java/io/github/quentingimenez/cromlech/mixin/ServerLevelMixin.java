/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.mixin;

import io.github.quentingimenez.cromlech.world.Frozen;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Nothing moves where a large change is under way. */
@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin {
    /** The hoppers, the pistons, and all that a block has to do later: it waits. */
    @Inject(method = "shouldTickBlocksAt(J)Z", at = @At("HEAD"), cancellable = true)
    private void cromlech$stopBlocks(long chunk, CallbackInfoReturnable<Boolean> info) {
        if (Frozen.holds((ServerLevel) (Object) this, chunk))
            info.setReturnValue(false);
    }

    /** What grows, melts or burns by chance. */
    @Inject(method = "tickChunk", at = @At("HEAD"), cancellable = true)
    private void cromlech$stopChance(LevelChunk chunk, int speed, CallbackInfo info) {
        if (Frozen.holds((ServerLevel) (Object) this, chunk.getPos().pack()))
            info.cancel();
    }

    /** Items, carts and creatures. */
    @Inject(method = "tickNonPassenger", at = @At("HEAD"), cancellable = true)
    private void cromlech$stopEntities(Entity entity, CallbackInfo info) {
        if (!(entity instanceof Player) && Frozen.holds((ServerLevel) (Object) this, entity.chunkPosition().pack())) {
            info.cancel();
            // Whoever sits in one of them can still get out
            List<Entity> riding = new ArrayList<>();
            entity.getIndirectPassengers().forEach(riding::add);
            for (Entity one : riding)
                if (one instanceof Player && one.getVehicle() != null)
                    this.tickPassenger(one.getVehicle(), one);
        }
    }

    @Shadow
    private void tickPassenger(Entity vehicle, Entity entity) {
        throw new AssertionError();
    }
}
