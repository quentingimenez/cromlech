/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;

/** Plays the scenarios with the game of Mojang: ./gradlew runClientGameTest */
public class JavaClientTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        context.getInput().resizeWindow(1280, 720);
        Scenario.PREVIEW.play(() -> {
            TestWorldSave save;
            try (TestSingleplayerContext world = context.worldBuilder()
                    .adjustSettings(settings -> settings.setAllowCommands(true)).create()) {
                PreviewScenario scenario = new PreviewScenario(new JavaGameClient(context, world), null);
                scenario.play();
                scenario.applyAndUndo();
                scenario.turnAndMend();
                scenario.prepareToLeave();
                save = world.getWorldSave();
            }
            // The server stopped too
            try (TestSingleplayerContext world = save.open()) {
                new PreviewScenario(new JavaGameClient(context, world), null).comeBack();
            }
        });
        Scenario.README.play(() -> new ReadmeClientTest(context).play());
    }
}
