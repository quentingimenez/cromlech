/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.gametest;

import io.github.quentingimenez.cromlech.Cromlech;
import java.nio.file.Path;
import java.util.List;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.MinecraftServer;

/** Plays the scenarios with two games of Horizon on this server, then stops it: ./gradlew runHorizon */
public class HorizonTest implements ModInitializer {
    private static final String PROGRAM = System.getProperty("cromlech.horizon");
    private static final int SECONDS_TO_JOIN = 60;

    @Override
    public void onInitialize() {
        if (PROGRAM != null)
            ServerLifecycleEvents.SERVER_STARTED.register(
                    server -> Thread.ofPlatform().name("Horizon test").start(() -> System.exit(play(server))));
    }

    private static int play(MinecraftServer server) {
        Path program = Path.of(PROGRAM);
        try (HorizonGameClient owner = new HorizonGameClient(server, program, Path.of("owner"), "Owner");
                HorizonGameClient guest = new HorizonGameClient(server, program, Path.of("guest"), "Guest")) {
            for (HorizonGameClient client : List.of(owner, guest)) {
                client.waitForGame();
                waitForPlayer(client);
            }
            owner.command("op " + owner.name());
            Scenario.PREVIEW.play(() -> {
                PreviewScenario scenario = new PreviewScenario(owner, guest);
                scenario.play();
                scenario.applyAndUndo();
                scenario.turnAndMend();
                scenario.prepareToLeave();
                owner.reconnect();
                waitForPlayer(owner);
                scenario.comeBack();
            });
            Cromlech.LOGGER.info("Horizon: every scenario passed");
            return 0;
        } catch (Throwable failure) {
            Cromlech.LOGGER.error("Horizon: a scenario failed", failure);
            return 1;
        }
    }

    private static void waitForPlayer(HorizonGameClient client) {
        for (int i = 0; i < SECONDS_TO_JOIN * 10; i++) {
            if (client.askServer(client::player) != null) {
                client.ask("wait-for", "loaded");
                return;
            }
            HorizonGameClient.pause(100);
        }
        throw new AssertionError("Horizon did not join: " + client.ask("screen"));
    }
}
