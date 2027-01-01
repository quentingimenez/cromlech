/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.core.Motion;
import io.github.quentingimenez.cromlech.gametest.Viewer;
import io.github.quentingimenez.cromlech.operation.Edit;
import io.github.quentingimenez.cromlech.operation.Refusal;
import io.github.quentingimenez.cromlech.operation.Study;
import io.github.quentingimenez.cromlech.preview.PreviewMode;
import io.github.quentingimenez.cromlech.preview.Previews;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.Frozen;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundShowDialogPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** What is too large for one tick: worked out beside the server, and written little by little. */
public class LargeGameTest {
    /** A little more than what is done at once. */
    static final int SIDE = 18;
    static final BlockPos BY = new BlockPos(0, 0, 40);
    static final BlockPos CHEST = new BlockPos(3, 1, 3);
    private static final BlockPos HOPPER = CHEST.above();
    private static final BlockPos FEEDER = HOPPER.above();
    static final BlockPos WALL = new BlockPos(8, 1, 8);
    /** Where there is nothing but what the tests put. */
    private static final int ROOM = 12;
    private static final int ROOM_HEIGHT = 6;
    private static final int DIAMONDS = 27 * 64;
    /** The game does not save a chunk twice in ten seconds. */
    private static final long NANOS_BETWEEN_SAVES = 10_500_000_000L;
    private static final int SECONDS_OF_ANOTHER_ONE = 20;
    private static int places = 0;
    private static int numbers = 2000;

    /** A building of its own, far from the other tests. */
    static final class Site {
        final GameTestHelper helper;
        final Viewer viewer;
        final ServerLevel level;
        final BlockPos from;
        final GameTestSequence sequence;
        Map<BlockPos, Content> before = Map.of();
        /** The game goes on with a test which failed: only the first failure tells something. */
        @Nullable
        RuntimeException failure = null;

        Site(GameTestHelper helper) {
            this.helper = helper;
            this.level = helper.getLevel();
            this.from = new BlockPos(4000 + 160 * (places % 8), 100, 4000 + 160 * (places++ / 8));
            this.viewer = Viewer.builder(helper);
            List<ChunkPos> chunks = new ArrayList<>();
            for (int x = -4; x <= 4; x++)
                for (int z = -2; z <= 6; z++)
                    chunks.add(new ChunkPos((from.getX() >> 4) + x, (from.getZ() >> 4) + z));
            chunks.forEach(chunk -> level.setChunkForced(chunk.x(), chunk.z(), true));
            this.sequence = helper.startSequence()
                    .thenWaitUntil(() -> helper.assertTrue(chunks.stream().allMatch(
                            chunk -> level.areEntitiesLoaded(chunk.pack()) && level.shouldTickBlocksAt(chunk.pack())),
                            "Not loaded"))
                    .thenExecute(this::build);
        }

        BlockPos at(BlockPos pos) {
            return from.offset(pos);
        }

        void set(BlockPos pos, BlockState state) {
            level.setBlock(this.at(pos), state, Block.UPDATE_ALL);
        }

        void build() {
            for (BlockPos pos : BlockPos.betweenClosed(0, 0, 0, SIDE - 1, SIDE - 1, SIDE - 1))
                if (pos.getX() < 2 || pos.getX() > ROOM || pos.getZ() < 2 || pos.getZ() > ROOM || pos.getY() < 1
                        || pos.getY() > ROOM_HEIGHT)
                    this.set(pos, Blocks.STONE.defaultBlockState());
            this.set(new BlockPos(SIDE - 1, SIDE - 1, SIDE - 1), Blocks.GOLD_BLOCK.defaultBlockState());
            for (int y = 1; y < 4; y++)
                this.set(WALL.above(y - 1), Blocks.OAK_PLANKS.defaultBlockState());
            viewer.standAt(Vec3.atBottomCenterOf(this.at(new BlockPos(-6, 5, 10))));
            viewer.can(() -> viewer.workshop().create(viewer.actor(), null, level.dimension()));
            viewer.edit(Edit.addPoint(from, level.dimension()));
            viewer.edit(Edit.addPoint(this.at(new BlockPos(SIDE - 1, SIDE - 1, SIDE - 1)), level.dimension()));
        }

        /** Diamonds which go down one by one. */
        void startMachine() {
            this.set(CHEST, Blocks.CHEST.defaultBlockState());
            this.set(HOPPER, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, Direction.DOWN));
            this.set(FEEDER, Blocks.CHEST.defaultBlockState());
            Container feeder = (Container) level.getBlockEntity(this.at(FEEDER));
            for (int slot = 0; slot < feeder.getContainerSize(); slot++)
                feeder.setItem(slot, new ItemStack(Items.DIAMOND, 64));
        }

        int diamonds(BlockPos by) {
            int count = 0;
            for (BlockPos pos : List.of(CHEST, HOPPER, FEEDER))
                if (level.getBlockEntity(this.at(pos).offset(by)) instanceof Container container)
                    count += container.countItem(Items.DIAMOND);
            return count;
        }

        int inChest(BlockPos by) {
            return level.getBlockEntity(this.at(CHEST).offset(by)) instanceof Container container
                    ? container.countItem(Items.DIAMOND)
                    : -1;
        }

        Works works() {
            return viewer.workshop().works();
        }

        void isMoved(boolean isMoved) {
            helper.assertTrue(level.getBlockState(from).isAir() == isMoved,
                    "Moved: " + !isMoved + ", told " + viewer.told());
            helper.assertTrue(level.getBlockState(from.offset(BY)).is(Blocks.STONE) == isMoved, "There: " + !isMoved);
            BlockPos last = new BlockPos(SIDE - 1, SIDE - 1, SIDE - 1);
            helper.assertTrue(
                    level.getBlockState(this.at(last).offset(isMoved ? BY : BlockPos.ZERO)).is(Blocks.GOLD_BLOCK),
                    "The last block is not there");
        }

        /** Whether the whole floor is there. */
        boolean isWhole(BlockPos by) {
            for (BlockPos pos : BlockPos.betweenClosed(0, 0, 0, SIDE - 1, 0, SIDE - 1))
                if (!level.getBlockState(this.at(pos).offset(by)).is(Blocks.STONE))
                    return false;
            return true;
        }

        void clear() {
            for (BlockPos pos : BlockPos.betweenClosed(this.at(BlockPos.ZERO), this.at(new BlockPos(SIDE, SIDE, 80))))
                level.setBlock(pos, Blocks.AIR.defaultBlockState(),
                        Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS);
        }

        void remember() {
            before = this.read();
        }

        Map<BlockPos, Content> read() {
            Map<BlockPos, Content> all = new HashMap<>();
            for (BlockPos pos : BlockPos.betweenClosed(from.offset(-2, -2, -2),
                    from.offset(SIDE + 2, SIDE + 2, SIDE + 42)))
                if (!level.getBlockState(pos).isAir())
                    all.put(pos.immutable(), Content.read(level, pos));
            return all;
        }

        void isAsBefore() {
            Map<BlockPos, Content> now = this.read();
            for (BlockPos pos : before.keySet())
                helper.assertTrue(before.get(pos).equals(now.get(pos)),
                        pos.subtract(from) + ": " + now.get(pos) + " and not " + before.get(pos));
            helper.assertTrue(now.size() == before.size(), now.size() + " blocks and not " + before.size());
        }

        boolean isWriting() {
            return this.works().jobs.stream().anyMatch(job -> job.isOf(viewer.player.getUUID()) && job.isWriting());
        }

        /** A few blocks at each tick. */
        void slowDown() {
            this.works().jobs.stream().filter(job -> job.isOf(viewer.player.getUUID()))
                    .forEach(job -> job.nanosToWrite = 0);
        }

        List<ItemEntity> items() {
            return level.getEntitiesOfClass(ItemEntity.class, new AABB(from).inflate(60));
        }

        Site then(Runnable run) {
            sequence.thenExecute(() -> {
                if (failure != null)
                    return;
                try {
                    run.run();
                } catch (RuntimeException first) {
                    failure = first;
                    throw first;
                }
            });
            return this;
        }

        Site thenWait(String what, BooleanSupplier isDone) {
            sequence.thenWaitUntil(
                    () -> helper.assertTrue(failure != null || isDone.getAsBoolean(), "Still waiting: " + what));
            return this;
        }

        Site thenRequest(Order.Kind kind) {
            this.then(() -> helper.assertTrue(viewer.can(() -> this.works().request(viewer.player, kind, null))
                    .outcome() == Works.Outcome.STARTED, "Done at once"));
            return this.thenWait("work", () -> !this.works().isBusy(viewer.player));
        }

        void thenEnd() {
            Viewer leaving = viewer;
            sequence.thenExecute(() -> Viewer.leave(leaving)).thenExecute(() -> {
                if (failure != null)
                    throw failure;
            }).thenSucceed();
        }

        void look(PreviewMode mode) {
            viewer.can(() -> {
                viewer.workshop().look(viewer.player, mode);
                return null;
            });
        }

        BlockState sees(BlockPos pos) {
            return viewer.sees(this.at(pos).subtract(helper.absolutePos(BlockPos.ZERO)));
        }

        boolean isShown() {
            return !viewer.workshop().isStudying(viewer.player) && !Previews.isLate(viewer.player);
        }
    }

    // --- What is seen

    @GameTest(maxTicks = 2000)
    public void aLargePreviewComesBesideTheServer(GameTestHelper helper) {
        Site site = new Site(helper);
        Viewer viewer = site.viewer;
        site.then(() -> {
            viewer.edit(Edit.move(BY, false));
            site.look(PreviewMode.AFTER);
            helper.assertTrue(viewer.workshop().isStudying(viewer.player), "Worked out at once");
            helper.assertFalse(Previews.isCovered(viewer.player), "Shown at once");
            viewer.cannot("still_working", () -> site.works().request(viewer.player, Order.Kind.APPLY, null));
        }).thenWait("preview", site::isShown).then(() -> {
            helper.assertTrue(Previews.isCovered(viewer.player), "Nothing is shown");
            for (BlockPos pos : BlockPos.betweenClosed(0, 0, 0, SIDE - 1, SIDE - 1, SIDE - 1)) {
                BlockState real = site.level.getBlockState(site.at(pos));
                helper.assertTrue(site.sees(pos).isAir(), "Still seen: " + pos);
                helper.assertTrue(site.sees(pos.offset(BY)) == real, "Not seen there: " + pos);
            }
            List<Double> distances = new ArrayList<>();
            for (Packet<?> packet : viewer.packets())
                if (packet instanceof ClientboundSectionBlocksUpdatePacket section) {
                    List<SectionPos> of = new ArrayList<>();
                    section.runUpdates((pos, state) -> of.add(SectionPos.of(pos)));
                    distances.add(viewer.player.blockPosition().distSqr(of.getFirst().center()));
                }
            helper.assertTrue(distances.size() > 4 && distances.equals(distances.stream().sorted().toList()),
                    "Not the nearest first: " + distances);
            site.isMoved(false);
            viewer.forgetPackets();
            viewer.workshop().hide(viewer.player);
        }).thenWait("clear", site::isShown).then(() -> {
            for (BlockPos pos : BlockPos.betweenClosed(0, 0, 0, SIDE - 1, SIDE - 1, SIDE - 1))
                for (BlockPos place : List.of(pos, pos.offset(BY)))
                    helper.assertTrue(site.sees(place) == site.level.getBlockState(site.at(place)), "Left: " + place);
        }).thenEnd();
    }

    @GameTest(maxTicks = 2000)
    public void theOutlineGoesFirstAndTheBlocksFollow(GameTestHelper helper) {
        Site site = new Site(helper);
        Viewer viewer = site.viewer;
        BlockPos far = BY.above(3);
        BlockPos gold = new BlockPos(SIDE - 1, SIDE - 1, SIDE - 1);
        site.then(() -> {
            viewer.edit(Edit.move(BY, false));
            site.look(PreviewMode.AFTER);
        }).thenWait("preview", site::isShown).then(() -> {
            for (int i = 0; i < 3; i++)
                viewer.can(() -> viewer.workshop().push(viewer.player, new BlockPos(0, 1, 0)));
            helper.assertTrue(Previews.countDrawn(viewer.player) > 12, "The outline is gone");
            helper.assertTrue(site.sees(gold.offset(BY)).is(Blocks.GOLD_BLOCK), "The blocks are gone");
            viewer.cannot("out_of_world", () -> viewer.workshop().push(viewer.player, new BlockPos(0, 1000, 0)));
            viewer.cannot("not_loaded", () -> viewer.workshop().push(viewer.player, new BlockPos(5000, 0, 0)));
            Project project = viewer.can(() -> viewer.workshop().current(viewer.actor()));
            helper.assertTrue(project.motion().shift().equals(Content.cell(far)), "Pushed: " + project.motion());
        }).thenWait("preview", site::isShown).then(() -> {
            helper.assertTrue(!site.sees(gold.offset(BY)).is(Blocks.GOLD_BLOCK), "A ghost is left");
            helper.assertTrue(site.sees(gold.offset(far)).is(Blocks.GOLD_BLOCK), "The blocks did not follow");
            // Two settings one after the other: only the last one counts
            viewer.edit(Edit.move(new BlockPos(0, 5, 0), false));
            viewer.edit(Edit.move(new BlockPos(0, -2, 0), false));
        }).thenWait("preview", site::isShown).then(() -> {
            helper.assertTrue(site.sees(gold.offset(far.above(3))).is(Blocks.GOLD_BLOCK), "Not the last one");
            helper.assertTrue(!site.sees(gold.offset(far.above(5))).is(Blocks.GOLD_BLOCK),
                    "The first one is there too");
            helper.assertTrue(!site.sees(gold.offset(far)).is(Blocks.GOLD_BLOCK), "A ghost is left");
        }).thenEnd();
    }

    @GameTest(maxTicks = 2000)
    public void oneBlockOfALargeBuildingIsLeftOut(GameTestHelper helper) {
        Site site = new Site(helper);
        Viewer viewer = site.viewer;
        AtomicReference<Project> whole = new AtomicReference<>();
        site.then(() -> {
            whole.set(viewer.can(() -> viewer.workshop().current(viewer.actor())));
            viewer.cannot("still_working", () -> viewer.workshop().toggleBlock(viewer.player, site.from));
        }).thenWait("outline", () -> Previews.countDrawn(viewer.player) > 12).then(() -> {
            helper.assertFalse(viewer.can(() -> viewer.workshop().toggleBlock(viewer.player, site.from)), "Still in");
            helper.assertTrue(Previews.countDrawn(viewer.player) > 12, "The outline is gone");
            BlockPos next = site.at(new BlockPos(-1, 0, 0));
            helper.assertTrue(viewer.can(() -> viewer.workshop().toggleBlock(viewer.player, next)), "Still out");
            Project project = viewer.can(() -> viewer.workshop().current(viewer.actor()));
            helper.assertTrue(project.removed().equals(List.of(site.from)) && project.added().equals(List.of(next)),
                    "Chosen: " + project.added() + " but not " + project.removed());
            viewer.can(() -> viewer.workshop().toggleBlock(viewer.player, site.from));
            viewer.can(() -> viewer.workshop().toggleBlock(viewer.player, next));
            helper.assertTrue(viewer.can(() -> viewer.workshop().current(viewer.actor())).equals(whole.get()),
                    "Not as it was");
        }).thenEnd();
    }

    @GameTest(maxTicks = 2000)
    public void whoeverLeavesIsNotWorkedFor(GameTestHelper helper) {
        Site site = new Site(helper);
        AtomicReference<Viewer> again = new AtomicReference<>();
        site.then(() -> {
            site.viewer.edit(Edit.move(BY, false));
            site.look(PreviewMode.AFTER);
            site.viewer.disconnect();
            again.set(site.viewer.comeBack());
            helper.assertTrue(again.get().workshop().mode(again.get().player.getUUID()) == PreviewMode.BEFORE,
                    "Still after");
        }).thenWait("outline", () -> Previews.countDrawn(again.get().player) > 12).then(() -> {
            helper.assertFalse(Previews.isCovered(again.get().player), "What was asked before came");
            helper.assertTrue(Previews.countDrawn(again.get().player) > 12, "No outline");
        }).thenEnd();
    }

    // --- What is changed

    @GameTest(maxTicks = 4000)
    public void aLargeBuildingGoesAndComesBack(GameTestHelper helper) {
        Site site = new Site(helper);
        Viewer viewer = site.viewer;
        AtomicReference<ItemFrame> frame = new AtomicReference<>();
        site.then(() -> {
            site.set(CHEST, Blocks.CHEST.defaultBlockState());
            ((Container) site.level.getBlockEntity(site.at(CHEST))).setItem(5, new ItemStack(Items.DIAMOND, 7));
            frame.set(new ItemFrame(site.level, site.at(WALL.above()).north(), Direction.NORTH));
            frame.get().setItem(new ItemStack(Items.EMERALD), false);
            site.level.addFreshEntity(frame.get());
            site.remember();
            viewer.edit(Edit.move(BY, false));
        }).thenRequest(Order.Kind.APPLY).then(() -> {
            site.isMoved(true);
            helper.assertTrue(site.inChest(BY) == 7 && site.inChest(BlockPos.ZERO) < 0, "The chest did not follow");
            helper.assertTrue(site.level.getEntity(frame.get().getUUID()) instanceof ItemFrame there
                    && there.getPos().equals(site.at(WALL.above()).north().offset(BY))
                    && there.getItem().is(Items.EMERALD), "The frame did not follow");
            helper.assertTrue(viewer.can(() -> viewer.workshop().current(viewer.actor())).motion().equals(Motion.NONE),
                    "The project did not follow");
            helper.assertTrue(viewer.told().contains("cromlech.work.applied"), "Told: " + viewer.told());
            helper.assertFalse(Frozen.holds(site.level, site.from), "Still frozen");
        }).thenRequest(Order.Kind.UNDO).then(() -> {
            site.isAsBefore();
            helper.assertTrue(site.level.getEntity(frame.get().getUUID()) instanceof ItemFrame there
                    && there.getPos().equals(site.at(WALL.above()).north()), "The frame did not come back");
        }).thenRequest(Order.Kind.REDO).then(() -> site.isMoved(true)).thenEnd();
    }

    /** Somebody else took it further: it stays there, and who did it is found beside the server. */
    @GameTest(maxTicks = 6000)
    public void aLargeBuildingWhichWasMovedOnIsNotDoubled(GameTestHelper helper) {
        Site site = new Site(helper);
        BlockPos further = new BlockPos(24, 0, 0);
        AtomicReference<Viewer> other = new AtomicReference<>();
        AtomicReference<Integer> blocks = new AtomicReference<>();
        site.then(() -> {
            blocks.set(site.read().size());
            site.viewer.edit(Edit.move(BY, false));
        }).thenRequest(Order.Kind.APPLY).then(() -> {
            Viewer one = Viewer.builder(helper);
            other.set(one);
            one.standAt(Vec3.atBottomCenterOf(site.at(new BlockPos(-6, 5, 10))));
            one.can(() -> one.workshop().create(one.actor(), null, site.level.dimension()));
            one.edit(Edit.addPoint(site.at(BY), site.level.dimension()));
            one.edit(Edit.addPoint(site.at(BY.offset(SIDE - 1, SIDE - 1, SIDE - 1)), site.level.dimension()));
            one.edit(Edit.move(further, false));
            one.can(() -> site.works().request(one.player, Order.Kind.APPLY, null));
        }).thenWait("the other one", () -> !site.works().isBusy(other.get().player)).thenRequest(Order.Kind.UNDO)
                .then(() -> {
                    helper.assertTrue(
                            site.viewer.reads().containsAll(List.of("cromlech.report.missing",
                                    "cromlech.report.moved_on", "cromlech.work.confirm")),
                            "Reads " + site.viewer.reads());
                    site.viewer.can(() -> site.works().confirm(site.viewer.player));
                }).thenWait("undo", () -> !site.works().isBusy(site.viewer.player)).then(() -> {
                    int left = site.read().size();
                    int there = 0;
                    for (BlockPos pos : BlockPos.betweenClosed(0, 0, 0, SIDE - 1, SIDE - 1, SIDE - 1))
                        if (!site.level.getBlockState(site.at(pos).offset(BY).offset(further)).isAir())
                            there++;
                    helper.assertTrue(left == 0 && there == blocks.get(),
                            left + " came back, and " + there + " of " + blocks.get() + " are where they went");
                    Viewer.leave(other.get());
                }).thenEnd();
    }

    /** A machine works at each tick: whenever it is cut, not one diamond is lost or there twice. */
    @GameTest(maxTicks = 6000)
    public void nothingMovesMeanwhile(GameTestHelper helper) {
        Site site = new Site(helper);
        Viewer viewer = site.viewer;
        site.then(() -> {
            site.startMachine();
            viewer.edit(Edit.move(BY, false));
        });
        BlockPos here = BlockPos.ZERO;
        for (int round = 0; round < 3; round++) {
            int most = round;
            site.thenWait("machine", () -> site.inChest(here) > most)
                    .then(() -> viewer.can(() -> site.works().request(viewer.player, Order.Kind.APPLY, null)))
                    .thenWait("stillness", () -> Frozen.holds(site.level, site.at(CHEST)));
            AtomicReference<Integer> count = new AtomicReference<>();
            site.then(() -> {
                count.set(site.inChest(here));
                site.slowDown();
                helper.assertFalse(site.level.setBlock(site.at(CHEST.east()), Blocks.DIRT.defaultBlockState(), 3),
                        "A block was put");
                viewer.player.connection.teleport(site.at(CHEST).getX() - 20, 102, site.at(CHEST).getZ(), 0, 0);
                viewer.player.gameMode.useItemOn(viewer.player, site.level, ItemStack.EMPTY, InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(site.at(CHEST)), Direction.UP, site.at(CHEST), false));
                helper.assertTrue(viewer.player.containerMenu == viewer.player.inventoryMenu, "The chest opened");
            }).thenWait("work", () -> !site.works().isBusy(viewer.player)).then(() -> {
                site.isMoved(true);
                helper.assertTrue(site.diamonds(BY) == DIAMONDS && site.diamonds(here) == 0,
                        site.diamonds(BY) + " diamonds there and " + site.diamonds(here) + " here");
                // It starts again before this test looks
                helper.assertTrue(site.inChest(BY) - count.get() <= 1,
                        "It went on: " + count.get() + " then " + site.inChest(BY));
            }).thenWait("machine", () -> site.inChest(BY) > count.get()).then(() -> {
                viewer.can(() -> site.works().request(viewer.player, Order.Kind.UNDO, null));
            }).thenWait("work", () -> !site.works().isBusy(viewer.player)).then(() -> {
                site.isMoved(false);
                helper.assertTrue(site.diamonds(here) == DIAMONDS && site.diamonds(BY) == 0,
                        site.diamonds(here) + " diamonds back and " + site.diamonds(BY) + " left");
                viewer.edit(Edit.resetMotion());
                viewer.edit(Edit.move(BY, false));
            });
        }
        site.thenEnd();
    }

    /** One large change after the other, each over several ticks. */
    @GameTest(maxTicks = 8000)
    public void largeChangesGoBackTogether(GameTestHelper helper) {
        Site site = new Site(helper);
        Viewer viewer = site.viewer;
        BlockPos middle = new BlockPos(0, 0, 20);
        AtomicReference<Integer> first = new AtomicReference<>();
        site.then(() -> {
            site.remember();
            viewer.edit(Edit.move(BY, false));
        }).thenRequest(Order.Kind.APPLY).then(() -> {
            first.set(last(site, site.works()));
            viewer.edit(Edit.move(middle.subtract(BY), false));
        }).thenRequest(Order.Kind.APPLY).then(() -> {
            helper.assertTrue(site.isWhole(middle) && !site.isWhole(BY), "Not moved twice");
            Works.Answer answer = viewer.can(() -> site.works().request(viewer.player, Order.Kind.UNDO, first.get()));
            helper.assertTrue(answer.outcome() == Works.Outcome.ASKED && answer.chain().size() == 2, "Is " + answer);
            helper.assertTrue(viewer.can(() -> site.works().confirm(viewer.player)).outcome() == Works.Outcome.STARTED,
                    "Done at once");
        }).thenWait("both",
                () -> site.works().history().get(first.get()).isUndone() && !site.works().isBusy(viewer.player))
                .then(() -> {
                    site.isAsBefore();
                    helper.assertTrue(site.works().cancel(viewer.player) == null, "Something is left");
                });
        site.thenEnd();
    }

    /** What is being written goes to its end, and the player knows it. */
    @GameTest(maxTicks = 8000)
    public void cancellingWhileBlocksChangeStopsTheNextOnes(GameTestHelper helper) {
        Site site = new Site(helper);
        Viewer viewer = site.viewer;
        BlockPos middle = new BlockPos(0, 0, 20);
        AtomicReference<Integer> first = new AtomicReference<>();
        site.then(() -> viewer.edit(Edit.move(BY, false))).thenRequest(Order.Kind.APPLY).then(() -> {
            first.set(last(site, site.works()));
            viewer.edit(Edit.move(middle.subtract(BY), false));
        }).thenRequest(Order.Kind.APPLY).then(() -> {
            viewer.can(() -> site.works().request(viewer.player, Order.Kind.UNDO, first.get()));
            viewer.can(() -> site.works().confirm(viewer.player));
            site.slowDown();
        }).thenWait("some blocks", site::isWriting).then(() -> {
            Component told = site.works().cancel(viewer.player);
            helper.assertTrue(Component.translatable("cromlech.work.stopped", 1).equals(told), "Told " + told);
        }).thenWait("work", () -> !site.works().isBusy(viewer.player)).then(() -> {
            site.isMoved(true);
            helper.assertFalse(site.works().history().get(first.get()).isUndone(), "It went on");
        });
        site.thenEnd();
    }

    /** What falls, slides, grows or decays waits too, and what comes from outside is not lost. */
    @GameTest(maxTicks = 8000)
    public void whatMovesWaits(GameTestHelper helper) {
        Site site = new Site(helper);
        Viewer viewer = site.viewer;
        BlockPos piston = new BlockPos(-34, 5, 5);
        AtomicReference<ItemEntity> item = new AtomicReference<>();
        AtomicReference<Integer> count = new AtomicReference<>();
        site.then(() -> {
            for (BlockPos pos : BlockPos.betweenClosed(9, 1, 2, 12, 4, 6))
                site.set(pos, Blocks.OAK_LEAVES.defaultBlockState());
            site.set(piston, Blocks.PISTON.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST));
            site.set(piston.east(), Blocks.GOLD_BLOCK.defaultBlockState());
            viewer.edit(Edit.move(BY, false));
            viewer.can(() -> site.works().request(viewer.player, Order.Kind.APPLY, null));
            site.slowDown();
        }).thenWait("some blocks", site::isWriting).then(() -> {
            count.set(site.items().size());
            ServerLevel level = site.level;
            level.tickChunk(level.getChunkAt(site.at(new BlockPos(10, 1, 4))), 20_000);
            helper.assertTrue(site.items().size() == count.get(), "Leaves decayed");
            Vec3 place = Vec3.atCenterOf(site.at(new BlockPos(5, 5, 8)));
            item.set(new ItemEntity(level, place.x, place.y, place.z, new ItemStack(Items.DIAMOND), 0.1, 0, 0));
            level.addFreshEntity(item.get());
            helper.assertFalse(Frozen.holds(level, site.at(piston)) || !Frozen.holds(level, site.at(piston.east(2))),
                    "The piston is not at the edge");
            site.set(piston.below(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        });
        site.sequence.thenIdle(5);
        site.then(() -> {
            helper.assertTrue(site.isWriting(), "It is over already");
            helper.assertTrue(item.get().position().equals(Vec3.atCenterOf(site.at(new BlockPos(5, 5, 8)))),
                    "It fell: " + item.get().position());
        }).thenWait("work", () -> !site.works().isBusy(viewer.player));
        site.sequence.thenIdle(10);
        site.then(() -> {
            site.isMoved(true);
            helper.assertTrue(item.get().getY() < site.from.getY() + 5, "It never fell");
            helper.assertTrue(site.level.getBlockState(site.at(piston.east(2))).is(Blocks.GOLD_BLOCK),
                    "What was pushed is lost: " + site.level.getBlockState(site.at(piston.east(2))));
        }).thenEnd();
    }

    /** The first change is saved while the second one is written: the file is about the second one. */
    @GameTest(maxTicks = 100000)
    public void theHistoryStaysOpenWhileItIsWritten(GameTestHelper helper) {
        Site site = new Site(helper);
        Viewer viewer = site.viewer;
        AtomicReference<Boolean> wasClosed = new AtomicReference<>(false);
        AtomicReference<Long> applied = new AtomicReference<>();
        AtomicReference<Works.Done> first = new AtomicReference<>();
        site.then(() -> viewer.edit(Edit.move(BY, false))).thenRequest(Order.Kind.APPLY).then(() -> {
            // It is told to the disk only once the second one is written
            int number = last(site, site.works());
            Works.Done done = site.works().unsaved.remove(number);
            first.set(done == null ? site.works().saving.remove(number).done() : done);
            applied.set(System.nanoTime());
        }).thenWait("the game to save again", () -> System.nanoTime() - applied.get() > NANOS_BETWEEN_SAVES)
                .then(() -> {
                    viewer.can(() -> site.works().request(viewer.player, Order.Kind.UNDO, null));
                    site.slowDown();
                }).thenWait("some blocks", site::isWriting)
                .then(() -> site.works().unsaved.put(last(site, site.works()), first.get())).thenWait("work", () -> {
                    if (site.isWriting() && !Files.exists(ApplyGameTest.file(helper, last(site, site.works()), true)))
                        wasClosed.set(true);
                    return !site.works().isBusy(viewer.player);
                }).then(() -> {
                    site.isMoved(false);
                    helper.assertFalse(wasClosed.get(), "A crash would have left half of it");
                }).thenWait("save", () -> !Files.exists(ApplyGameTest.file(helper, last(site, site.works()), true)))
                .thenEnd();
    }

    @GameTest(maxTicks = 8000)
    public void whoeverComesSecondIsRefused(GameTestHelper helper) {
        Site site = new Site(helper);
        Viewer viewer = site.viewer;
        AtomicReference<Viewer> other = new AtomicReference<>();
        site.then(() -> viewer.edit(Edit.move(BY, false))).thenRequest(Order.Kind.APPLY).then(() -> {
            other.set(Viewer.builder(helper));
            // Who may undo what others did
            site.level.getServer().getPlayerList().op(other.get().player.nameAndId(),
                    Optional.of(LevelBasedPermissionSet.OWNER), Optional.empty());
            viewer.can(() -> site.works().request(viewer.player, Order.Kind.UNDO, null));
            other.get().can(() -> site.works().request(other.get().player, Order.Kind.UNDO, last(site, site.works())));
        }).thenWait("work", () -> !site.works().isBusy(viewer.player) && !site.works().isBusy(other.get().player))
                .then(() -> {
                    site.isMoved(false);
                    helper.assertTrue(other.get().told().contains("cromlech.refusal.changed_while_waiting"),
                            "Told: " + other.get().told());
                    helper.assertTrue(site.works().history().get(last(site, site.works())).isUndone(), "Redone");
                    Viewer.leave(other.get());
                }).thenEnd();
    }

    @GameTest(maxTicks = 8000)
    public void aSmallChangeStaysOutOfALargeOne(GameTestHelper helper) {
        Site site = new Site(helper);
        Viewer viewer = site.viewer;
        BlockPos near = new BlockPos(SIDE + 1, 0, 0);
        site.then(() -> {
            site.set(near, Blocks.STONE.defaultBlockState());
            viewer.edit(Edit.move(BY, false));
            viewer.can(() -> site.works().request(viewer.player, Order.Kind.APPLY, null));
        }).thenWait("some blocks", () -> {
            site.slowDown();
            return site.isWriting();
        }).then(() -> {
            Viewer other = Viewer.builder(helper);
            other.can(() -> other.workshop().create(other.actor(), null, site.level.dimension()));
            other.edit(Edit.addPoint(site.at(near), site.level.dimension()));
            other.edit(Edit.addPoint(site.at(near.above()), site.level.dimension()));
            other.edit(Edit.move(new BlockPos(2, 0, 0), false));
            other.cannot("busy", () -> site.works().request(other.player, Order.Kind.APPLY, null));
            Viewer.leave(other);
        }).thenWait("work", () -> !site.works().isBusy(viewer.player)).then(() -> site.isMoved(true)).thenEnd();
    }

    @GameTest(maxTicks = 8000)
    public void whatChangesSinceItWasShownIsShownAgain(GameTestHelper helper) {
        Site site = new Site(helper);
        Viewer viewer = site.viewer;
        site.then(() -> {
            viewer.edit(Edit.move(BY, false));
            site.look(PreviewMode.AFTER);
        }).thenWait("preview", site::isShown).then(() -> {
            site.set(WALL, Blocks.GOLD_BLOCK.defaultBlockState());
            viewer.forgetPackets();
        }).thenRequest(Order.Kind.APPLY).then(() -> {
            site.isMoved(false);
            helper.assertTrue(viewer.told().contains("cromlech.refusal.changed_since_shown"), "Told: " + viewer.told());
        }).thenWait("preview", site::isShown)
                .then(() -> helper.assertTrue(site.sees(WALL.offset(BY)).is(Blocks.GOLD_BLOCK),
                        "Sees " + site.sees(WALL.offset(BY))))
                .thenRequest(Order.Kind.APPLY).then(() -> site.isMoved(true)).thenEnd();
    }

    @GameTest(maxTicks = 8000)
    public void whatChangesWhileItWaitsIsRefused(GameTestHelper helper) {
        Site site = new Site(helper);
        Viewer viewer = site.viewer;
        AtomicReference<Viewer> guest = new AtomicReference<>();
        site.then(() -> {
            guest.set(Viewer.visitor(helper, GameType.SURVIVAL));
            guest.get().standAt(Vec3.atBottomCenterOf(site.at(new BlockPos(10, 1, 10))));
            viewer.edit(Edit.move(BY, false));
        }).thenRequest(Order.Kind.APPLY).then(() -> {
            site.isMoved(false);
            site.set(CHEST.offset(BY).below(), Blocks.CHEST.defaultBlockState());
            ((Container) site.level.getBlockEntity(site.at(CHEST.offset(BY).below()))).setItem(0,
                    new ItemStack(Items.DIAMOND));
            guest.get().standAt(Vec3.atBottomCenterOf(site.at(new BlockPos(-4, 1, 0))));
        }).thenWait("turn", () -> site.works().isBusy(viewer.player))
                .thenWait("work", () -> !site.works().isBusy(viewer.player)).then(() -> {
                    site.isMoved(false);
                    helper.assertTrue(viewer.told().contains("cromlech.refusal.changed_while_waiting"),
                            "Told: " + viewer.told());
                    Viewer.leave(guest.get());
                }).thenEnd();
    }

    /** Its file is there: the next start would do it anyway. */
    @GameTest(maxTicks = 8000)
    public void aServerWhichStopsWhileItIsSavedFinishesToo(GameTestHelper helper) {
        Site site = new Site(helper);
        Viewer viewer = site.viewer;
        AtomicReference<Job> job = new AtomicReference<>();
        site.then(() -> {
            viewer.edit(Edit.move(BY, false));
            viewer.can(() -> site.works().request(viewer.player, Order.Kind.APPLY, null));
            job.set(site.works().jobs.getLast());
        }).thenWait("save", () -> job.get().isSavedOrWritten()).then(() -> {
            helper.assertFalse(job.get().isWriting(), "Too late for this test");
            job.get().finish();
            site.works().jobs.remove(job.get());
            site.isMoved(true);
            helper.assertFalse(Frozen.holds(site.level, site.from), "Still frozen");
        }).thenEnd();
    }

    /** Whoever is worked out meanwhile may wait for the server, which waits for the file when it stops. */
    @GameTest(maxTicks = 8000)
    public void aChangeIsSavedWhileAnotherOneIsWorkedOut(GameTestHelper helper) {
        Site site = new Site(helper);
        Viewer viewer = site.viewer;
        AtomicReference<Job> job = new AtomicReference<>();
        CountDownLatch written = new CountDownLatch(1);
        AtomicBoolean gaveUp = new AtomicBoolean();
        site.then(() -> {
            viewer.edit(Edit.move(BY, false));
            viewer.can(() -> site.works().request(viewer.player, Order.Kind.APPLY, null));
            job.set(site.works().jobs.getLast());
        }).thenWait("turn", () -> job.get().frozen != null).then(() -> Study.WORKS.execute(() -> {
            try {
                // Not for ever: the other tests need this thread too
                gaveUp.set(!written.await(SECONDS_OF_ANOTHER_ONE, TimeUnit.SECONDS));
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
        })).thenWait("some blocks", () -> job.get().isWriting()).then(() -> {
            written.countDown();
            helper.assertFalse(gaveUp.get(), "It was saved after the other one");
        }).thenWait("work", () -> !site.works().isBusy(viewer.player)).then(() -> site.isMoved(true)).thenEnd();
    }

    @GameTest(maxTicks = 4000)
    public void whoeverLeftHoldsNobodyUp(GameTestHelper helper) {
        Site site = new Site(helper);
        site.then(() -> {
            for (int i = 0; i < 4; i++) {
                Viewer gone = Viewer.builder(helper);
                gone.can(() -> gone.workshop().create(gone.actor(), null, site.level.dimension()));
                gone.edit(Edit.addPoint(site.from, site.level.dimension()));
                gone.edit(Edit.addPoint(site.at(new BlockPos(SIDE - 1, SIDE - 1, SIDE - 1)), site.level.dimension()));
                gone.workshop().tickStudies();
                // Without a word, unlike whoever closes their game
                Viewer.leave(gone);
            }
            site.viewer.edit(Edit.move(BY, false));
            site.look(PreviewMode.AFTER);
        }).thenWait("preview", site::isShown)
                .then(() -> helper.assertTrue(Previews.isCovered(site.viewer.player), "Nothing is shown")).thenEnd();
    }

    @GameTest(maxTicks = 4000)
    public void nobodyKeepsAChestOpen(GameTestHelper helper) {
        Site site = new Site(helper);
        Viewer viewer = site.viewer;
        site.then(() -> {
            site.set(CHEST, Blocks.CHEST.defaultBlockState());
            viewer.edit(Edit.move(BY, false));
            viewer.standAt(Vec3.atBottomCenterOf(site.at(CHEST.west(5))));
            viewer.can(() -> site.works().request(viewer.player, Order.Kind.APPLY, null));
            viewer.player.openMenu((ChestBlockEntity) site.level.getBlockEntity(site.at(CHEST)));
            helper.assertTrue(viewer.player.containerMenu != viewer.player.inventoryMenu, "It is not open");
        }).thenWait("stillness", () -> Frozen.holds(site.level, site.at(CHEST)))
                .then(() -> helper.assertTrue(
                        viewer.player.containerMenu == viewer.player.inventoryMenu && !site.isWriting(), "Still open"))
                .thenWait("work", () -> !site.works().isBusy(viewer.player)).then(() -> site.isMoved(true)).thenEnd();
    }

    /** Breaks when the mod reads it, but not when the game saves the world. */
    private static final class Unreadable extends ChestBlockEntity {
        private Unreadable(BlockPos pos, BlockState state) {
            super(pos, state);
        }

        @Override
        protected void saveAdditional(ValueOutput output) {
            if (StackWalker.getInstance()
                    .walk(calls -> calls.anyMatch(call -> call.getClassName().equals(Content.class.getName()))))
                throw new IllegalStateException("On purpose");
            super.saveAdditional(output);
        }
    }

    @GameTest(maxTicks = 4000)
    public void whatCannotBeReadIsOnlyARefusal(GameTestHelper helper) {
        Site site = new Site(helper);
        Viewer viewer = site.viewer;
        site.then(() -> {
            site.set(CHEST, Blocks.CHEST.defaultBlockState());
            site.level.setBlockEntity(new Unreadable(site.at(CHEST), Blocks.CHEST.defaultBlockState()));
            viewer.edit(Edit.move(BY, false));
            site.look(PreviewMode.AFTER);
        }).thenWait("preview", site::isShown).then(() -> {
            helper.assertTrue(viewer.told().contains("cromlech.refusal.defect"), "Told: " + viewer.told());
            helper.assertFalse(Previews.isCovered(viewer.player), "Some of it is shown");
            viewer.forgetPackets();
        }).thenRequest(Order.Kind.APPLY).then(() -> {
            helper.assertTrue(viewer.told().contains("cromlech.refusal.defect"), "Told: " + viewer.told());
            helper.assertFalse(Frozen.holds(site.level, site.from), "Stopped for ever");
            site.isMoved(false);
            site.set(CHEST, Blocks.AIR.defaultBlockState());
        }).thenRequest(Order.Kind.APPLY).then(() -> site.isMoved(true)).thenEnd();
    }

    @GameTest(maxTicks = 1000)
    public void aDefectAtTheEndIsOnlyARefusal(GameTestHelper helper) {
        AtomicReference<Refusal> told = new AtomicReference<>();
        Study<Integer> study = new Study<>(Study.LOOKS, helper.getLevel(), 0, chunk -> {
        }, scene -> 1, one -> {
            throw new IllegalStateException("On purpose");
        }, told::set);
        helper.startSequence()
                .thenWaitUntil(
                        () -> helper.assertTrue(study.tick(1, System.nanoTime()), "Still waiting for the other thread"))
                .thenExecute(() -> helper.assertTrue(
                        told.get() != null && told.get().getMessage().equals(new Refusal("defect").getMessage()),
                        "Told: " + told.get()))
                .thenSucceed();
    }

    @GameTest(maxTicks = 4000)
    public void nobodyIsCaughtInside(GameTestHelper helper) {
        Site site = new Site(helper);
        Viewer viewer = site.viewer;
        AtomicReference<Viewer> guest = new AtomicReference<>();
        Vec3 inside = Vec3.atBottomCenterOf(new BlockPos(10, 1, 10));
        site.then(() -> {
            guest.set(Viewer.visitor(helper, GameType.SURVIVAL));
            guest.get().standAt(inside.add(Vec3.atLowerCornerOf(site.from)));
            viewer.edit(Edit.move(BY, false));
        }).thenRequest(Order.Kind.APPLY).then(() -> {
            site.isMoved(false);
            helper.assertTrue(guest.get().told().contains("cromlech.work.step_out"), "Not told");
            guest.get().standAt(inside.add(Vec3.atLowerCornerOf(site.from.offset(BY))));
        });
        site.sequence.thenIdle(10);
        site.then(() -> {
            site.isMoved(false);
            guest.get().standAt(Vec3.atBottomCenterOf(site.at(new BlockPos(-4, 1, 0))));
        }).thenWait("turn", () -> site.works().isBusy(viewer.player)).then(site::slowDown)
                .thenWait("start", () -> site.isWriting()).then(() -> {
                    // Comes in while the blocks change
                    guest.get().standAt(inside.add(Vec3.atLowerCornerOf(site.from.offset(BY))));
                }).thenWait("work", () -> !site.works().isBusy(viewer.player)).then(() -> {
                    site.isMoved(true);
                    helper.assertTrue(
                            guest.get().player.position()
                                    .closerThan(Vec3.atBottomCenterOf(site.at(new BlockPos(-4, 1, 0))), 2),
                            "Caught at " + guest.get().player.position().subtract(Vec3.atLowerCornerOf(site.from)));
                    Viewer.leave(guest.get());
                }).thenEnd();
    }

    @GameTest(maxTicks = 4000)
    public void whatIsLostIsAskedFirst(GameTestHelper helper) {
        Site site = new Site(helper);
        Viewer viewer = site.viewer;
        site.then(() -> {
            site.set(CHEST.offset(BY).below(), Blocks.CHEST.defaultBlockState());
            ((Container) site.level.getBlockEntity(site.at(CHEST.offset(BY).below()))).setItem(0,
                    new ItemStack(Items.DIAMOND));
            viewer.edit(Edit.move(BY, false));
        }).thenRequest(Order.Kind.APPLY).then(() -> {
            site.isMoved(false);
            helper.assertTrue(site.works().isAsked(viewer.player), "Not asked");
            helper.assertTrue(viewer.packets().stream().anyMatch(ClientboundShowDialogPacket.class::isInstance),
                    "No window to answer");
            helper.assertFalse(Frozen.holds(site.level, site.from), "Still frozen");
            // Something else to regret since
            site.set(CHEST.offset(BY).below().east(), Blocks.BARREL.defaultBlockState());
            ((Container) site.level.getBlockEntity(site.at(CHEST.offset(BY).below().east()))).setItem(0,
                    new ItemStack(Items.DIAMOND));
            viewer.can(() -> site.works().confirm(viewer.player));
        }).thenWait("work", () -> !site.works().isBusy(viewer.player)).then(() -> {
            site.isMoved(false);
            helper.assertTrue(site.works().isAsked(viewer.player), "Not asked again");
            viewer.can(() -> site.works().confirm(viewer.player));
        }).thenWait("work", () -> !site.works().isBusy(viewer.player)).then(() -> site.isMoved(true)).thenEnd();
    }

    @GameTest(maxTicks = 4000)
    public void aLargeReportComesLater(GameTestHelper helper) {
        Site site = new Site(helper);
        Viewer viewer = site.viewer;
        site.then(() -> {
            viewer.edit(Edit.move(BY, false));
            helper.assertTrue(viewer.can(() -> site.works().look(viewer.player)) == null, "Told at once");
        }).thenWait("report", () -> !site.works().isBusy(viewer.player)).then(() -> {
            helper.assertTrue(site.works().isAsked(viewer.player), "It cannot be confirmed");
            helper.assertTrue(viewer.packets().stream().anyMatch(ClientboundShowDialogPacket.class::isInstance),
                    "No window");
            site.isMoved(false);
        }).thenEnd();
    }

    @GameTest(maxTicks = 4000)
    public void aLargeChangeIsGivenUp(GameTestHelper helper) {
        Site site = new Site(helper);
        Viewer viewer = site.viewer;
        site.then(() -> {
            viewer.edit(Edit.move(BY, false));
            viewer.can(() -> site.works().request(viewer.player, Order.Kind.APPLY, null));
            helper.assertTrue(site.works().cancel(viewer.player) != null, "Nothing to cancel");
            helper.assertFalse(site.works().isBusy(viewer.player), "Still there");
            viewer.can(() -> site.works().request(viewer.player, Order.Kind.APPLY, null));
            // The rights are gone before it starts
            viewer.deop();
        }).thenWait("work", () -> !site.works().isBusy(viewer.player)).then(() -> {
            site.isMoved(false);
            helper.assertTrue(viewer.told().contains("cromlech.refusal.not_allowed"), "Told: " + viewer.told());
            helper.assertFalse(Frozen.holds(site.level, site.from), "Still frozen");
            viewer.op();
        }).thenEnd();
    }

    /** Worked out for a while, and done again later: the permission may be gone each time. */
    @GameTest(maxTicks = 8000)
    public void aLargeCopyNeedsItsOwnPermission(GameTestHelper helper) {
        Site site = new Site(helper);
        Viewer viewer = site.viewer;
        site.then(() -> {
            // With the air above it: less than this is undone and done again in one tick
            viewer.edit(Edit.addPoint(site.at(new BlockPos(0, SIDE + ROOM, 0)), site.level.dimension()));
            viewer.edit(Edit.move(BY, true));
            viewer.decide(ApplyGameTest.COPY, false);
            viewer.cannot("copy_not_allowed", () -> site.works().request(viewer.player, Order.Kind.APPLY, null));
            helper.assertFalse(site.works().isBusy(viewer.player), "Worked out for nothing");
            viewer.decide(ApplyGameTest.COPY, true);
            viewer.can(() -> site.works().request(viewer.player, Order.Kind.APPLY, null));
            viewer.decide(ApplyGameTest.COPY, false);
        }).thenWait("work", () -> !site.works().isBusy(viewer.player)).then(() -> {
            site.isMoved(false);
            toldNotToCopy(site);
            helper.assertFalse(Frozen.holds(site.level, site.from.offset(BY)), "Still frozen");
            viewer.decide(ApplyGameTest.COPY, true);
        }).thenRequest(Order.Kind.APPLY).then(() -> {
            helper.assertTrue(site.isWhole(BlockPos.ZERO) && site.isWhole(BY), "Not copied: " + viewer.told());
            viewer.decide(ApplyGameTest.COPY, false);
        }).thenRequest(Order.Kind.UNDO).then(() -> {
            site.isMoved(false);
            viewer.forgetPackets();
            viewer.decide(ApplyGameTest.COPY, true);
            helper.assertTrue(viewer.can(() -> site.works().request(viewer.player, Order.Kind.REDO, null))
                    .outcome() == Works.Outcome.STARTED, "Done at once");
            viewer.decide(ApplyGameTest.COPY, false);
        }).thenWait("work", () -> !site.works().isBusy(viewer.player)).then(() -> {
            site.isMoved(false);
            toldNotToCopy(site);
        }).thenEnd();
    }

    @GameTest(maxTicks = 8000)
    public void aLargeCopyWhichWaitsNeedsItsPermissionStill(GameTestHelper helper) {
        Site site = new Site(helper);
        Viewer viewer = site.viewer;
        AtomicReference<Viewer> guest = new AtomicReference<>();
        site.then(() -> {
            guest.set(Viewer.visitor(helper, GameType.SURVIVAL));
            guest.get().standAt(Vec3.atBottomCenterOf(site.at(new BlockPos(10, 1, 10)).offset(BY)));
            viewer.edit(Edit.move(BY, true));
        }).thenRequest(Order.Kind.APPLY).then(() -> {
            site.isMoved(false);
            helper.assertTrue(guest.get().told().contains("cromlech.work.step_out"), "It does not wait");
            viewer.decide(ApplyGameTest.COPY, false);
            guest.get().standAt(Vec3.atBottomCenterOf(site.at(new BlockPos(-4, 1, 0))));
        }).thenWait("refusal", () -> viewer.told().contains("cromlech.refusal.copy_not_allowed")).then(() -> {
            site.isMoved(false);
            helper.assertFalse(site.works().isBusy(viewer.player), "Still there");
            Viewer.leave(guest.get());
        }).thenEnd();
    }

    @GameTest(maxTicks = 4000)
    public void aLargeReportTellsThatCopyingIsNotAllowed(GameTestHelper helper) {
        Site site = new Site(helper);
        Viewer viewer = site.viewer;
        site.then(() -> {
            viewer.edit(Edit.move(BY, true));
            viewer.decide(ApplyGameTest.COPY, false);
            helper.assertTrue(viewer.can(() -> site.works().look(viewer.player)) == null, "Told at once");
        }).thenWait("report", () -> !site.works().isBusy(viewer.player)).then(() -> {
            helper.assertTrue(viewer.reads().contains("cromlech.refusal.copy_not_allowed"), "Reads " + viewer.reads());
            helper.assertFalse(site.works().isAsked(viewer.player), "It can be confirmed");
        }).thenEnd();
    }

    private static void toldNotToCopy(Site site) {
        site.helper.assertTrue(site.viewer.told().contains("cromlech.refusal.copy_not_allowed"),
                "Told: " + site.viewer.told());
    }

    // --- When it is cut

    /** The server is killed after some blocks: the next start writes them all, whatever the disk has. */
    @GameTest(maxTicks = 20000)
    public void aCrashInTheMiddleIsFinished(GameTestHelper helper) {
        cutInTheMiddle(new Site(helper), List.of(1, 2, 9, 20), (site, works) -> {
            int number = last(site, works);
            works.jobs.forEach(job -> job.frozen.melt());
            works.jobs.clear();
            Stage5GameTest.start(site.viewer, number);
        });
    }

    /** The server stops as it should: it finishes first. */
    @GameTest(maxTicks = 20000)
    public void aServerWhichStopsFinishesFirst(GameTestHelper helper) {
        cutInTheMiddle(new Site(helper), List.of(5), (site, works) -> works.close());
    }

    /** A block which cannot be written: everything is as it was. */
    @GameTest(maxTicks = 20000)
    public void aFailureInTheMiddleIsPutBack(GameTestHelper helper) {
        Site site = new Site(helper);
        AtomicReference<Works> works = new AtomicReference<>();
        site.then(() -> {
            site.set(CHEST, Blocks.CHEST.defaultBlockState());
            ((Container) site.level.getBlockEntity(site.at(CHEST))).setItem(5, new ItemStack(Items.DIAMOND, 7));
            site.remember();
            works.set(cutWorks(site));
        }).thenWait("some blocks", () -> isWritingAfterTick(works.get())).then(() -> {
            int number = last(site, works.get());
            Job job = works.get().jobs.getFirst();
            Works.Numbered numbered = job.numbered;
            job.writing = new Writing(ApplyGameTest.failing(numbered.order()), numbered.saved().entry().step(),
                    numbered.chunks());
            for (int i = 0; i < 500 && !works.get().jobs.isEmpty(); i++)
                works.get().tick();
            site.isAsBefore();
            helper.assertTrue(works.get().jobs.isEmpty(), "Still there");
            helper.assertTrue(works.get().history().get(number) == null, "Still in the history");
            helper.assertFalse(Frozen.holds(site.level, site.from), "Still frozen");
            helper.assertTrue(site.viewer.told().contains("cromlech.refusal.failed"), "Told: " + site.viewer.told());
        }).thenEnd();
    }

    static int last(Site site, Works works) {
        return works.history().all().stream().filter(entry -> entry.owner().equals(site.viewer.player.getUUID()))
                .mapToInt(Entry::number).max()
                // Any other exception stops the server, with all the tests
                .orElseThrow(() -> site.helper.assertionException("Nothing was done, told " + site.viewer.told()));
    }

    /** Its own, which only the test makes go on, a few blocks at each tick. */
    static Works cutWorks(Site site) {
        Works works = new Works(site.viewer.workshop(), site.level.getServer());
        works.cut.clear();
        // Not the numbers of the one of the server, which works at the same time
        Project project = site.viewer.can(() -> site.viewer.workshop().current(site.viewer.actor()));
        numbers += 10;
        works.history().put(new Entry(numbers, 1, UUID.randomUUID(), "Nobody", 0, false, 1, project, project, 0));
        site.viewer.edit(Edit.move(BY, false));
        site.viewer.can(() -> works.request(site.viewer.player, Order.Kind.APPLY, null));
        works.jobs.getFirst().nanosToWrite = 0;
        return works;
    }

    /** One more tick. Whether the next one writes the first blocks. */
    static boolean isWritingAfterTick(Works works) {
        works.tick();
        return !works.jobs.isEmpty() && works.jobs.getFirst().isWriting();
    }

    private static void cutInTheMiddle(Site site, List<Integer> after, BiConsumer<Site, Works> cut) {
        site.then(site::startMachine);
        for (int slices : after) {
            AtomicReference<Works> works = new AtomicReference<>();
            site.then(() -> works.set(cutWorks(site))).thenWait("some blocks", () -> isWritingAfterTick(works.get()))
                    .then(() -> {
                        for (int i = 0; i < slices; i++)
                            works.get().tick();
                        site.helper.assertFalse(site.isWhole(BlockPos.ZERO) || site.isWhole(BY), "Not in the middle");
                        cut.accept(site, works.get());
                        site.isMoved(true);
                        site.helper.assertTrue(site.isWhole(BY), "Not whole");
                        site.helper.assertTrue(site.diamonds(BY) == DIAMONDS && site.diamonds(BlockPos.ZERO) == 0,
                                site.diamonds(BY) + " diamonds there");
                        site.helper.assertFalse(Frozen.holds(site.level, site.from), "Still frozen");
                        // Back by hand, for the next one
                        site.clear();
                        site.build();
                        site.startMachine();
                    });
        }
        site.thenEnd();
    }
}
