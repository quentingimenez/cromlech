/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.quentingimenez.cromlech.gui.Windows;
import io.github.quentingimenez.cromlech.preview.Previews;
import io.github.quentingimenez.cromlech.tool.Carrying;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketUtils;
import net.minecraft.network.protocol.common.ServerboundCustomClickActionPacket;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerCommonPacketListenerImpl.class)
public class ServerCommonPacketListenerImplMixin {
    @WrapMethod(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;)V")
    private void cromlech$keepThePreview(Packet<?> packet, ChannelFutureListener listener, Operation<Void> original) {
        // The player is not there yet while the connection is made
        if ((Object) this instanceof ServerGamePacketListenerImpl game && game.player != null)
            Previews.filter(game.player, packet, sent -> original.call(sent, sent == packet ? listener : null));
        else
            original.call(packet, listener);
    }

    // In the order of the other packets, which wait for the thread of the server
    @Inject(method = "handlePong", at = @At("HEAD"))
    private void cromlech$readPong(ServerboundPongPacket packet, CallbackInfo info) {
        if (!((Object) this instanceof ServerGamePacketListenerImpl game))
            return;
        PacketUtils.ensureRunningOnSameThread(packet, game, game.player.level());
        Carrying.onPong(game.player, packet.getId());
    }

    // The server is not told which player clicked, only the connection knows
    @Inject(method = "handleCustomClickAction", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;handleCustomClickAction(Lnet/minecraft/resources/Identifier;Ljava/util/Optional;)V"))
    private void cromlech$readChoice(ServerboundCustomClickActionPacket packet, CallbackInfo ci) {
        if ((Object) this instanceof ServerGamePacketListenerImpl game && Windows.ACTION.equals(packet.id()))
            Windows.choose(game.player, packet.payload());
    }
}
