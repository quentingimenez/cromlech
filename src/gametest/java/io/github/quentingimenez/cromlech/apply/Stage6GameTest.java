/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.gametest.Viewer;
import io.github.quentingimenez.cromlech.mixin.ChunkMapAccessor;
import io.github.quentingimenez.cromlech.operation.Edit;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.Mark;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.minecart.MinecartFurnace;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.ComparatorBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.storage.SimpleRegionStorage;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** What an audit of the machines which are moved, copied and undone found. */
public class Stage6GameTest {
    /** Played by themselves: the tests share one history, which only keeps the last changes. */
    static final String APART = "cromlech-gametest:apart";
    private static final BlockPos FLOOR = new BlockPos(1, 1, 1);
    private static final BlockPos LAST = new BlockPos(3, 3, 3);
    private static final BlockPos BY = new BlockPos(4, 0, 0);

    private static void floor(GameTestHelper helper) {
        BlockPos.betweenClosed(FLOOR, new BlockPos(LAST.getX(), 1, LAST.getZ()))
                .forEach(pos -> put(helper, pos, Blocks.STONE.defaultBlockState()));
    }

    private static void put(GameTestHelper helper, BlockPos pos, BlockState state) {
        helper.getLevel().setBlock(helper.absolutePos(pos), state,
                Block.UPDATE_SKIP_ALL_SIDEEFFECTS | Block.UPDATE_CLIENTS);
    }

    private static Viewer choose(GameTestHelper helper, Edit... edits) {
        Viewer viewer = Viewer.builder(helper);
        viewer.standAt(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 1, 7))));
        viewer.box(FLOOR, LAST);
        for (Edit edit : edits)
            viewer.edit(edit);
        return viewer;
    }

    private static Order carryOut(Viewer viewer, Order.Kind kind) {
        Works works = viewer.workshop().works();
        Works.Answer answer = viewer.can(() -> works.request(viewer.player, kind, null));
        if (answer.outcome() == Works.Outcome.ASKED)
            answer = viewer.can(() -> works.confirm(viewer.player));
        viewer.helper.assertTrue(answer.outcome() == Works.Outcome.DONE, kind + " is " + answer.outcome());
        return answer.order();
    }

    private static AABB around(GameTestHelper helper) {
        return new AABB(helper.absolutePos(BlockPos.ZERO)).expandTowards(8, 8, 8).inflate(1);
    }

    private static int onTheGround(GameTestHelper helper, Item item) {
        return onTheGround(helper, item, around(helper));
    }

    private static int onTheGround(GameTestHelper helper, Item item, AABB box) {
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, box, one -> one.getItem().is(item)).stream()
                .mapToInt(one -> one.getItem().getCount()).sum();
    }

    /** In all the carts and boats. */
    private static int carried(GameTestHelper helper) {
        return carried(helper, around(helper));
    }

    private static int carried(GameTestHelper helper, AABB box) {
        return helper.getLevel().getEntities((Entity) null, box, Container.class::isInstance).stream()
                .mapToInt(one -> ((Container) one).countItem(Items.DIAMOND)).sum();
    }

    private static void leave(Viewer viewer) {
        leave(viewer, around(viewer.helper));
    }

    private static void leave(Viewer viewer, AABB box) {
        viewer.helper.getLevel().getEntities((Entity) null, box, one -> one != viewer.player)
                .forEach(one -> one.remove(Entity.RemovalReason.CHANGED_DIMENSION));
        Viewer.leave(viewer);
        viewer.helper.succeed();
    }

    // --- What goes along

    /** The game empties a cart on the ground when it goes away. */
    @GameTest(environment = APART)
    public void cartsAndBoatsSpillNothing(GameTestHelper helper) {
        floor(helper);
        for (Entity full : List.of(helper.spawn(EntityTypes.CHEST_MINECART, new BlockPos(1, 2, 1)),
                helper.spawn(EntityTypes.HOPPER_MINECART, new BlockPos(3, 2, 1)),
                helper.spawn(EntityTypes.OAK_CHEST_BOAT, new BlockPos(2, 2, 3))))
            ((Container) full).setItem(0, new ItemStack(Items.DIAMOND, 9));
        Viewer viewer = choose(helper, Edit.move(BY, false));
        for (Order.Kind kind : List.of(Order.Kind.APPLY, Order.Kind.UNDO, Order.Kind.REDO)) {
            carryOut(viewer, kind);
            helper.assertTrue(carried(helper) == 27 && onTheGround(helper, Items.DIAMOND) == 0, kind + ": "
                    + carried(helper) + " carried, " + onTheGround(helper, Items.DIAMOND) + " on the ground");
        }
        leave(viewer);
    }

    /** It goes away with what was put in it, and comes back with it. */
    @GameTest(environment = APART)
    public void aCopiedCartIsNotFullTwice(GameTestHelper helper) {
        floor(helper);
        helper.spawn(EntityTypes.CHEST_MINECART, new BlockPos(2, 2, 2));
        Viewer viewer = choose(helper, Edit.move(BY, true));
        carryOut(viewer, Order.Kind.APPLY);
        for (Entity cart : helper.getLevel().getEntities((Entity) null,
                new AABB(helper.absolutePos(new BlockPos(6, 2, 2))), Container.class::isInstance))
            ((Container) cart).setItem(0, new ItemStack(Items.DIAMOND, 9));
        helper.assertTrue(carried(helper) == 9, "No copy to fill");
        helper.assertTrue(carryOut(viewer, Order.Kind.UNDO).report().lost().size() == 1, "Not told");
        int left = carried(helper) + onTheGround(helper, Items.DIAMOND);
        helper.assertTrue(left == 0, "Told as lost, but " + left + " are there");
        carryOut(viewer, Order.Kind.REDO);
        int back = carried(helper) + onTheGround(helper, Items.DIAMOND);
        helper.assertTrue(back == 9, back + " once done again");
        leave(viewer);
    }

    /** The disk still has a full cart where it was: it goes away without what it holds. */
    @GameTest(environment = APART, maxTicks = 4000)
    public void aCrashDoesNotSpillACart(GameTestHelper helper) {
        BlockPos from = Stage5GameTest.apart();
        Stage5GameTest.whenLoaded(helper, from, () -> {
            ServerLevel level = helper.getLevel();
            AABB box = new AABB(helper.absolutePos(from)).inflate(8);
            helper.setBlock(from, Blocks.STONE);
            Entity cart = helper.spawn(EntityTypes.CHEST_MINECART, from.above());
            ((Container) cart).setItem(0, new ItemStack(Items.DIAMOND, 9));
            Viewer viewer = Viewer.builder(helper);
            viewer.standAt(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 1, 7))));
            viewer.box(from, from.above());
            viewer.edit(Edit.move(BY, false));
            Order order = carryOut(viewer, Order.Kind.APPLY);
            level.getEntity(cart.getUUID()).remove(Entity.RemovalReason.CHANGED_DIMENSION);
            order.decorations().getFirst().putBack(level);
            Stage5GameTest.start(viewer, order.number());
            helper.assertTrue(
                    level.getEntity(cart.getUUID()).blockPosition().equals(helper.absolutePos(from.above().offset(BY))),
                    "Not finished");
            helper.assertTrue(carried(helper, box) == 9 && onTheGround(helper, Items.DIAMOND, box) == 0,
                    carried(helper, box) + " carried, " + onTheGround(helper, Items.DIAMOND, box) + " on the ground");
            leave(viewer, box);
        });
    }

    /** Broken before the undo, and the disk still has it: what it held was taken already. */
    @GameTest(environment = APART, maxTicks = 4000)
    public void aCrashDoesNotSpillABrokenCart(GameTestHelper helper) {
        BlockPos from = Stage5GameTest.apart();
        Stage5GameTest.whenLoaded(helper, from, () -> {
            ServerLevel level = helper.getLevel();
            AABB box = new AABB(helper.absolutePos(from)).inflate(8);
            helper.setBlock(from, Blocks.STONE);
            Entity cart = helper.spawn(EntityTypes.CHEST_MINECART, from.above());
            ((Container) cart).setItem(0, new ItemStack(Items.DIAMOND, 9));
            Viewer viewer = Viewer.builder(helper);
            viewer.standAt(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 1, 7))));
            viewer.box(from, from.above());
            viewer.edit(Edit.move(BY, false));
            Order order = carryOut(viewer, Order.Kind.APPLY);
            level.getEntity(cart.getUUID()).remove(Entity.RemovalReason.CHANGED_DIMENSION);
            carryOut(viewer, Order.Kind.UNDO);
            order.decorations().getFirst().putBack(level);
            helper.assertTrue(carried(helper, box) == 9, "Not on the disk");
            Stage5GameTest.start(viewer, order.number());
            helper.assertTrue(carried(helper, box) == 0 && onTheGround(helper, Items.DIAMOND, box) == 0,
                    carried(helper, box) + " carried, " + onTheGround(helper, Items.DIAMOND, box) + " on the ground");
            leave(viewer, box);
        });
    }

    @GameTest(environment = APART)
    public void aBoatKeepsItsLead(GameTestHelper helper) {
        leashed(helper, false);
    }

    @GameTest(environment = APART)
    public void aCopiedBoatHasNoLead(GameTestHelper helper) {
        leashed(helper, true);
    }

    private static void leashed(GameTestHelper helper, boolean isCopy) {
        floor(helper);
        ServerLevel level = helper.getLevel();
        BlockPos fence = new BlockPos(2, 1, 5);
        put(helper, fence, Blocks.OAK_FENCE.defaultBlockState());
        Entity boat = helper.spawn(EntityTypes.OAK_BOAT, new BlockPos(2, 2, 2));
        ((Leashable) boat).setLeashedTo(LeashFenceKnotEntity.getOrCreateKnot(level, helper.absolutePos(fence)), true);
        Viewer viewer = choose(helper, Edit.move(BY, isCopy));
        Order order = carryOut(viewer, Order.Kind.APPLY);
        helper.assertTrue(onTheGround(helper, Items.LEAD) == 0, "A lead fell");
        Entity there = level.getEntity(order.decorations().getFirst().id());
        helper.assertTrue(((Leashable) there).mayBeLeashed() != isCopy, "Leashed: " + !isCopy + " is wrong");
        leave(viewer);
    }

    /** Somebody climbed in since: taken away under them, it would come back with another one like them. */
    @GameTest(environment = APART)
    public void whoeverClimbedInIsNotDoubled(GameTestHelper helper) {
        floor(helper);
        ServerLevel level = helper.getLevel();
        Entity boat = helper.spawn(EntityTypes.OAK_BOAT, new BlockPos(2, 2, 2));
        Viewer viewer = choose(helper, Edit.move(BY, false));
        carryOut(viewer, Order.Kind.APPLY);
        Pig pig = helper.spawn(EntityTypes.PIG, new BlockPos(6, 2, 2));
        helper.assertTrue(pig.startRiding(level.getEntity(boat.getUUID()), true, true), "Not in the boat");
        Report told = carryOut(viewer, Order.Kind.UNDO).report();
        helper.assertTrue(told.left().equals(List.of(Content.cell(helper.absolutePos(new BlockPos(6, 2, 2))))),
                "Left: " + told.left());
        Entity now = level.getEntity(boat.getUUID());
        helper.assertTrue(now != null && level.getEntity(pig.getUUID()) == pig, "Gone");
        helper.assertTrue(now.getPassengers().equals(List.of(pig)) && pig.getVehicle() == now,
                "In the boat: " + now.getPassengers() + ", the pig is in " + pig.getVehicle());
        helper.assertTrue(now.blockPosition().equals(helper.absolutePos(new BlockPos(6, 2, 2))), "The boat moved");
        leave(viewer);
    }

    @GameTest(environment = APART)
    public void furnaceCartsPushTheRightWay(GameTestHelper helper) {
        floor(helper);
        MinecartFurnace cart = helper.spawn(EntityTypes.FURNACE_MINECART, new BlockPos(2, 2, 2));
        cart.push = new Vec3(1, 0, 0);
        Viewer viewer = choose(helper, Edit.move(BY, false), Edit.turn(1));
        carryOut(viewer, Order.Kind.APPLY);
        Vec3 push = ((MinecartFurnace) helper.getLevel().getEntity(cart.getUUID())).push;
        helper.assertTrue(push.closerThan(new Vec3(0, 0, 1), 0.01), "Turned: " + push);
        carryOut(viewer, Order.Kind.UNDO);
        push = ((MinecartFurnace) helper.getLevel().getEntity(cart.getUUID())).push;
        helper.assertTrue(push.closerThan(new Vec3(1, 0, 0), 0.01), "Back: " + push);
        leave(viewer);
    }

    @GameTest(environment = APART)
    public void whatFallsTurnsToo(GameTestHelper helper) {
        floor(helper);
        FallingBlockEntity anvil = FallingBlockEntity.fall(helper.getLevel(), helper.absolutePos(new BlockPos(2, 3, 2)),
                Blocks.ANVIL.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST));
        Viewer viewer = choose(helper, Edit.move(BY, false), Edit.turn(1));
        for (Order.Kind kind : List.of(Order.Kind.APPLY, Order.Kind.UNDO)) {
            carryOut(viewer, kind);
            Direction facing = ((FallingBlockEntity) helper.getLevel().getEntity(anvil.getUUID())).getBlockState()
                    .getValue(BlockStateProperties.HORIZONTAL_FACING);
            helper.assertTrue(facing == (kind == Order.Kind.APPLY ? Direction.SOUTH : Direction.EAST),
                    kind + ": " + facing);
        }
        leave(viewer);
    }

    /** A cart which rolled away is in a chunk of its own: after a crash, the game has to read that one too. */
    @GameTest(environment = APART)
    public void aCrashLooksWhereACartWas(GameTestHelper helper) throws IOException {
        floor(helper);
        ServerLevel level = helper.getLevel();
        Entity cart = helper.spawn(EntityTypes.CHEST_MINECART, new BlockPos(2, 2, 2));
        Viewer viewer = choose(helper, Edit.move(BY, false));
        carryOut(viewer, Order.Kind.APPLY);
        Vec3 away = level.getEntity(cart.getUUID()).position().add(0, 0, 32);
        ChunkPos chunk = ChunkPos.containing(BlockPos.containing(away));
        level.getChunk(chunk.x(), chunk.z());
        level.getEntity(cart.getUUID()).setPos(away);
        helper.assertTrue(level.getEntity(cart.getUUID()) != null, "Not there any more");
        Order undo = carryOut(viewer, Order.Kind.UNDO);
        Saved saved = viewer.workshop().works().history().read(undo.number(), level.registryAccess());
        helper.assertTrue(saved.chunks().contains(chunk), chunk + " is not in " + saved.chunks());
        // A failure puts it back there too
        level.getEntity(cart.getUUID()).remove(Entity.RemovalReason.CHANGED_DIMENSION);
        undo.decorations().getFirst().putBack(level);
        helper.assertTrue(level.getEntity(cart.getUUID()).position().closerThan(away, 0.01), "Not put back there");
        // Left there with its old mark, the undo would wait for it on the disk for ever
        level.getEntity(cart.getUUID()).remove(Entity.RemovalReason.CHANGED_DIMENSION);
        leave(viewer);
    }

    /** The game writes a chunk a little after it let it go: this is no crash, and nobody has to wait for it. */
    @GameTest(environment = APART, maxTicks = 1000000)
    public void aChunkWhichLeavesIsNotCut(GameTestHelper helper) {
        leaveUnwritten(helper, 0);
    }

    /** A server which cannot keep up writes it much later: every change would be refused meanwhile. */
    @GameTest(environment = APART, maxTicks = 1000000)
    public void aChunkWhichLeavesSlowlyIsNotCut(GameTestHelper helper) {
        leaveUnwritten(helper, 2);
    }

    /**
     * @param looks
     *            how many times the disk is read while the game still has to write the chunk
     */
    private static void leaveUnwritten(GameTestHelper helper, int looks) {
        // Far from the other tests: the chunks they hold would keep this one too
        BlockPos from = Stage5GameTest.apart().offset(1000 * (looks + 1), 0, 0);
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(from);
        ChunkPos chunk = ChunkPos.containing(at);
        Works[] own = {null};
        int[] number = {0};
        CompoundTag[] written = {null};
        Stage5GameTest.whenLoaded(helper, from, () -> {
            helper.setBlock(from, Blocks.STONE);
            Viewer viewer = Viewer.builder(helper);
            viewer.standAt(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 1, 7))));
            viewer.box(from, from.above());
            viewer.edit(Edit.move(new BlockPos(0, 3, 0), false));
            own[0] = new Works(viewer.workshop(), level.getServer());
            own[0].cut.clear();
            number[0] = viewer.can(() -> own[0].request(viewer.player, Order.Kind.APPLY, null)).order().number();
            Viewer.leave(viewer);
            for (int x = -1; x <= 2; x++)
                for (int z = -1; z <= 1; z++)
                    level.setChunkForced(chunk.x() + x, chunk.z() + z, false);
        });
        SimpleRegionStorage disk = level.getChunkSource().chunkMap;
        Long2ObjectMap<ChunkHolder> toWrite = ((ChunkMapAccessor) level.getChunkSource().chunkMap).getPendingUnloads();
        boolean[] isGone = {false};
        ServerChunkEvents.CHUNK_UNLOAD
                .register((any, gone) -> isGone[0] |= any == level && gone.getPos().equals(chunk) && number[0] != 0);
        boolean[] wasMissing = {false};
        boolean[] wasRead = {false};
        int[] left = {looks};
        long start = System.nanoTime();
        helper.onEachTick(() -> {
            if (System.nanoTime() - start > 180_000_000_000L)
                helper.fail("Still open after three minutes");
            boolean isCut = own[0] != null && !own[0].cut.isEmpty();
            // The server would wait for it before it stops
            if (isCut)
                toWrite.remove(chunk.pack());
            helper.assertFalse(isCut, "Taken for a crash");
        });
        helper.succeedWhen(() -> {
            // A slow server would never find the time to write it
            if (!isGone[0] && toWrite.containsKey(chunk.pack()))
                level.save(null, true, false);
            // Not there is not enough: the game could still write it, over what follows
            helper.assertTrue(isGone[0], "Still there");
            if (written[0] == null) {
                CompoundTag saved = disk.read(chunk).join().orElseGet(CompoundTag::new);
                helper.assertTrue(Mark.in(saved) > 0, "Not written yet");
                written[0] = saved;
                // As if it was not written yet
                CompoundTag old = saved.copy();
                old.remove(AttachmentTarget.NBT_ATTACHMENT_KEY);
                disk.write(chunk, () -> old).join();
                if (looks > 0)
                    toWrite.put(chunk.pack(), null);
            }
            own[0].tick();
            if (left[0] > 0) {
                // Looked for, not found, and to be looked for again
                boolean isBack = own[0].unsaved.containsKey(number[0]);
                if (isBack && wasRead[0] && --left[0] == 0)
                    toWrite.remove(chunk.pack());
                wasRead[0] = !isBack;
            }
            helper.assertTrue(left[0] == 0, "Still to write");
            if (!wasMissing[0] && !own[0].leaving.isEmpty()) {
                wasMissing[0] = true;
                disk.write(chunk, () -> written[0]).join();
            }
            helper.assertTrue(wasMissing[0] && Files.exists(level.getServer().getWorldPath(LevelResource.ROOT)
                    .resolve("cromlech").resolve("history").resolve(number[0] + ".nbt")), "Still open");
        });
    }

    // --- What comes back

    private static void pull(GameTestHelper helper, BlockPos lever) {
        BlockPos pos = helper.absolutePos(lever);
        ((LeverBlock) Blocks.LEVER).pull(helper.getLevel().getBlockState(pos), helper.getLevel(), pos, null);
    }

    private static BlockState lever(AttachFace face, Direction facing) {
        return Blocks.LEVER.defaultBlockState().setValue(BlockStateProperties.ATTACH_FACE, face)
                .setValue(BlockStateProperties.HORIZONTAL_FACING, facing);
    }

    /** Off since, and its lever comes back on: a lamp would stay off, and a torch too. */
    @GameTest(environment = APART, maxTicks = 100)
    public void whatShinesComesBackAsItWas(GameTestHelper helper) {
        floor(helper);
        BlockPos lampLever = new BlockPos(1, 2, 1);
        BlockPos lamp = new BlockPos(2, 2, 1);
        BlockPos torchLever = new BlockPos(1, 2, 3);
        BlockPos torch = new BlockPos(2, 3, 3);
        put(helper, lampLever, lever(AttachFace.FLOOR, Direction.NORTH));
        put(helper, lamp, Blocks.REDSTONE_LAMP.defaultBlockState());
        put(helper, lamp.above(), Blocks.CANDLE.defaultBlockState());
        put(helper, torch.below(), Blocks.STONE.defaultBlockState());
        put(helper, torchLever, lever(AttachFace.WALL, Direction.WEST));
        put(helper, torch, Blocks.REDSTONE_TORCH.defaultBlockState());
        pull(helper, lampLever);
        List<BlockPos> all = List.of(lampLever, lamp, lamp.above(), torchLever, torch);
        List<BlockState> before = all.stream().map(helper::getBlockState).toList();
        helper.assertTrue(helper.getBlockState(lamp).getValue(BlockStateProperties.LIT), "The lamp is off");
        Viewer viewer = choose(helper, Edit.move(BY, false));
        carryOut(viewer, Order.Kind.APPLY);
        pull(helper, lampLever.offset(BY));
        pull(helper, torchLever.offset(BY));
        helper.runAfterDelay(10, () -> {
            for (BlockPos pos : List.of(lamp, torch))
                helper.assertFalse(helper.getBlockState(pos.offset(BY)).getValue(BlockStateProperties.LIT),
                        "Still on: " + pos);
            carryOut(viewer, Order.Kind.UNDO);
        });
        helper.runAfterDelay(30, () -> {
            List<BlockState> now = all.stream().map(helper::getBlockState).toList();
            helper.assertTrue(now.equals(before), now + " and not " + before);
            leave(viewer);
        });
    }

    /** Only the comparator knows how strong its signal is: nothing tells it again. */
    @GameTest(environment = APART, maxTicks = 100)
    public void comparatorsComeBackWithTheirSignal(GameTestHelper helper) {
        floor(helper);
        BlockPos lever = new BlockPos(1, 2, 2);
        BlockPos comparator = new BlockPos(2, 2, 2);
        put(helper, comparator,
                Blocks.COMPARATOR.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
        put(helper, lever, lever(AttachFace.FLOOR, Direction.NORTH));
        pull(helper, lever);
        Viewer viewer = choose(helper, Edit.move(BY, false));
        helper.runAfterDelay(10, () -> {
            helper.assertTrue(signal(helper, comparator) == 15, "No signal before");
            carryOut(viewer, Order.Kind.APPLY);
            pull(helper, lever.offset(BY));
        });
        helper.runAfterDelay(20, () -> {
            helper.assertTrue(signal(helper, comparator.offset(BY)) == 0, "Still a signal");
            carryOut(viewer, Order.Kind.UNDO);
        });
        helper.runAfterDelay(30, () -> {
            helper.assertTrue(helper.getBlockState(comparator).getValue(BlockStateProperties.POWERED), "Off");
            helper.assertTrue(signal(helper, comparator) == 15, "Its signal is " + signal(helper, comparator));
            leave(viewer);
        });
    }

    private static int signal(GameTestHelper helper, BlockPos comparator) {
        return helper.getBlockEntity(comparator, ComparatorBlockEntity.class).getOutputSignal();
    }

    /** They read frames too, and the frame of a copy is empty. */
    @GameTest(environment = APART, maxTicks = 100)
    public void comparatorsAreToldAboutFrames(GameTestHelper helper) {
        floor(helper);
        BlockPos comparator = new BlockPos(1, 2, 2);
        put(helper, comparator,
                Blocks.COMPARATOR.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST));
        put(helper, comparator.east(), Blocks.STONE.defaultBlockState());
        ItemFrame frame = new ItemFrame(helper.getLevel(), helper.absolutePos(comparator.east(2)), Direction.EAST);
        helper.getLevel().addFreshEntity(frame);
        frame.setItem(new ItemStack(Items.DIAMOND));
        frame.setRotation(3);
        Viewer viewer = choose(helper, Edit.move(BY, true));
        helper.runAfterDelay(5, () -> {
            helper.assertTrue(signal(helper, comparator) == 4, "Before: " + signal(helper, comparator));
            carryOut(viewer, Order.Kind.APPLY);
        });
        helper.runAfterDelay(15, () -> {
            helper.assertTrue(signal(helper, comparator) == 4, "The first one: " + signal(helper, comparator));
            int copied = signal(helper, comparator.offset(BY));
            helper.assertTrue(copied == 0, "An empty frame gives " + copied);
            leave(viewer);
        });
    }

    /** Nobody looks in the new one: nothing would ever close it. */
    @GameTest(environment = APART)
    public void anOpenBarrelIsClosed(GameTestHelper helper) {
        floor(helper);
        BlockPos barrel = new BlockPos(2, 2, 3);
        put(helper, barrel, Blocks.BARREL.defaultBlockState());
        Viewer viewer = choose(helper, Edit.move(BY, false));
        for (Order.Kind kind : List.of(Order.Kind.APPLY, Order.Kind.UNDO)) {
            BlockPos from = kind == Order.Kind.APPLY ? barrel : barrel.offset(BY);
            BlockPos to = kind == Order.Kind.APPLY ? barrel.offset(BY) : barrel;
            viewer.player.openMenu(helper.getBlockEntity(from, BarrelBlockEntity.class));
            helper.assertTrue(helper.getBlockState(from).getValue(BlockStateProperties.OPEN), "Not open");
            carryOut(viewer, kind);
            helper.assertFalse(helper.getBlockState(to).getValue(BlockStateProperties.OPEN), "Open after " + kind);
        }
        leave(viewer);
    }

    // --- What to know before

    /** A piston without its head deletes whatever is in front of it once it comes back. */
    @GameTest(environment = APART)
    public void aCutPistonIsTold(GameTestHelper helper) {
        floor(helper);
        BlockPos piston = new BlockPos(3, 2, 2);
        put(helper, piston, Blocks.PISTON.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST)
                .setValue(BlockStateProperties.EXTENDED, true));
        put(helper, piston.east(),
                Blocks.PISTON_HEAD.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.EAST));
        Viewer viewer = choose(helper, Edit.move(new BlockPos(0, 4, 0), false));
        Works.Answer answer = viewer
                .can(() -> viewer.workshop().works().request(viewer.player, Order.Kind.APPLY, null));
        List<Cell> cut = Stream.of(piston.above(4), piston.east()).map(helper::absolutePos).map(Content::cell).toList();
        helper.assertTrue(answer.order().report().loose().containsAll(cut),
                answer.order().report().loose() + " and not " + cut);
        leave(viewer);
    }
}
