/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech;

import io.github.quentingimenez.cromlech.command.CromlechCommand;
import io.github.quentingimenez.cromlech.operation.Workshop;
import io.github.quentingimenez.cromlech.preview.Previews;
import io.github.quentingimenez.cromlech.tool.Carrying;
import io.github.quentingimenez.cromlech.tool.Stillness;
import io.github.quentingimenez.cromlech.tool.Wand;
import io.github.quentingimenez.cromlech.world.Mark;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Cromlech implements ModInitializer {
    public static final String MOD_ID = "cromlech";
    private static final int TICKS_PER_SECOND = 20;
    public static final Logger LOGGER = LoggerFactory.getLogger("Cromlech");

    @Override
    public void onInitialize() {
        Limits.initialize();
        Wand.initialize();
        Stillness.initialize();
        Mark.initialize();
        CommandRegistrationCallback.EVENT
                .register((dispatcher, registryAccess, environment) -> CromlechCommand.register(dispatcher));
        ServerPlayerEvents.JOIN.register(player -> Workshop.of(player.level().getServer()).arrive(player));
        ServerPlayConnectionEvents.DISCONNECT.register((connection, server) -> {
            Workshop.of(server).leave(connection.player);
            Wand.forget(connection.player);
        });
        ServerPlayerEvents.AFTER_RESPAWN
                .register((old, player, isAlive) -> Workshop.of(player.level().getServer()).arrive(player));
        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL
                .register((player, from, to) -> Workshop.of(to.getServer()).arrive(player));
        // Before the game saves everything a last time: afterwards nothing can be read any more
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> Workshop.of(server).works().close());
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            server.getPlayerList().getPlayers().forEach(Carrying::tick);
            Workshop.of(server).works().tick();
            Workshop.of(server).tickStudies();
            Previews.tick(server);
            if (server.getTickCount() % TICKS_PER_SECOND == 0)
                Workshop.of(server).tick();
        });
    }

    public static Identifier id(String name) {
        return Identifier.fromNamespaceAndPath(MOD_ID, name);
    }
}
