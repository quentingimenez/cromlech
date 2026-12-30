/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/** Plays the scenarios with the game of Mojang: ./gradlew runClientGameTest */
public class JavaClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        context.getInput().resizeWindow(1280, 720);
        Scenario.PREVIEW.play(() -> {
            try (TestSingleplayerContext world = context.worldBuilder()
                    .adjustSettings(settings -> settings.setAllowCommands(true)).create()) {
                new PreviewScenario(new JavaGameClient(context, world), null).play();
            }
        });
    }
}
