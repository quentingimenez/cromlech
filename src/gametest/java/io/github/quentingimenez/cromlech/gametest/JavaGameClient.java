/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.gametest;

import com.mojang.blaze3d.platform.Window;
import io.github.quentingimenez.cromlech.tool.Wand;
import java.nio.file.Path;
import java.util.function.Function;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.dialog.DialogScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Inventory;

/** The game of Mojang, with the tests of Fabric. */
record JavaGameClient(ClientGameTestContext context, TestSingleplayerContext world, String name) implements GameClient {
    /** The buttons of SDL are counted from one. */
    private static final int LEFT_BUTTON = 1;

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
    public void press(int index, String label) {
        double[] middle = context.computeOnClient(client -> {
            AbstractWidget button = find(client.gui.screen(), label);
            if (button == null)
                throw new AssertionError("No button " + label);
            return new double[]{button.getX() + button.getWidth() / 2.0, button.getY() + button.getHeight() / 2.0};
        });
        this.click(middle[0], middle[1]);
    }

    private void click(double x, double y) {
        // The mouse counts in the size of the window, which is not the one of the picture
        double[] place = context.computeOnClient(client -> {
            Window window = client.getWindow();
            return new double[]{x * window.getScreenWidth() / window.getGuiScaledWidth(),
                    y * window.getScreenHeight() / window.getGuiScaledHeight()};
        });
        context.getInput().setCursorPos(place[0], place[1]);
        // The game only knows where the mouse is a little later
        context.waitTicks(5);
        context.getInput().pressMouse(LEFT_BUTTON);
        context.waitTicks(2);
    }

    /** Those of a list are in a part which scrolls. */
    private static AbstractWidget find(ContainerEventHandler parent, String label) {
        for (GuiEventListener child : parent.children()) {
            if (child instanceof AbstractButton button && button.getMessage().getString().equals(label))
                return button;
            AbstractWidget inside = child instanceof ContainerEventHandler container ? find(container, label) : null;
            if (inside != null)
                return inside;
        }
        return null;
    }

    @Override
    public boolean hasWindow() {
        return context.computeOnClient(client -> client.gui.screen() instanceof DialogScreen<?>);
    }

    @Override
    public void swapHands() {
        context.getInput().pressKey(options -> options.keySwapOffhand);
    }

    @Override
    public void toggleInventory() {
        context.getInput().pressKey(options -> options.keyInventory);
    }

    @Override
    public void clickFromMiddle(double x, double y) {
        int[] size = context.computeOnClient(
                client -> new int[]{client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight()});
        this.click(size[0] / 2.0 + x, size[1] / 2.0 + y);
    }
}
