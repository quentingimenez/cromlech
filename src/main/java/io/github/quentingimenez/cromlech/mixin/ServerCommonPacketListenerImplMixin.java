/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.github.quentingimenez.cromlech.preview.Previews;
import io.netty.channel.ChannelFutureListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;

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
}
