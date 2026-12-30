/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.gametest;

import io.github.quentingimenez.cromlech.tool.Wand;
import java.nio.file.Path;
import java.util.function.Function;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Inventory;

/** The game of Mojang, with the tests of Fabric. */
record JavaGameClient(ClientGameTestContext context, TestSingleplayerContext world, String name) implements GameClient {
    JavaGameClient(ClientGameTestContext context, TestSingleplayerContext world) {
        this(context, world, context.computeOnClient(client -> client.player.getPlainTextName()));
    }

    @Override
    public <T> T askServer(Function<MinecraftServer, T> question) {
        return world.getServer().computeOnServer(question::apply);
    }

    @Override
    public void waitTicks(int ticks) {
        context.waitTicks(ticks);
    }

    @Override
    public String sees(BlockPos pos) {
        return context.computeOnClient(client -> client.level.getBlockState(pos).toString());
    }

    @Override
    public Path savePicture(String name) {
        return context.takeScreenshot(name);
    }

    @Override
    public void use() {
        context.getInput().pressKey(options -> options.keyUse);
    }

    @Override
    public void attack(int ticks) {
        context.getInput().holdKeyFor(options -> options.keyAttack, ticks);
    }

    @Override
    public void turnWheel(boolean isUp) {
        context.getInput().scroll(isUp ? 1 : -1);
    }

    @Override
    public void sneak(boolean isDown) {
        if (isDown)
            context.getInput().holdKey(options -> options.keyShift);
        else
            context.getInput().releaseKey(options -> options.keyShift);
    }

    @Override
    public int countWands() {
        return context.computeOnClient(client -> {
            int count = 0;
            for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
                if (Wand.isWand(client.player.getInventory().getItem(slot)))
                    count++;
            }
            return count;
        });
    }

    @Override
    public void swapHands() {
        context.getInput().pressKey(options -> options.keySwapOffhand);
    }
}
