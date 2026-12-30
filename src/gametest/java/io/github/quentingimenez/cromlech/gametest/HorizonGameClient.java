/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;

/** Horizon, the game of most players, driven from outside: it cannot load our tests. */
final class HorizonGameClient implements GameClient, AutoCloseable {
    private static final int SECONDS_TO_ANSWER = 60;

    private final MinecraftServer server;
    private final String name;
    private final Path program;
    private final Path folder;
    private final Path socket;
    private final Process game;
    private int pictures;

    HorizonGameClient(MinecraftServer server, Path program, Path folder, String name) throws IOException {
        this.server = server;
        this.name = name;
        this.program = program;
        this.folder = Files.createDirectories(folder.toAbsolutePath());
        // The path of a socket is short
        this.socket = Files.createTempDirectory("cromlech").resolve("horizon.sock");
        Files.createDirectories(folder.resolve("screenshots"));
        Files.write(folder.resolve("options.txt"), List.of("lang:fr_fr", "guiScale:3", "enableVsync:false",
                "pauseOnLostFocus:false", "onboardAccessibility:false", "tutorialStep:none", "narrator:0"));
        ProcessBuilder builder = new ProcessBuilder(program.resolve("horizon-client").toString(), "--resources",
                program.resolve("resources").toString(), "--game-dir", this.folder.toString(), "--home",
                this.folder.toString(), "--offscreen", "--control", "--control-socket", socket.toString(), "--width",
                "1280", "--height", "720", "--name", name, "--server", "127.0.0.1:" + server.getPort())
                .directory(folder.toFile()).redirectErrorStream(true)
                .redirectOutput(folder.resolve("game.log").toFile());
        builder.environment().put("HORIZON_NO_AUDIO", "1");
        this.game = builder.start();
    }

    /** Sends a command and gives the answer. */
    JsonObject ask(Object... command) {
        List<String> line = new ArrayList<>(
                List.of(program.resolve("horizon-ctl").toString(), "--socket", socket.toString()));
        for (Object word : command)
            line.add(word.toString());
        try {
            File answer = folder.resolve("answer.json").toFile();
            Process process = new ProcessBuilder(line).redirectErrorStream(true).redirectOutput(answer).start();
            if (!process.waitFor(SECONDS_TO_ANSWER, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new AssertionError("Horizon does not answer to " + List.of(command));
            }
            String text = Files.readString(answer.toPath());
            if (process.exitValue() != 0)
                throw new AssertionError("Horizon refuses " + List.of(command) + ": " + text);
            return JsonParser.parseString(text).getAsJsonObject();
        } catch (IOException | InterruptedException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /** Waits until it accepts commands. */
    void waitForGame() {
        for (int i = 0; i < SECONDS_TO_ANSWER * 10 && game.isAlive() && !Files.exists(socket); i++)
            pause(100);
        if (!Files.exists(socket))
            throw new AssertionError("Horizon did not start, see " + folder.resolve("game.log"));
    }

    /** Leaves the server, and joins it again once it knows. */
    void reconnect() {
        ask("disconnect");
        for (int i = 0; i < SECONDS_TO_ANSWER * 10 && this.askServer(this::player) != null; i++)
            pause(100);
        ask("connect", "127.0.0.1:" + server.getPort());
    }

    static void pause(long milliseconds) {
        try {
            Thread.sleep(milliseconds);
        } catch (InterruptedException exception) {
            throw new IllegalStateException(exception);
        }
    }

    @Override
    public <T> T askServer(Function<MinecraftServer, T> question) {
        return server.submit(() -> question.apply(server)).join();
    }

    @Override
    public String name() {
        return name;
    }

    @Override
    public String sees(BlockPos pos) {
        return ask("block", pos.getX(), pos.getY(), pos.getZ()).toString();
    }

    @Override
    public void waitTicks(int ticks) {
        ask("wait", ticks);
    }

    @Override
    public Path savePicture(String name) {
        Path picture = folder.resolve("screenshots").resolve("%04d_%s.png".formatted(pictures++, name));
        ask("screenshot", picture);
        return picture;
    }

    @Override
    public void use() {
        ask("mouse", "right", "click");
    }

    @Override
    public void attack(int ticks) {
        ask("mouse", "left", "down");
        ask("wait", ticks);
        ask("mouse", "left", "up");
    }

    @Override
    public void turnWheel(boolean isUp) {
        ask("scroll-at", 200, 100, isUp ? 1 : -1);
    }

    @Override
    public void sneak(boolean isDown) {
        ask("key", "shift", isDown ? "down" : "up");
    }

    @Override
    public int countWands() {
        return ask("inventory").get("hotbar").toString().split("cromlech_wand", -1).length - 1;
    }

    @Override
    public void swapHands() {
        ask("key", "f", "tap");
    }

    @Override
    public void close() throws IOException {
        game.destroy();
        Files.deleteIfExists(socket);
        Files.delete(socket.getParent());
    }
}
