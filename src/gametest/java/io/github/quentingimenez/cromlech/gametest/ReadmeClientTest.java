/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.gametest;

import io.github.quentingimenez.cromlech.operation.Actor;
import io.github.quentingimenez.cromlech.operation.Edit;
import io.github.quentingimenez.cromlech.operation.Refusal;
import io.github.quentingimenez.cromlech.operation.Workshop;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.apache.commons.io.FileUtils;

/**
 * Takes the pictures of the README and the icon with the game of Mojang, always in the same places of the same world:
 * The Spruce City, by DeathDonkey1. Played by ./gradlew pictures, which puts them where they are shown.
 */
final class ReadmeClientTest {
    private static final double EYES = 1.62;
    private static final int FIELD_OF_VIEW = 60;
    private static final int WIDTH = 1600;
    private static final int HEIGHT = 900;
    private static final int GUI_SCALE = 3;
    /**
     * The game draws at each tick: without a graphics card, a small window is much faster until the picture is taken.
     */
    private static final int WAITING = 5;
    private static final int TICKS_TO_LOAD = 1200;

    private final ClientGameTestContext context;
    private JavaGameClient player;
    private TestServerConnection connection;

    ReadmeClientTest(ClientGameTestContext context) {
        this.context = context;
    }

    void play() {
        context.runOnClient(client -> {
            client.options.renderDistance().set(16);
            client.options.gamma().set(1.0);
        });
        context.getInput().resizeWindow(WIDTH / WAITING, HEIGHT / WAITING);
        try (TestSingleplayerContext world = this.copyOfDemo().open()) {
            player = new JavaGameClient(context, world);
            connection = world.getConnection();
            for (String command : List.of("gamerule advance_time false", "gamerule advance_weather false",
                    "gamerule spawn_mobs false", "gamerule random_tick_speed 0", "gamerule send_command_feedback false",
                    "weather clear", "time set 2500", "gamemode spectator @a"))
                player.command(command);
            context.runOnClient(client -> client.gui.hud.toggle());
            this.photographIcon();
            this.photographShip();
            this.photographDistrict();
        }
    }

    /** The world changes while it is photographed. */
    private TestWorldSave copyOfDemo() {
        Path demo = Path.of(System.getProperty("cromlech.demo"));
        if (!Files.exists(demo.resolve("level.dat")))
            throw new IllegalStateException("Not the folder of a world: " + demo);
        TestWorldSave save;
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            save = world.getWorldSave();
        }
        try {
            FileUtils.deleteDirectory(save.getSaveDirectory().toFile());
            FileUtils.copyDirectory(demo.toFile(), save.getSaveDirectory().toFile());
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return save;
    }

    // --- What every picture needs

    /** Looks at a place from that far, in a direction given as the game does. */
    private void look(double x, double y, double z, double yaw, double pitch, double distance) {
        double away = distance * Math.cos(Math.toRadians(pitch));
        player.command(String.format(Locale.ROOT, "tp @a %.2f %.2f %.2f %.1f %.1f",
                x + Math.sin(Math.toRadians(yaw)) * away, y + Math.sin(Math.toRadians(pitch)) * distance - EYES,
                z - Math.cos(Math.toRadians(yaw)) * away, yaw, pitch));
        context.waitTicks(10);
        context.waitFor(ReadmeClientTest::hasEverythingInSight, TICKS_TO_LOAD);
    }

    /** The wait of Fabric wants a square of chunks, whose corners a server never sends when it shows that far. */
    private static boolean hasEverythingInSight(Minecraft client) {
        ChunkPos middle = client.player.chunkPosition();
        int distance = client.options.getEffectiveRenderDistance();
        for (int x = middle.x() - distance; x <= middle.x() + distance; x++)
            for (int z = middle.z() - distance; z <= middle.z() + distance; z++)
                if (ChunkTrackingView.isInViewDistance(middle.x(), middle.z(), distance, x, z)
                        && client.level.getChunk(x, z, ChunkStatus.FULL, false) == null)
                    return false;
        return true;
    }

    private void picture(String name) {
        context.waitTicks(10);
        connection.waitForChunksRender(false);
        context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix().withSize(WIDTH, HEIGHT));
    }

    /** With a window of the game open, which is laid out for the size of the screen. */
    private void inLargeWindow(Runnable action) {
        context.getInput().resizeWindow(WIDTH, HEIGHT);
        context.runOnClient(client -> client.options.guiScale().set(GUI_SCALE));
        context.waitTicks(2);
        action.run();
        context.getInput().resizeWindow(WIDTH / WAITING, HEIGHT / WAITING);
    }

    private void zoom(int fieldOfView) {
        context.runOnClient(client -> client.options.fov().set(fieldOfView));
    }

    private void type(String... commands) {
        for (String command : commands)
            player.type("cromlech " + command);
        // A large preview comes little by little
        context.waitTicks(30);
    }

    /** The labels of the game itself come from the client, those of the mod from the server. */
    private void speak(String language) {
        context.runOnClient(client -> {
            client.options.languageCode = language;
            client.getLanguageManager().setSelected(language);
            client.getLanguageManager().onResourceManagerReload(client.getResourceManager());
            client.options.broadcastOptions();
        });
        context.waitTicks(10);
    }

    /** These blocks stay where they are. */
    private void leaveOut(BlockPos from, BlockPos to) {
        player.onServer(server -> {
            Workshop workshop = Workshop.of(server);
            Actor actor = Actor.of(player.player(server));
            try {
                for (BlockPos pos : BlockPos.betweenClosed(from, to))
                    if (!server.overworld().getBlockState(pos).isAir()
                            && server.overworld().getBlockState(pos).getFluidState().isEmpty())
                        workshop.edit(actor, workshop.current(actor).name(), Edit.chooseBlock(pos.immutable(), false));
            } catch (Refusal refusal) {
                throw new AssertionError(refusal);
            }
        });
    }

    // --- The pictures

    /** Three stones on a bit of grass in the sky, with the outline of the mod: it is the preview of a copy. */
    private void photographIcon() {
        BlockPos stones = new BlockPos(1700, 240, 1300);
        BlockPos shown = stones.offset(0, 0, 60);
        this.look(shown.getX() + 0.5, shown.getY() + 2.2, shown.getZ() + 0.5, 152, 20, 24);
        // The grass of the pines is dark
        player.command("fillbiome " + at(shown.offset(-8, -8, -8)) + " " + at(shown.offset(8, 8, 8)) + " jungle");
        this.fill(shown.offset(-4, -1, -3), shown.offset(4, -1, 3), "grass_block");
        this.fill(shown.offset(-5, -1, -1), shown.offset(5, -1, 1), "grass_block");
        this.fill(shown.offset(-3, -2, -2), shown.offset(3, -2, 2), "dirt");
        this.fill(shown.offset(-2, -3, -1), shown.offset(2, -3, 1), "stone");
        this.fill(stones.offset(-3, 0, -1), stones.offset(-2, 3, 0), "stone");
        this.fill(stones.offset(2, 0, -1), stones.offset(3, 3, 0), "stone");
        this.fill(stones.offset(-4, 4, -1), stones.offset(4, 5, 0), "stone");
        for (BlockPos mossy : List.of(stones.offset(-3, 0, 0), stones.offset(-2, 1, 0), stones.offset(3, 0, 0),
                stones.offset(2, 2, 0), stones.offset(-1, 4, 0), stones.offset(4, 5, 0), stones.offset(-3, 5, 0)))
            this.fill(mossy, mossy, "mossy_cobblestone");
        for (BlockPos rough : List.of(stones.offset(-3, 2, 0), stones.offset(3, 3, 0), stones.offset(1, 5, 0),
                stones.offset(2, 1, 0), stones.offset(-4, 4, 0)))
            this.fill(rough, rough, "andesite");
        this.type("new icon", "point " + at(stones.offset(-4, 0, -1)), "point " + at(stones.offset(4, 5, 0)),
                "copy 0 0 60", "after");
        this.zoom(30);
        this.picture("icon");
        this.zoom(FIELD_OF_VIEW);
    }

    private static String at(BlockPos pos) {
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    private void fill(BlockPos from, BlockPos to, String block) {
        player.command("fill " + at(from) + " " + at(to) + " " + block);
    }

    /** A ship leaves the quay. */
    private void photographShip() {
        this.look(1475, 67, 1275, 146, 13, 37);
        this.type("new ship", "box", "point 1456 61 1266", "point 1472 61 1286", "height 61 76",
                "ignore minecraft:water", "ground heal");
        this.leaveOut(new BlockPos(1456, 61, 1273), new BlockPos(1460, 64, 1278));
        this.picture("ship_selection");
        this.type("rotate 90", "move 21 0 -3", "after");
        this.picture("ship_after");
        this.type("changes");
        this.picture("ship_changes");
        this.type("after");
        this.inLargeWindow(() -> {
            this.photographWindow("fr_fr", "report", "fr__report");
            this.photographWindow("en_us", "report", "report");
            player.press(0, "Apply");
        });
        context.waitTicks(20);
        this.type("hide");
        this.picture("ship_applied");
        this.inLargeWindow(this::photographWand);
    }

    private void photographWindow(String language, String command, String name) {
        this.speak(language);
        player.type("cromlech " + command);
        context.waitTicks(5);
        this.picture(name);
        if (!language.equals("en_us"))
            context.setScreen(() -> null);
    }

    /** What the wand says about itself, in the inventory. */
    private void photographWand() {
        // Above the sea, without falling into it
        player.command("attribute @p gravity base set 0");
        player.command("gamemode survival @a");
        for (String language : List.of("fr_fr", "en_us")) {
            this.speak(language);
            // The server writes on it in the language of whoever receives it
            player.command("clear @a");
            player.type("cromlech wand");
            context.waitTicks(5);
            player.toggleInventory();
            context.waitTicks(2);
            // The first slot of the hotbar
            context.getInput().setCursorPos(WIDTH / 2.0 - 72 * GUI_SCALE, HEIGHT / 2.0 + 67 * GUI_SCALE);
            context.waitTicks(2);
            this.picture(language.equals("en_us") ? "wand" : "fr__wand");
            player.toggleInventory();
        }
        player.command("gamemode spectator @a");
    }

    /** The walls and the houses behind them, copied on the sea. */
    private void photographDistrict() {
        this.look(1492, 76, 1228, 118, 19, 92);
        this.type("new district", "box", "point 1396 62 1196", "point 1462 62 1240", "height 62 98",
                "ignore minecraft:water", "copy 75 0 0", "after");
        context.waitTicks(200);
        this.picture("district");
    }
}
