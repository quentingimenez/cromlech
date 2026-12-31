/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.tool;

import io.github.quentingimenez.cromlech.preview.Previews;
import io.github.quentingimenez.cromlech.world.Frozen;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;

/** Nobody touches anything where a large change is under way. */
public final class Stillness {
    private Stillness() {
    }

    public static void initialize() {
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> protect(player, hit.getBlockPos()));
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> protect(player, entity.blockPosition()));
        AttackEntityCallback.EVENT
                .register((player, level, hand, entity, hit) -> protect(player, entity.blockPosition()));
        AttackBlockCallback.EVENT.register((player, level, hand, pos, side) -> {
            InteractionResult result = protect(player, pos);
            if (result == InteractionResult.FAIL && player instanceof ServerPlayer hitting)
                Previews.refuseToBreak(hitting, pos);
            return result;
        });
    }

    /** Whether a player may not touch this block now, which they are told. */
    public static boolean protects(Player touching, BlockPos pos) {
        return protect(touching, pos) == InteractionResult.FAIL;
    }

    private static InteractionResult protect(Player touching, BlockPos pos) {
        if (!(touching instanceof ServerPlayer player) || !Frozen.refuses(player.level(), pos))
            return InteractionResult.PASS;
        player.sendOverlayMessage(Component.translatable("cromlech.work.still").withStyle(ChatFormatting.GOLD));
        // The game of the player already used the item
        player.inventoryMenu.sendAllDataToRemote();
        return InteractionResult.FAIL;
    }
}
