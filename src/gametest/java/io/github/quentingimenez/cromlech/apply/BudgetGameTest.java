/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.Cromlech;
import io.github.quentingimenez.cromlech.gametest.Viewer;
import io.github.quentingimenez.cromlech.operation.Edit;
import io.github.quentingimenez.cromlech.preview.PreviewMode;
import io.github.quentingimenez.cromlech.preview.Previews;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * How long the mod stops the server at each tick for a large building, whatever its size. To measure another one:
 * {@code -Dcromlech.side=100} is a million blocks.
 */
public class BudgetGameTest {
    private static final int SIDE = Integer.getInteger("cromlech.side", 30);
    private static final long NANOS_PER_MILLI = 1_000_000;
    /** A tick of the game. Some may be late, when the machine does something else too. */
    private static final int MOST_MILLIS = 50;
    private static final int LATE_ONES = 2;
    private static final int MOST_MILLIS_OF_ALL = 200;
    private static final Identifier FIRST = Cromlech.id("before_the_mod");
    private static final Identifier LAST = Cromlech.id("after_the_mod");
    /** Only what the mod did. */
    private static final List<Long> TICKS = new ArrayList<>();
    private static long started = 0;
    private static long phase = 0;

    private static BlockState block(int x, int y, int z) {
        int last = SIDE - 1;
        if (y % 5 == 0 || y == last)
            return Blocks.OAK_PLANKS.defaultBlockState();
        if (x % 8 == 0 || z % 8 == 0 || x == last || z == last)
            return y % 5 == 3 ? Blocks.GLASS.defaultBlockState() : Blocks.STONE_BRICKS.defaultBlockState();
        if (y % 5 == 1 && x % 8 == 1 && z % 8 == 1)
            return Blocks.CHEST.defaultBlockState();
        if (y % 5 == 1 && x % 8 == 4)
            return Blocks.OAK_STAIRS.defaultBlockState();
        return y % 5 == 1 && z % 8 == 6 ? Blocks.REDSTONE_LAMP.defaultBlockState() : Blocks.AIR.defaultBlockState();
    }

    private static void phase(GameTestSequence sequence, String name, boolean isMeasured, Runnable start,
            BooleanSupplier isDone) {
        sequence.thenExecute(() -> {
            TICKS.clear();
            phase = System.nanoTime();
            start.run();
            TICKS.add(System.nanoTime() - phase);
        }).thenWaitUntil(() -> {
            if (!isDone.getAsBoolean())
                throw new GameTestAssertException(Component.literal("Not yet: " + name), 0);
        }).thenExecute(() -> {
            List<Long> longest = TICKS.stream().map(nanos -> nanos / NANOS_PER_MILLI).sorted(Comparator.reverseOrder())
                    .limit(6).toList();
            Cromlech.LOGGER.info("Budget, {} blocks, {}: {} ms in {} ticks, the longest of the mod {} ms",
                    SIDE * SIDE * SIDE, name, (System.nanoTime() - phase) / NANOS_PER_MILLI, TICKS.size(), longest);
            if (isMeasured && (longest.getFirst() > MOST_MILLIS_OF_ALL
                    || longest.size() > LATE_ONES && longest.get(LATE_ONES) > MOST_MILLIS))
                throw new GameTestAssertException(Component.literal(name + " stops the server: " + longest + " ms"), 0);
        }).thenIdle(20);
    }

    @GameTest(maxTicks = 100000)
    public void aLargeBuildingNeverStopsTheServer(GameTestHelper helper) {
        ServerTickEvents.END_SERVER_TICK.addPhaseOrdering(FIRST, Event.DEFAULT_PHASE);
        ServerTickEvents.END_SERVER_TICK.addPhaseOrdering(Event.DEFAULT_PHASE, LAST);
        ServerTickEvents.END_SERVER_TICK.register(FIRST, server -> started = System.nanoTime());
        ServerTickEvents.END_SERVER_TICK.register(LAST, server -> TICKS.add(System.nanoTime() - started));
        ServerLevel level = helper.getLevel();
        BlockPos from = new BlockPos(-4000, 100, -4000);
        List<ChunkPos> chunks = BlockPos
                .betweenClosedStream(from.offset(-32, 0, -32), from.offset(2 * SIDE + 60, 0, SIDE + 32))
                .filter(pos -> (pos.getX() & 15) == 0 && (pos.getZ() & 15) == 0).map(ChunkPos::containing).toList();
        chunks.forEach(chunk -> level.setChunkForced(chunk.x(), chunk.z(), true));
        Viewer viewer = Viewer.builder(helper);
        Works works = viewer.workshop().works();
        GameTestSequence sequence = helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        chunks.stream().allMatch(chunk -> level.areEntitiesLoaded(chunk.pack())), "Not loaded"))
                .thenExecute(() -> build(viewer, from)).thenIdle(100);
        BooleanSupplier isShown = () -> !Previews.isLate(viewer.player) && Previews.isCovered(viewer.player)
                && !viewer.workshop().isStudying(viewer.player);
        for (int round = 0; round < 2; round++) {
            // The first one is slow: Java has to learn it
            boolean isMeasured = round > 0;
            phase(sequence, "move", isMeasured, () -> {
                viewer.edit(Edit.resetMotion());
                viewer.edit(Edit.move(new BlockPos(SIDE + 10, 0, 0), false));
            }, () -> true);
            sequence.thenIdle(40);
            phase(sequence, "look", isMeasured, () -> viewer.can(() -> {
                viewer.workshop().look(viewer.player, PreviewMode.AFTER);
                return null;
            }), isShown);
            phase(sequence, "push", isMeasured,
                    () -> viewer.can(() -> viewer.workshop().push(viewer.player, new BlockPos(1, 0, 0))), isShown);
            phase(sequence, "apply", isMeasured,
                    () -> viewer.can(() -> works.request(viewer.player, Order.Kind.APPLY, null)), () -> {
                        if (works.isAsked(viewer.player))
                            viewer.can(() -> works.confirm(viewer.player));
                        return level.getBlockState(from).isAir() && !works.isBusy(viewer.player);
                    });
            phase(sequence, "save", isMeasured, () -> {
            }, () -> works.history().open().isEmpty());
            phase(sequence, "undo", isMeasured,
                    () -> viewer.can(() -> works.request(viewer.player, Order.Kind.UNDO, null)), () -> {
                        if (works.isAsked(viewer.player))
                            viewer.can(() -> works.confirm(viewer.player));
                        return !level.getBlockState(from).isAir() && !works.isBusy(viewer.player);
                    });
            phase(sequence, "save", isMeasured, () -> {
            }, () -> works.history().open().isEmpty());
        }
        sequence.thenExecute(() -> Viewer.leave(viewer)).thenSucceed();
    }

    private static void build(Viewer viewer, BlockPos from) {
        ServerLevel level = viewer.level();
        for (int x = 0; x < SIDE; x++)
            for (int y = 0; y < SIDE; y++)
                for (int z = 0; z < SIDE; z++) {
                    BlockPos pos = from.offset(x, y, z);
                    level.setBlock(pos, block(x, y, z), Block.UPDATE_SKIP_ALL_SIDEEFFECTS);
                    if (level.getBlockEntity(pos) instanceof ChestBlockEntity chest)
                        for (int slot = 0; slot < 27; slot++)
                            chest.setItem(slot, new ItemStack(Items.DIAMOND, slot + 1));
                }
        viewer.standAt(Vec3.atBottomCenterOf(from.offset(SIDE + 5, SIDE + 5, SIDE / 2)));
        viewer.can(() -> viewer.workshop().create(viewer.actor(), null, level.dimension()));
        viewer.edit(Edit.addPoint(from, level.dimension()));
        viewer.edit(Edit.addPoint(from.offset(SIDE - 1, SIDE - 1, SIDE - 1), level.dimension()));
    }
}
