/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.Motion;
import io.github.quentingimenez.cromlech.core.Spot;
import io.github.quentingimenez.cromlech.gametest.Viewer;
import io.github.quentingimenez.cromlech.operation.Edit;
import io.github.quentingimenez.cromlech.operation.Plan;
import io.github.quentingimenez.cromlech.preview.PreviewMode;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.WorldPalette;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.FrontAndTop;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.minecart.MinecartHopper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.PistonType;
import net.minecraft.world.level.block.state.properties.RailShape;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Machines which work while they are moved. Each one is built twice and started at the same time; one of them is moved
 * at some moment, and has to end as the other one.
 */
public class MachineGameTest {
    /** The size of a machine with its floor, from zero to this. */
    private static final BlockPos LAST = new BlockPos(5, 4, 5);
    private static final int BETWEEN = 8;
    private static final int BETWEEN_TESTS = 32;
    private static final int FAR_AWAY = 6000;
    private static final int BY = 8;
    private static final int UNTIL_IT_ENDS = 70;
    private static final int WHEREVER = -1;
    /** The two observers of the clock are not in the same chunk. */
    private static final int CUT_IN_TWO = 14;
    private static final double CLOSE = 0.02;
    /** What comes back begins again where it was: it is late, and floats a little higher or lower. */
    private static final double CLOSE_ONCE_BACK = 0.4;
    private static final Map<GameTestHelper, List<ChunkPos>> FORCED = new HashMap<>();
    private static BlockPos firstPlace = null;
    private static int regions = 0;

    /** Builds a machine from a corner, then starts it. */
    private record Machine(BiConsumer<ServerLevel, BlockPos> build, BiConsumer<ServerLevel, BlockPos> start) {
    }

    private static void put(ServerLevel level, BlockPos pos, BlockState state) {
        level.setBlock(pos, state, Block.UPDATE_SKIP_ALL_SIDEEFFECTS | Block.UPDATE_CLIENTS);
    }

    private static BlockState facing(Block block, Direction direction) {
        return block.defaultBlockState().setValue(BlockStateProperties.FACING, direction);
    }

    private static void floor(ServerLevel level, BlockPos corner, Block block) {
        BlockPos.betweenClosed(corner, corner.offset(LAST.getX(), 0, LAST.getZ()))
                .forEach(pos -> put(level, pos, block.defaultBlockState()));
    }

    private static final BlockState STAIRS = Blocks.OAK_STAIRS.defaultBlockState()
            .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);

    /** A piston pushes a block of redstone, which has another one push stairs and pull them no more. */
    private static final Machine CHAIN = new Machine((level, corner) -> {
        floor(level, corner, Blocks.STONE);
        put(level, corner.offset(1, 1, 1), facing(Blocks.PISTON, Direction.EAST));
        put(level, corner.offset(2, 1, 1), Blocks.REDSTONE_BLOCK.defaultBlockState());
        put(level, corner.offset(3, 1, 2), facing(Blocks.STICKY_PISTON, Direction.SOUTH));
        put(level, corner.offset(3, 1, 3), STAIRS);
    }, (level, corner) -> level.setBlockAndUpdate(corner.offset(0, 1, 1), Blocks.REDSTONE_BLOCK.defaultBlockState()));

    /** A sticky piston pulls its stairs back. */
    private static final Machine PULL = new Machine((level, corner) -> {
        floor(level, corner, Blocks.STONE);
        put(level, corner.offset(0, 1, 1), Blocks.REDSTONE_BLOCK.defaultBlockState());
        put(level, corner.offset(1, 1, 1),
                facing(Blocks.STICKY_PISTON, Direction.EAST).setValue(BlockStateProperties.EXTENDED, true));
        put(level, corner.offset(2, 1, 1), facing(Blocks.PISTON_HEAD, Direction.EAST)
                .setValue(BlockStateProperties.PISTON_TYPE, PistonType.STICKY));
        put(level, corner.offset(3, 1, 1), STAIRS);
    }, (level, corner) -> level.setBlockAndUpdate(corner.offset(0, 1, 1), Blocks.AIR.defaultBlockState()));

    /** Two observers which look at each other never stop: a repeater follows them, and a sticky piston. */
    private static final Machine CLOCK = new Machine((level, corner) -> {
        floor(level, corner, Blocks.STONE);
        put(level, corner.offset(0, 1, 1),
                Blocks.REPEATER.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST));
        put(level, corner.offset(1, 1, 1), facing(Blocks.OBSERVER, Direction.EAST));
        put(level, corner.offset(3, 1, 1), facing(Blocks.STICKY_PISTON, Direction.UP));
        put(level, corner.offset(3, 2, 1), STAIRS);
    }, (level, corner) -> level.setBlockAndUpdate(corner.offset(2, 1, 1), facing(Blocks.OBSERVER, Direction.WEST)));

    private static final Machine HOPPERS = new Machine((level, corner) -> {
        floor(level, corner, Blocks.STONE);
        put(level, corner.offset(1, 1, 1), Blocks.CHEST.defaultBlockState());
        put(level, corner.offset(2, 1, 1),
                Blocks.HOPPER.defaultBlockState().setValue(BlockStateProperties.FACING_HOPPER, Direction.WEST));
        put(level, corner.offset(2, 2, 1), Blocks.CHEST.defaultBlockState());
    }, (level, corner) -> ((Container) level.getBlockEntity(corner.offset(2, 2, 1))).setItem(0,
            new ItemStack(Items.DIAMOND, 5)));

    private static final Machine SLIDE = new Machine((level, corner) -> floor(level, corner, Blocks.PACKED_ICE),
            (level, corner) -> {
                Vec3 from = Vec3.atBottomCenterOf(corner.offset(1, 1, 1));
                level.addFreshEntity(
                        new ItemEntity(level, from.x, from.y, from.z, new ItemStack(Items.DIAMOND, 7), 0.12, 0, 0.05));
            });

    private static final Machine SAND = new Machine((level, corner) -> floor(level, corner, Blocks.STONE),
            (level, corner) -> FallingBlockEntity.fall(level, corner.offset(2, 4, 2), Blocks.SAND.defaultBlockState()));

    private static final Machine CART = new Machine((level, corner) -> {
        floor(level, corner, Blocks.STONE);
        for (int x = 0; x <= LAST.getX(); x++)
            put(level, corner.offset(x, 1, 2),
                    Blocks.RAIL.defaultBlockState().setValue(BlockStateProperties.RAIL_SHAPE, RailShape.EAST_WEST));
        put(level, corner.offset(5, 1, 2), Blocks.STONE.defaultBlockState());
        put(level, corner.offset(0, 1, 2), Blocks.STONE.defaultBlockState());
    }, (level, corner) -> {
        MinecartHopper cart = new MinecartHopper(EntityTypes.HOPPER_MINECART, level);
        cart.setPos(Vec3.atBottomCenterOf(corner.offset(1, 1, 2)).add(0, 0.0625, 0));
        cart.setItem(0, new ItemStack(Items.DIAMOND, 9));
        cart.setDeltaMovement(0.2, 0, 0);
        level.addFreshEntity(cart);
    });

    /** Slime and honey take along what touches them. */
    private static final Machine STUCK = new Machine((level, corner) -> {
        floor(level, corner, Blocks.OBSIDIAN);
        put(level, corner.offset(1, 1, 1), facing(Blocks.STICKY_PISTON, Direction.EAST));
        put(level, corner.offset(2, 1, 1), Blocks.SLIME_BLOCK.defaultBlockState());
        put(level, corner.offset(2, 1, 2), STAIRS);
        put(level, corner.offset(1, 1, 4), facing(Blocks.STICKY_PISTON, Direction.EAST));
        put(level, corner.offset(2, 1, 4), Blocks.HONEY_BLOCK.defaultBlockState());
        put(level, corner.offset(2, 2, 4), STAIRS);
    }, (level, corner) -> {
        level.setBlockAndUpdate(corner.offset(0, 1, 1), Blocks.REDSTONE_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(corner.offset(0, 1, 4), Blocks.REDSTONE_BLOCK.defaultBlockState());
    });

    /** A comparator tells a piston that its chest is not empty any more. */
    private static final Machine COMPARATOR = new Machine((level, corner) -> {
        floor(level, corner, Blocks.STONE);
        put(level, corner.offset(1, 1, 1), Blocks.CHEST.defaultBlockState());
        put(level, corner.offset(2, 1, 1),
                Blocks.COMPARATOR.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
        put(level, corner.offset(3, 1, 1), facing(Blocks.STICKY_PISTON, Direction.UP));
        put(level, corner.offset(3, 2, 1), STAIRS);
    }, (level, corner) -> ((Container) level.getBlockEntity(corner.offset(1, 1, 1))).setItem(0,
            new ItemStack(Items.DIAMOND, 40)));

    private static final Machine DROPPER = new Machine((level, corner) -> {
        floor(level, corner, Blocks.STONE);
        put(level, corner.offset(1, 1, 1), facing(Blocks.DROPPER, Direction.EAST));
        put(level, corner.offset(2, 1, 1), Blocks.CHEST.defaultBlockState());
        ((Container) level.getBlockEntity(corner.offset(1, 1, 1))).setItem(3, new ItemStack(Items.DIAMOND, 5));
    }, (level, corner) -> level.setBlockAndUpdate(corner.offset(0, 1, 1), Blocks.REDSTONE_BLOCK.defaultBlockState()));

    /** Makes nine diamonds of a block. */
    private static final Machine CRAFTER = new Machine((level, corner) -> {
        floor(level, corner, Blocks.STONE);
        put(level, corner.offset(1, 1, 1),
                Blocks.CRAFTER.defaultBlockState().setValue(BlockStateProperties.ORIENTATION, FrontAndTop.EAST_UP));
        put(level, corner.offset(2, 1, 1), Blocks.CHEST.defaultBlockState());
        ((Container) level.getBlockEntity(corner.offset(1, 1, 1))).setItem(4, new ItemStack(Items.DIAMOND_BLOCK, 2));
    }, (level, corner) -> level.setBlockAndUpdate(corner.offset(0, 1, 1), Blocks.REDSTONE_BLOCK.defaultBlockState()));

    /** Water flows on in its channel, and takes an item along. */
    private static final Machine WATER = new Machine((level, corner) -> {
        floor(level, corner, Blocks.STONE);
        for (int x = 0; x <= LAST.getX(); x++)
            for (int z = 1; z <= 3; z++)
                if (z != 2 || x == 0 || x == LAST.getX())
                    put(level, corner.offset(x, 1, z), Blocks.STONE.defaultBlockState());
    }, (level, corner) -> {
        level.setBlockAndUpdate(corner.offset(1, 1, 2), Blocks.WATER.defaultBlockState());
        Vec3 from = Vec3.atBottomCenterOf(corner.offset(1, 1, 2));
        level.addFreshEntity(new ItemEntity(level, from.x, from.y, from.z, new ItemStack(Items.DIAMOND, 7), 0, 0, 0));
    });

    /** All alike: once pushed by one block, each one covers another one. */
    private static final Machine REPEATERS = new Machine((level, corner) -> {
        floor(level, corner, Blocks.STONE);
        for (int x = 1; x <= LAST.getX(); x++)
            put(level, corner.offset(x, 1, 1),
                    Blocks.REPEATER.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST)
                            .setValue(BlockStateProperties.DELAY, 2));
    }, (level, corner) -> level.setBlockAndUpdate(corner.offset(0, 1, 1), Blocks.REDSTONE_BLOCK.defaultBlockState()));

    private static void inRegion(GameTestHelper helper, int machines, Function<BlockPos, IntConsumer> test) {
        inRegion(helper, machines, WHEREVER, test);
    }

    /**
     * Prepares a test in a place of its own, once all of it is there, then tells it each tick from zero.
     *
     * @param west
     *            how far from the west side of a chunk it begins. The game chooses at random where the tests are
     */
    private static void inRegion(GameTestHelper helper, int machines, int west, Function<BlockPos, IntConsumer> test) {
        ServerLevel level = helper.getLevel();
        // All close together: each player has the game read hundreds of chunks around
        if (firstPlace == null)
            firstPlace = helper.absolutePos(new BlockPos(0, 1, FAR_AWAY));
        BlockPos place = firstPlace.offset(BETWEEN_TESTS * regions++, 0, 0);
        if (west != WHEREVER)
            place = new BlockPos(SectionPos.sectionToBlockCoord(SectionPos.blockToSectionCoord(place.getX())) + west,
                    place.getY(), place.getZ());
        // The one of the game gives the opposite side
        BlockPos corner = place.subtract(helper.absolutePos(BlockPos.ZERO));
        List<ChunkPos> chunks = ChunkPos.rangeClosed(ChunkPos.containing(place.offset(-BY, 0, -BY)),
                ChunkPos.containing(place.offset(3 * BY, 0, BETWEEN * machines + BY))).toList();
        chunks.forEach(chunk -> level.setChunkForced(chunk.x(), chunk.z(), true));
        FORCED.put(helper, chunks);
        IntConsumer[] ready = {null};
        int[] tick = {0};
        // The game cannot be asked for something later from there: everything goes through this
        helper.onEachTick(() -> {
            if (ready[0] == null && chunks.stream().allMatch(chunk -> level.areEntitiesLoaded(chunk.pack())
                    && level.isPositionEntityTicking(chunk.getWorldPosition())))
                ready[0] = test.apply(corner);
            if (ready[0] != null)
                ready[0].accept(tick[0]++);
        });
    }

    /** Some machines never stop: they do not have to work while the other tests run. */
    private static void end(GameTestHelper helper, List<Viewer> viewers) {
        viewers.forEach(Viewer::leave);
        List<ChunkPos> chunks = FORCED.remove(helper);
        // The tests next to this one share some of them: everything would stop there while they still work
        chunks.stream().filter(chunk -> FORCED.values().stream().noneMatch(others -> others.contains(chunk)))
                .forEach(chunk -> helper.getLevel().setChunkForced(chunk.x(), chunk.z(), false));
    }

    private static Viewer choose(GameTestHelper helper, BlockPos corner, List<Edit> edits) {
        Viewer viewer = Viewer.builder(helper);
        viewer.standAt(Vec3.atBottomCenterOf(helper.absolutePos(corner.offset(2, 12, 2))));
        viewer.box(corner, corner.offset(LAST));
        edits.forEach(viewer::edit);
        return viewer;
    }

    private static void carryOut(Viewer viewer, Order.Kind kind) {
        Works works = viewer.workshop().works();
        Works.Answer answer = viewer.can(() -> works.request(viewer.player, kind, null));
        if (answer.outcome() == Works.Outcome.ASKED)
            answer = viewer.can(() -> works.confirm(viewer.player));
        viewer.helper.assertTrue(answer.outcome() == Works.Outcome.DONE, kind + " is " + answer.outcome());
    }

    private static List<String> entities(ServerLevel level, BlockPos corner, Motion motion, Cell pivot) {
        BlockPos from = Content.pos(motion.apply(Content.cell(corner), pivot));
        BlockPos to = Content.pos(motion.apply(Content.cell(corner.offset(LAST)), pivot));
        return level.getEntities((Entity) null, AABB.encapsulatingFullBlocks(from, to).inflate(0.5),
                entity -> !(entity instanceof Player)).stream().map(MachineGameTest::told).sorted().toList();
    }

    private static String told(Entity entity) {
        String holds = switch (entity) {
            case ItemEntity item -> item.getItem().toString();
            case MinecartHopper cart -> cart.getItem(0).toString();
            default -> "";
        };
        return BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getPath() + " " + holds;
    }

    /** What is not there as it is with the other machine. */
    private static void compare(ServerLevel level, BlockPos moved, BlockPos other, Motion motion, Cell pivot,
            double close, String when, List<String> wrong) {
        WorldPalette palette = new WorldPalette(level);
        for (BlockPos at : BlockPos.betweenClosed(BlockPos.ZERO, LAST)) {
            BlockPos there = Content.pos(motion.apply(Content.cell(moved.offset(at)), pivot));
            BlockState wanted = palette.turned(new Content(level.getBlockState(other.offset(at)), null), motion)
                    .state();
            BlockState now = level.getBlockState(there);
            if (now != wanted)
                wrong.add(when + " at " + at.toShortString() + ": " + now + " and not " + wanted);
            if (level.getBlockEntity(other.offset(at)) instanceof Container full) {
                int items = level.getBlockEntity(there) instanceof Container container
                        ? container.countItem(Items.DIAMOND)
                        : -1;
                if (items != full.countItem(Items.DIAMOND))
                    wrong.add(when + " at " + at.toShortString() + ": " + items + " diamonds and not "
                            + full.countItem(Items.DIAMOND));
            }
        }
        List<String> now = entities(level, moved, motion, pivot);
        List<String> wanted = entities(level, other, Motion.NONE, pivot);
        if (!now.equals(wanted)) {
            wrong.add(when + ": " + now + " and not " + wanted);
            return;
        }
        for (Entity entity : level.getEntities((Entity) null,
                AABB.encapsulatingFullBlocks(other, other.offset(LAST)).inflate(0.5),
                one -> !(one instanceof Player))) {
            Vec3 place = entity.position().subtract(Vec3.atLowerCornerOf(other)).add(Vec3.atLowerCornerOf(moved));
            Spot spot = motion.apply(new Spot(place.x, place.y, place.z), pivot);
            Vec3 there = new Vec3(spot.x(), spot.y(), spot.z());
            if (level
                    .getEntities((Entity) null, AABB.ofSize(there, 1, 1, 1),
                            one -> one.getType() == entity.getType() && one.position().closerThan(there, close))
                    .isEmpty())
                wrong.add(when + ": no " + told(entity) + "at " + there.subtract(Vec3.atLowerCornerOf(moved)));
        }
    }

    /** Moves one of the two at each of these moments, and goes back after some ticks if there is a number for it. */
    private static void movesAt(GameTestHelper helper, Machine machine, List<Edit> edits, int moments,
            int undoneAfter) {
        movesAt(helper, machine, edits, moments, undoneAfter, WHEREVER);
    }

    private static void movesAt(GameTestHelper helper, Machine machine, List<Edit> edits, int moments, int undoneAfter,
            int west) {
        ServerLevel level = helper.getLevel();
        boolean isCopy = edits.equals(COPY);
        double close = undoneAfter > 0 ? CLOSE_ONCE_BACK : CLOSE;
        inRegion(helper, 2 * moments, west, corner -> {
            List<BlockPos> machines = IntStream.range(0, 2 * moments).mapToObj(i -> corner.offset(0, 0, BETWEEN * i))
                    .toList();
            List<Viewer> viewers = new ArrayList<>();
            for (int i = 0; i < 2 * moments; i++)
                machine.build().accept(level, helper.absolutePos(machines.get(i)));
            for (int i = 0; i < moments; i++)
                viewers.add(choose(helper, machines.get(2 * i), edits));
            machines.forEach(at -> machine.start().accept(level, helper.absolutePos(at)));
            Motion[] motions = new Motion[moments];
            Cell[] pivots = new Cell[moments];
            List<String> wrong = new ArrayList<>();
            return now -> {
                for (int i = 0; i < moments; i++) {
                    Viewer viewer = viewers.get(i);
                    if (now == i) {
                        Plan plan = viewer.can(() -> viewer.workshop().plan(viewer.workshop().current(viewer.actor())));
                        motions[i] = plan.project().motion();
                        pivots[i] = plan.pivot();
                        carryOut(viewer, Order.Kind.APPLY);
                    }
                    if (undoneAfter >= 0 && now == i + undoneAfter) {
                        carryOut(viewer, Order.Kind.UNDO);
                        motions[i] = Motion.NONE;
                    }
                }
                if (now != UNTIL_IT_ENDS)
                    return;
                for (int i = 0; i < moments; i++) {
                    BlockPos moved = helper.absolutePos(machines.get(2 * i));
                    BlockPos other = helper.absolutePos(machines.get(2 * i + 1));
                    compare(level, moved, other, motions[i], pivots[i], close, "after " + i, wrong);
                    if (isCopy)
                        compare(level, moved, other, Motion.NONE, pivots[i], close, "the first one after " + i, wrong);
                }
                end(helper, viewers);
                helper.assertTrue(wrong.isEmpty(), wrong.size() + " wrong: " + String.join("; ", wrong));
                helper.succeed();
            };
        });
    }

    private static final List<Edit> COPY = List.of(Edit.move(new BlockPos(BY, 0, 0), true));

    private static List<Edit> move() {
        return List.of(Edit.move(new BlockPos(BY, 0, 0), false));
    }

    private static List<Edit> turned() {
        return List.of(Edit.move(new BlockPos(BY, 0, 0), false), Edit.turn(1));
    }

    private static List<Edit> mirrored() {
        return List.of(Edit.move(new BlockPos(BY, 0, 0), false), Edit.mirror(true));
    }

    @GameTest(maxTicks = 1000)
    public void pistonsGoOnElsewhere(GameTestHelper helper) {
        movesAt(helper, CHAIN, move(), 12, -1);
    }

    @GameTest(maxTicks = 1000)
    public void pistonsGoOnOnceTurned(GameTestHelper helper) {
        movesAt(helper, CHAIN, turned(), 12, -1);
    }

    @GameTest(maxTicks = 1000)
    public void pistonsGoOnInAMirror(GameTestHelper helper) {
        movesAt(helper, CHAIN, mirrored(), 12, -1);
    }

    @GameTest(maxTicks = 1000)
    public void pistonsPullElsewhere(GameTestHelper helper) {
        movesAt(helper, PULL, turned(), 6, -1);
    }

    @GameTest(maxTicks = 1000)
    public void pistonsComeBackAtOnce(GameTestHelper helper) {
        movesAt(helper, CHAIN, turned(), 12, 0);
    }

    @GameTest(maxTicks = 1000)
    public void pistonsComeBackLater(GameTestHelper helper) {
        movesAt(helper, CHAIN, turned(), 12, 3);
    }

    @GameTest(maxTicks = 1000)
    public void pistonsPullOnceBack(GameTestHelper helper) {
        movesAt(helper, PULL, move(), 6, 2);
    }

    @GameTest(maxTicks = 1000)
    public void clocksKeepTheirTime(GameTestHelper helper) {
        movesAt(helper, CLOCK, turned(), 12, -1);
    }

    /** What the game has to do in one chunk and in the other keeps its order. */
    @GameTest(maxTicks = 1000)
    public void clocksAcrossTwoChunksKeepTheirTime(GameTestHelper helper) {
        movesAt(helper, CLOCK, turned(), 12, -1, CUT_IN_TWO);
    }

    @GameTest(maxTicks = 1000)
    public void clocksAcrossTwoChunksComeBack(GameTestHelper helper) {
        // It begins again every twelve ticks: as late as that, it is on time
        movesAt(helper, CLOCK, turned(), 12, 12, CUT_IN_TWO);
    }

    @GameTest(maxTicks = 1000)
    public void aCopyOfAClockAcrossTwoChunksGoesOn(GameTestHelper helper) {
        movesAt(helper, CLOCK, COPY, 12, -1, CUT_IN_TWO);
    }

    @GameTest(environment = Stage6GameTest.APART, maxTicks = 1000)
    public void repeatersGoOnOneBlockFurther(GameTestHelper helper) {
        movesAt(helper, REPEATERS, List.of(Edit.move(new BlockPos(1, 0, 0), false)), 20, -1);
    }

    @GameTest(maxTicks = 1000)
    public void hoppersGoOn(GameTestHelper helper) {
        movesAt(helper, HOPPERS, turned(), 20, -1);
    }

    @GameTest(maxTicks = 1000)
    public void hoppersComeBackWithWhatTheyHoldNow(GameTestHelper helper) {
        movesAt(helper, HOPPERS, turned(), 12, 9);
    }

    @GameTest(maxTicks = 1000)
    public void whatSlidesGoesAlong(GameTestHelper helper) {
        movesAt(helper, SLIDE, move(), 12, -1);
    }

    @GameTest(maxTicks = 1000)
    public void whatSlidesTurnsToo(GameTestHelper helper) {
        movesAt(helper, SLIDE, turned(), 12, -1);
    }

    @GameTest(maxTicks = 1000)
    public void whatSlidesComesBack(GameTestHelper helper) {
        movesAt(helper, SLIDE, mirrored(), 12, 0);
    }

    @GameTest(maxTicks = 1000)
    public void whatFallsGoesAlong(GameTestHelper helper) {
        movesAt(helper, SAND, move(), 14, -1);
    }

    @GameTest(maxTicks = 1000)
    public void cartsGoAlong(GameTestHelper helper) {
        movesAt(helper, CART, turned(), 10, -1);
    }

    @GameTest(maxTicks = 1000)
    public void whatSticksGoesAlong(GameTestHelper helper) {
        movesAt(helper, STUCK, turned(), 6, -1);
    }

    @GameTest(maxTicks = 1000)
    public void whatSticksComesBack(GameTestHelper helper) {
        movesAt(helper, STUCK, mirrored(), 6, 1);
    }

    @GameTest(maxTicks = 1000)
    public void comparatorsGoOn(GameTestHelper helper) {
        movesAt(helper, COMPARATOR, turned(), 8, -1);
    }

    @GameTest(maxTicks = 1000)
    public void comparatorsComeBack(GameTestHelper helper) {
        movesAt(helper, COMPARATOR, mirrored(), 8, 2);
    }

    @GameTest(maxTicks = 1000)
    public void droppersGoOn(GameTestHelper helper) {
        movesAt(helper, DROPPER, turned(), 8, -1);
    }

    @GameTest(maxTicks = 1000)
    public void droppersComeBack(GameTestHelper helper) {
        movesAt(helper, DROPPER, turned(), 8, 2);
    }

    @GameTest(maxTicks = 1000)
    public void craftersGoOn(GameTestHelper helper) {
        movesAt(helper, CRAFTER, mirrored(), 14, -1);
    }

    @GameTest(maxTicks = 1000)
    public void craftersComeBack(GameTestHelper helper) {
        movesAt(helper, CRAFTER, turned(), 14, 3);
    }

    @GameTest(maxTicks = 1000)
    public void waterFlowsOn(GameTestHelper helper) {
        movesAt(helper, WATER, turned(), 14, -1);
    }

    @GameTest(maxTicks = 1000)
    public void waterComesBack(GameTestHelper helper) {
        movesAt(helper, WATER, move(), 14, 3);
    }

    /** What a piston pushes is copied too, and both machines end their work. */
    @GameTest(maxTicks = 1000)
    public void aCopyOfPistonsGoesOn(GameTestHelper helper) {
        movesAt(helper, CHAIN, COPY, 12, -1);
    }

    @GameTest(maxTicks = 1000)
    public void aCopyOfAClockGoesOn(GameTestHelper helper) {
        movesAt(helper, CLOCK, COPY, 8, -1);
    }

    /** Nothing is made again for it: what was on its way when the building moved is a block like the others. */
    @GameTest(maxTicks = 1000)
    public void whatWasPushedAndMinedIsNotDoubled(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        inRegion(helper, 2, corner -> {
            BlockPos[] places = {corner, corner.offset(0, 0, BETWEEN)};
            List<Viewer> viewers = new ArrayList<>();
            for (BlockPos at : places) {
                CHAIN.build().accept(level, helper.absolutePos(at));
                viewers.add(choose(helper, at, move()));
                CHAIN.start().accept(level, helper.absolutePos(at));
            }
            BlockPos pushed = corner.offset(3, 1, 1);
            return now -> {
                if (now == 1) {
                    helper.assertTrue(level.getBlockState(helper.absolutePos(pushed)).is(Blocks.MOVING_PISTON),
                            "Nothing is on its way");
                    viewers.forEach(viewer -> carryOut(viewer, Order.Kind.APPLY));
                }
                if (now != 20)
                    return;
                BlockPos there = helper.absolutePos(pushed).offset(BY, 0, 0);
                helper.assertTrue(level.getBlockState(there).is(Blocks.REDSTONE_BLOCK), "It did not arrive");
                put(level, there, Blocks.AIR.defaultBlockState());
                viewers.forEach(viewer -> carryOut(viewer, Order.Kind.UNDO));
                // The one which starts the machine is there too
                helper.assertTrue(countRedstone(level, helper.absolutePos(places[0])) == 1, "The mined one came back");
                helper.assertTrue(countRedstone(level, helper.absolutePos(places[1])) == 2, "Not as many as before");
                end(helper, viewers);
                helper.succeed();
            };
        });
    }

    /** Those which are still on their way too. */
    private static int countRedstone(ServerLevel level, BlockPos corner) {
        int count = 0;
        for (BlockPos pos : BlockPos.betweenClosed(corner, corner.offset(BY + LAST.getX(), LAST.getY(), LAST.getZ())))
            if (level.getBlockState(pos).is(Blocks.REDSTONE_BLOCK)
                    || level.getBlockEntity(pos) instanceof PistonMovingBlockEntity moving
                            && moving.getMovedState().is(Blocks.REDSTONE_BLOCK))
                count++;
        return count;
    }

    /** What is on the ground or in a cart would exist twice. */
    @GameTest(maxTicks = 1000)
    public void aCopyDoublesNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        inRegion(helper, 3, corner -> {
            List<Machine> machines = List.of(SLIDE, CART, HOPPERS);
            List<Viewer> viewers = new ArrayList<>();
            for (int i = 0; i < machines.size(); i++) {
                BlockPos at = corner.offset(0, 0, BETWEEN * i);
                machines.get(i).build().accept(level, helper.absolutePos(at));
                viewers.add(choose(helper, at, List.of(Edit.move(new BlockPos(BY, 0, 0), true))));
                machines.get(i).start().accept(level, helper.absolutePos(at));
            }
            level.addFreshEntity(new ExperienceOrb(level, Vec3.atCenterOf(helper.absolutePos(corner.offset(3, 2, 3))),
                    Vec3.ZERO, 30));
            return now -> {
                if (now != 4)
                    return;
                viewers.forEach(viewer -> carryOut(viewer, Order.Kind.APPLY));
                BlockPos from = helper.absolutePos(corner);
                List<String> all = new ArrayList<>();
                for (int i = 0; i < machines.size(); i++)
                    all.addAll(entities(level, from.offset(BY, 0, BETWEEN * i), Motion.NONE, Cell.ZERO));
                helper.assertTrue(all.equals(List.of("hopper_minecart 0 minecraft:air")), "Copied: " + all);
                for (BlockPos pos : BlockPos.betweenClosed(from.offset(BY, 0, 0), from.offset(BY + 5, 4, BETWEEN * 3)))
                    helper.assertFalse(level.getBlockEntity(pos) instanceof Container container && !container.isEmpty(),
                            "Something was copied in " + pos);
                end(helper, viewers);
                helper.succeed();
            };
        });
    }

    /** The question is answered later, and the machine did not wait. */
    @GameTest(maxTicks = 1000)
    public void aMachineWhichWorksCanComeBack(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        boolean[] asked = new boolean[8];
        Report[] told = new Report[8];
        inRegion(helper, 8, corner -> {
            List<Viewer> viewers = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                BlockPos at = corner.offset(0, 0, BETWEEN * i);
                CLOCK.build().accept(level, helper.absolutePos(at));
                viewers.add(choose(helper, at, move()));
                CLOCK.start().accept(level, helper.absolutePos(at));
            }
            return now -> {
                if (now == 5)
                    viewers.forEach(viewer -> carryOut(viewer, Order.Kind.APPLY));
                for (int i = 0; i < 8; i++) {
                    Viewer viewer = viewers.get(i);
                    Works works = viewer.workshop().works();
                    if (now == 9 + i) {
                        Works.Answer answer = viewer.can(() -> works.request(viewer.player, Order.Kind.UNDO, null));
                        asked[i] = answer.outcome() == Works.Outcome.ASKED;
                        told[i] = answer.order().report();
                    }
                    if (now == 12 + 2 * i && asked[i]) {
                        Works.Answer answer = viewer.can(() -> works.confirm(viewer.player));
                        helper.assertTrue(answer.outcome() == Works.Outcome.DONE,
                                "Asked again: " + told[i] + ", then " + answer.order().report());
                    }
                }
                if (now == 40) {
                    helper.assertTrue(IntStream.range(0, 8).anyMatch(i -> asked[i]), "Nothing was asked");
                    end(helper, viewers);
                    helper.succeed();
                }
            };
        });
    }

    /** It changes all the time: what the player saw is never exactly what is there. */
    @GameTest(maxTicks = 1000)
    public void aMachineWhichWorksCanBeMovedOnceSeen(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        inRegion(helper, 12, corner -> {
            List<Viewer> viewers = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                BlockPos at = corner.offset(0, 0, BETWEEN * i);
                CLOCK.build().accept(level, helper.absolutePos(at));
                SLIDE.start().accept(level, helper.absolutePos(at.offset(1, 0, 2)));
                viewers.add(choose(helper, at, move()));
                CLOCK.start().accept(level, helper.absolutePos(at));
            }
            return now -> {
                for (Viewer viewer : now == 5 ? viewers : List.<Viewer>of())
                    viewer.can(() -> {
                        viewer.workshop().look(viewer.player, PreviewMode.AFTER);
                        return viewer;
                    });
                if (now >= 8 && now < 20)
                    carryOut(viewers.get(now - 8), Order.Kind.APPLY);
                if (now == 30) {
                    end(helper, viewers);
                    helper.succeed();
                }
            };
        });
    }
}
