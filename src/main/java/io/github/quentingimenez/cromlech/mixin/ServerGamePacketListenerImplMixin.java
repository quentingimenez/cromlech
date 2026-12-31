/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import io.github.quentingimenez.cromlech.preview.Previews;
import io.github.quentingimenez.cromlech.tool.Carrying;
import io.github.quentingimenez.cromlech.tool.Wand;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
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

    @Shadow
    public abstract void ackBlockChangesUpTo(int sequence);

    @Inject(method = "handlePlayerAction", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;resetLastActionTime()V"), cancellable = true)
    private void cromlech$actWithTheWand(ServerboundPlayerActionPacket packet, CallbackInfo info) {
        if (packet.getAction() == ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND && Wand.onSwap(player))
            info.cancel();
        if (packet.getAction() == ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK
                && Wand.onBroken(player, packet.getPos())) {
            // Without it, the game of the player keeps the hole
            this.ackBlockChangesUpTo(packet.getSequence());
            info.cancel();
        }
    }

    @Inject(method = "handlePunch", at = @At("TAIL"))
    private void cromlech$punchWithTheWand(ServerboundPunchPacket packet, CallbackInfo info) {
        Wand.onPunch(player);
    }

    @Inject(method = "handleSetCarriedItem", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;getInventory()Lnet/minecraft/world/entity/player/Inventory;", ordinal = 0), cancellable = true)
    private void cromlech$pushWithTheWheel(ServerboundSetCarriedItemPacket packet, CallbackInfo info) {
        if (Carrying.onSlot(player, packet.getSlot())) {
            player.resetLastActionTime();
            info.cancel();
        }
    }

    @Inject(method = "handleSetCreativeModeSlot", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;hasInfiniteMaterials()Z"), cancellable = true)
    private void cromlech$keepTheRealItems(ServerboundSetCreativeModeSlotPacket packet, CallbackInfo info) {
        if (Carrying.onCreativeSlot(player))
            info.cancel();
    }

    /** Somebody who flies through a preview goes where they see nothing: the real walls would send them back. */
    @ModifyReturnValue(method = "isEntityCollidingWithAnythingNew", at = @At("RETURN"))
    private boolean cromlech$flyThroughHiddenBlocks(boolean isColliding) {
        return isColliding && !Previews.isCovered(player);
    }

    /** In survival mode, being stopped by a wall is checked apart. */
    @ModifyExpressionValue(method = "handlePlayerPositionChange", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;isInPostImpulseGraceTime()Z"))
    private boolean cromlech$moveThroughHiddenBlocks(boolean isAllowed) {
        return isAllowed || Previews.isCovered(player);
    }
}
