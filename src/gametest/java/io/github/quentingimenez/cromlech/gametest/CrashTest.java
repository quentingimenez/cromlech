/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.gametest;

import com.mojang.authlib.GameProfile;
import io.github.quentingimenez.cromlech.Cromlech;
import io.github.quentingimenez.cromlech.apply.Entry;
import io.github.quentingimenez.cromlech.apply.Order;
import io.github.quentingimenez.cromlech.apply.Works;
import io.github.quentingimenez.cromlech.operation.Actor;
import io.github.quentingimenez.cromlech.operation.Edit;
import io.github.quentingimenez.cromlech.operation.Refusal;
import io.github.quentingimenez.cromlech.operation.Workshop;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;

/**
 * Applies a change, undoes another one, and kills the server right after or a little later. The next start checks that
 * nothing is lost and nothing is there twice: ./gradlew runCrash
 */
public class CrashTest implements ModInitializer {
    /** The world is saved about one second after a change: before, during and after it. */
    private static final List<Integer> DELAYS = List.of(0, 15, 40, 80, 150, 300, 600, 1300);
    private static final Path ROUND = Path.of("round.txt");
    private static final Path PASSED = Path.of("passed.txt");
    private static final int TICKS_TO_FINISH = 100;
    /** From one region file to another one. */
    private static final int X = 505;
    private static final BlockPos BY = new BlockPos(12, 0, 0);

    private int ticks = 0;

    @Override
    public void onInitialize() {
        if (!Boolean.getBoolean("cromlech.crash"))
            return;
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            for (int round = 0; round <= DELAYS.size(); round++)
                for (int x = X - 16; x <= X + 32; x += 16)
                    server.overworld().setChunkForced(x >> 4, z(round) >> 4, true);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (++ticks != TICKS_TO_FINISH)
                return;
            try {
                int round = Files.exists(ROUND) ? Integer.parseInt(Files.readString(ROUND)) : 0;
                if (round > 0)
                    check(server, round - 1);
                if (round == DELAYS.size()) {
                    Files.writeString(PASSED, "crash\n");
                    Runtime.getRuntime().halt(0);
                }
                Files.writeString(ROUND, Integer.toString(round + 1));
                play(server, round);
            } catch (IOException | Refusal | AssertionError failure) {
                Cromlech.LOGGER.error("Crash: failed", failure);
                Runtime.getRuntime().halt(1);
            }
        });
    }

    private static int z(int round) {
        return 32 * round + 4;
    }

    /** One is applied, the other one is applied then undone. */
    private static BlockPos place(int round, boolean isUndone) {
        return new BlockPos(X, -60, z(round) + (isUndone ? 6 : 0));
    }

    private static void play(MinecraftServer server, int round) throws Refusal {
        FakePlayer player = player(server, "Undone" + round);
        FakePlayer other = player(server, "Applied" + round);
        build(server.overworld(), place(round, false));
        build(server.overworld(), place(round, true));
        choose(server, player, place(round, true));
        apply(server, player);
        choose(server, other, place(round, false));
        server.saveEverything(true, true, true);

        // The disk does not know these: 63 diamonds and not 64, and a frame which is empty
        take(server.overworld(), place(round, false));
        take(server.overworld(), place(round, true).offset(BY));
        frames(server.overworld(), place(round, true).offset(BY)).forEach(frame -> frame.setItem(ItemStack.EMPTY));
        apply(server, other);
        Works.Answer undone = Workshop.of(server).works().request(player, Order.Kind.UNDO, Workshop.of(server).works()
                .history().all().stream().mapToInt(entry -> entry.number()).max().orElseThrow() - 1);
        if (undone.outcome() != Works.Outcome.DONE)
            throw new AssertionError("Not undone: " + undone);
        int delay = DELAYS.get(round);
        if (delay == 0)
            Runtime.getRuntime().halt(1);
        Thread.ofPlatform().start(() -> {
            HorizonGameClient.pause(delay);
            Runtime.getRuntime().halt(1);
        });
    }

    private static FakePlayer player(MinecraftServer server, String name) {
        FakePlayer player = FakePlayer.get(server.overworld(), new GameProfile(UUID.randomUUID(), name));
        server.getPlayerList().op(player.nameAndId());
        return player;
    }

    private static void build(ServerLevel level, BlockPos pos) {
        level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos.above(), Blocks.CHEST.defaultBlockState());
        ((ChestBlockEntity) level.getBlockEntity(pos.above())).setItem(0, new ItemStack(Items.DIAMOND, 64));
        ItemFrame frame = new ItemFrame(level, pos.north(), Direction.NORTH);
        frame.setItem(new ItemStack(Items.EMERALD), false);
        level.addFreshEntity(frame);
    }

    private static void take(ServerLevel level, BlockPos pos) {
        ((ChestBlockEntity) level.getBlockEntity(pos.above())).removeItem(0, 1);
    }

    private static void choose(MinecraftServer server, FakePlayer player, BlockPos pos) throws Refusal {
        Workshop workshop = Workshop.of(server);
        Actor actor = Actor.of(player);
        String name = workshop.create(actor, null, server.overworld().dimension()).name();
        workshop.edit(actor, name, Edit.addPoint(pos, server.overworld().dimension()));
        workshop.edit(actor, name, Edit.addPoint(pos.above(), server.overworld().dimension()));
        workshop.edit(actor, name, Edit.move(BY, false));
    }

    private static void apply(MinecraftServer server, FakePlayer player) throws Refusal {
        Works.Answer done = Workshop.of(server).works().request(player, Order.Kind.APPLY, null);
        if (done.outcome() != Works.Outcome.DONE)
            throw new AssertionError("Not applied: " + done);
    }

    private static void check(MinecraftServer server, int round) {
        List<String> found = new ArrayList<>();
        for (boolean isUndone : new boolean[]{false, true}) {
            BlockPos full = isUndone ? place(round, true) : place(round, false).offset(BY);
            BlockPos empty = isUndone ? place(round, true).offset(BY) : place(round, false);
            found.add(describe(server.overworld(), full) + describe(server.overworld(), empty));
        }
        String wanted = "stone, 63 diamonds, frames: [%s]; air, 0 diamonds, frames: []; ";
        Cromlech.LOGGER.info("Crash after {} ms: {}", DELAYS.get(round), found);
        if (!found.equals(List.of(wanted.formatted("Emerald"), wanted.formatted("Air"))))
            throw new AssertionError("After " + DELAYS.get(round) + " ms: " + found);
        Workshop workshop = Workshop.of(server);
        for (Entry entry : workshop.works().history().all())
            if (!(entry.isUndone() ? entry.before() : entry.after())
                    .equals(workshop.store().get(entry.before().name())))
                throw new AssertionError("The project did not follow: " + entry);
        for (Path file : files(server))
            if (file.toString().endsWith(".open.nbt"))
                throw new AssertionError("Still open: " + file);
    }

    private static List<Path> files(MinecraftServer server) {
        try (var files = Files.list(server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                .resolve("cromlech").resolve("history"))) {
            return files.toList();
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static String describe(ServerLevel level, BlockPos pos) {
        int diamonds = level.getBlockEntity(pos.above()) instanceof ChestBlockEntity chest
                ? chest.getItem(0).getCount()
                : 0;
        List<String> frames = frames(level, pos).stream().map(frame -> frame.getItem().getHoverName().getString())
                .toList();
        return "%s, %s diamonds, frames: %s; ".formatted(level.getBlockState(pos).is(Blocks.STONE) ? "stone" : "air",
                diamonds, frames);
    }

    private static List<ItemFrame> frames(ServerLevel level, BlockPos pos) {
        return level.getEntitiesOfClass(ItemFrame.class, new AABB(pos.north()).inflate(0.5));
    }
}
