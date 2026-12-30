/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.gametest;

import java.nio.file.Path;
import java.util.function.Function;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;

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
    public void swapHands() {
        context.getInput().pressKey(options -> options.keySwapOffhand);
    }
}
