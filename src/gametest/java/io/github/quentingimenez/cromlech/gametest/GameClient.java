/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.gametest;

import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * A game played by a scenario, with one player in it. The scenarios are the same for the game of Mojang and for
 * Horizon, the one of most players.
 */
interface GameClient {
    <T> T askServer(Function<MinecraftServer, T> question);

    default void onServer(Consumer<MinecraftServer> action) {
        this.askServer(server -> {
            action.accept(server);
            return null;
        });
    }

    /** The name of the player in this game. */
    String name();

    default ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayerByName(this.name());
    }

    /** A command of the server. */
    default void command(String command) {
        this.onServer(
                server -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command));
    }

    /** A command of the player. */
    default void type(String command) {
        this.onServer(server -> server.getCommands()
                .performPrefixedCommand(this.player(server).createCommandSourceStack(), command));
    }

    void waitTicks(int ticks);

    /** The block this game shows there, whatever the server knows. */
    String sees(BlockPos pos);

    Path savePicture(String name);

    /** The button to use a block. */
    void use();

    /** The button to attack, held that long. */
    void attack(int ticks);

    /** Turns the wheel by one step, away from the player when it is up. */
    void turnWheel(boolean isUp);

    void sneak(boolean isDown);

    /** How many wands this game shows in the hotbar. */
    int countWands();

    /** Clicks a button of the window which is open. */
    void press(int index, String label);

    boolean hasWindow();

    /** The key to swap hands. */
    void swapHands();

    /** The key of the inventory, which opens and closes it. */
    void toggleInventory();

    /** Clicks in a window, that far from the middle of the screen in pixels of the menus. */
    void clickFromMiddle(double x, double y);
}
