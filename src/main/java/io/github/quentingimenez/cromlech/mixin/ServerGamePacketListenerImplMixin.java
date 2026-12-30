/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.quentingimenez.cromlech.preview.Previews;
import io.github.quentingimenez.cromlech.tool.Wand;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
    @Shadow
    public ServerPlayer player;

    @Inject(method = "handlePlayerAction", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;resetLastActionTime()V"), cancellable = true)
    private void cromlech$swapPreview(ServerboundPlayerActionPacket packet, CallbackInfo info) {
        if (packet.getAction() == ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND && Wand.onSwap(player))
            info.cancel();
    }

    /** Somebody who flies through a preview goes where they see nothing: the real walls would send them back. */
    @ModifyReturnValue(method = "isEntityCollidingWithAnythingNew", at = @At("RETURN"))
    private boolean cromlech$flyThroughHiddenBlocks(boolean isColliding) {
        return isColliding && !Previews.isCovered(player);
    }
}
