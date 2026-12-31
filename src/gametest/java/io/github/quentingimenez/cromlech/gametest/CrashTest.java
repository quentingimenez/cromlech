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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;

/**
 * Applies a change, undoes another one, and kills the server right after or a little later. Then does the same in the
 * middle of a large change. The next start checks that nothing is lost and nothing is there twice: ./gradlew runCrash,
 * with -Pcrashes=small or
 * large for a part of it.
 */
public class CrashTest implements ModInitializer {
    /** The world is saved about one second after a change: before, during and after it. */
    private static final List<Integer> DELAYS = List.of(0, 15, 40, 80, 150, 300, 600, 1300);
    /** When a large change is cut. */
    private enum Moment {
        READING,
        SAVED,
        HALF_GONE,
        FIRST_BLOCKS,
        A_THIRD,
        HALF_ON_DISK,
        ALMOST_ALL,
        RIGHT_AFTER,
        A_LITTLE_AFTER
    }

    private static final int ROUNDS = DELAYS.size() + Moment.values().length;
    private static final int SIDE = 30;
    private static final BlockPos FAR = new BlockPos(2005, 0, 2005);
    private static final BlockPos LARGE_BY = new BlockPos(SIDE + 5, 0, 0);
    private static final int BLOCKS = SIDE * SIDE * SIDE;
    private static final Path ROUND = Path.of("round.txt");
    private static final Path PASSED = Path.of("passed.txt");
    private static final int TICKS_TO_FINISH = 100;
    private static final int MOST_TICKS_TO_FINISH = 900;
    /** From one region file to another one. */
    private static final int X = 505;
    private static final BlockPos BY = new BlockPos(12, 0, 0);

    private int ticks = 0;
    private boolean isPlayed = false;
    private int ticksAfter = 0;
    private boolean isCut = false;

    @Override
    public void onInitialize() {
        String rounds = System.getProperty("cromlech.crash");
        if (rounds == null)
            return;
        int first = rounds.equals("large") ? DELAYS.size() : 0;
        int last = rounds.equals("small") ? DELAYS.size() : ROUNDS;
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            for (int round = 0; round <= DELAYS.size(); round++)
                for (int x = X - 16; x <= X + 32; x += 16)
                    server.overworld().setChunkForced(x >> 4, z(round) >> 4, true);
            for (Moment moment : Moment.values())
                for (int x = -16; x <= 2 * SIDE + 32; x += 16)
                    for (int z = -16; z <= SIDE + 16; z += 16)
                        server.overworld().setChunkForced(large(moment).getX() + x >> 4, large(moment).getZ() + z >> 4,
                                true);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            try {
                int round = Files.exists(ROUND) ? Integer.parseInt(Files.readString(ROUND)) : first;
                if (isPlayed) {
                    this.cut(server, Moment.values()[round - 1 - DELAYS.size()]);
                    return;
                }
                if (++ticks < TICKS_TO_FINISH || ticks < MOST_TICKS_TO_FINISH && isOpen(server))
                    return;
                if (round == first)
                    Cromlech.LOGGER.info("Crash: {} times", last - first);
                else if (round > DELAYS.size())
                    checkLarge(server, Moment.values()[round - 1 - DELAYS.size()]);
                else
                    check(server, round - 1);
                if (round == last) {
                    Files.writeString(PASSED, "crash\n");
                    Runtime.getRuntime().halt(0);
                }
                Files.writeString(ROUND, Integer.toString(round + 1));
                isPlayed = true;
                if (round < DELAYS.size())
                    play(server, round);
                else
                    playLarge(server, Moment.values()[round - DELAYS.size()]);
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

    // --- A large one

    private static BlockPos large(Moment moment) {
        return FAR.offset(0, 0, moment.ordinal() * (SIDE + 34));
    }

    private static void playLarge(MinecraftServer server, Moment moment) throws Refusal {
        ServerLevel level = server.overworld();
        BlockPos from = large(moment);
        for (BlockPos pos : BlockPos.betweenClosed(from, from.offset(SIDE - 1, SIDE - 1, SIDE - 1)))
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        build(level, from.above(SIDE - 2));
        ServerPlayer player = Viewer.join(level, "Large" + moment.ordinal());
        server.getPlayerList().op(player.nameAndId());
        player.teleportTo(from.getX(), from.getY() + SIDE + 10, from.getZ());
        Workshop workshop = Workshop.of(server);
        String name = workshop.create(Actor.of(player), null, level.dimension()).name();
        workshop.edit(Actor.of(player), name, Edit.addPoint(from, level.dimension()));
        workshop.edit(Actor.of(player), name,
                Edit.addPoint(from.offset(SIDE - 1, SIDE - 1, SIDE - 1), level.dimension()));
        workshop.edit(Actor.of(player), name, Edit.move(LARGE_BY, false));
        server.saveEverything(true, true, true);
        // The disk does not know it: 63 diamonds and not 64
        take(level, from.above(SIDE - 2));
        if (workshop.works().request(player, Order.Kind.APPLY, null).outcome() != Works.Outcome.STARTED)
            throw new AssertionError("Not started");
    }

    /** How many blocks of the building are there. */
    private static int count(ServerLevel level, BlockPos from) {
        int count = 0;
        for (BlockPos pos : BlockPos.betweenClosed(from, from.offset(SIDE - 1, SIDE - 1, SIDE - 1)))
            if (!level.getBlockState(pos).isAir())
                count++;
        return count;
    }

    /** At each tick after it was asked for. */
    private void cut(MinecraftServer server, Moment moment) {
        ticksAfter++;
        ServerLevel level = server.overworld();
        int there = count(level, large(moment).offset(LARGE_BY));
        boolean isNow = switch (moment) {
            case READING -> true;
            case SAVED -> isOpen(server);
            case HALF_GONE -> count(level, large(moment)) < BLOCKS / 2;
            case FIRST_BLOCKS -> there > 0;
            case A_THIRD -> there > BLOCKS / 3;
            case HALF_ON_DISK -> there > BLOCKS / 2;
            case ALMOST_ALL -> there > BLOCKS * 9 / 10;
            case RIGHT_AFTER, A_LITTLE_AFTER -> there == BLOCKS && !isBusy(server);
        };
        if (!isNow && ticksAfter > MOST_TICKS_TO_FINISH)
            throw new AssertionError("Never " + moment);
        if (!isNow || isCut)
            return;
        isCut = true;
        Cromlech.LOGGER.info("Crash at {}: {} blocks there, {} left, tick {}", moment, there,
                count(level, large(moment)), ticksAfter);
        if (moment == Moment.HALF_GONE || moment == Moment.HALF_ON_DISK)
            server.saveEverything(true, true, true);
        if (moment == Moment.A_LITTLE_AFTER)
            Thread.ofPlatform().start(() -> {
                HorizonGameClient.pause(DELAYS.get(4));
                Runtime.getRuntime().halt(1);
            });
        else
            Runtime.getRuntime().halt(1);
    }

    private static boolean isBusy(MinecraftServer server) {
        return server.getPlayerList().getPlayers().stream().anyMatch(Workshop.of(server).works()::isBusy);
    }

    private static boolean isOpen(MinecraftServer server) {
        return files(server).stream().anyMatch(file -> file.toString().endsWith(".open.nbt"));
    }

    private static void checkLarge(MinecraftServer server, Moment moment) {
        // Until it is saved, nothing happened
        boolean isMoved = moment != Moment.READING;
        ServerLevel level = server.overworld();
        BlockPos from = large(moment);
        BlockPos to = from.offset(LARGE_BY);
        String found = count(level, from) + " here, " + count(level, to) + " there; "
                + describe(level, from.above(SIDE - 2)) + describe(level, to.above(SIDE - 2));
        Cromlech.LOGGER.info("Crash after {}: {}", moment, found);
        String empty = "air, 0 diamonds, frames: []; ";
        // The take is not on the disk when nothing happened
        String full = "stone, " + (isMoved ? 63 : 64) + " diamonds, frames: [Emerald]; ";
        if (!found.equals((isMoved ? 0 : BLOCKS) + " here, " + (isMoved ? BLOCKS : 0) + " there; "
                + (isMoved ? empty + full : full + empty)))
            throw new AssertionError("After " + moment + ": " + found);
        checkHistory(server);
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
        checkHistory(server);
    }

    private static void checkHistory(MinecraftServer server) {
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
        Path history = server.getWorldPath(LevelResource.ROOT).resolve("cromlech").resolve("history");
        if (!Files.exists(history))
            return List.of();
        try (var files = Files.list(history)) {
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
