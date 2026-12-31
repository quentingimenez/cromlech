/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.gametest;

import io.github.quentingimenez.cromlech.Cromlech;
import io.github.quentingimenez.cromlech.apply.Order;
import io.github.quentingimenez.cromlech.apply.Works;
import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.Motion;
import io.github.quentingimenez.cromlech.core.Spot;
import io.github.quentingimenez.cromlech.operation.Edit;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.WorldPalette;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SegmentableBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public class WorldGameTest {
    private static final BlockPos ONE = new BlockPos(1, 1, 1);
    private static final BlockPos OTHER = new BlockPos(4, 1, 4);

    /** The game has its own way to turn a building: both must agree, for the places and for the blocks. */
    @GameTest
    public void blocksTurnLikeInTheGame(GameTestHelper helper) {
        WorldPalette palette = new WorldPalette(helper.getLevel());
        BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH);
        for (int turns = 0; turns < 4; turns++)
            for (boolean isMirrored : new boolean[]{false, true}) {
                Motion motion = new Motion(turns, isMirrored, Cell.ZERO);
                BlockPos pos = new BlockPos(3, 7, -5);
                BlockPos expected = StructureTemplate.transform(pos, WorldPalette.mirror(motion),
                        WorldPalette.rotation(motion), BlockPos.ZERO);
                BlockPos moved = Content.pos(motion.apply(Content.cell(pos), Cell.ZERO));
                helper.assertTrue(moved.equals(expected), motion + " gives " + moved + " and not " + expected);

                Direction facing = palette.turned(new Content(stairs, null), motion).state()
                        .getValue(StairBlock.FACING);
                BlockPos front = Content.pos(motion.apply(Content.cell(BlockPos.ZERO.north()), Cell.ZERO));
                helper.assertTrue(BlockPos.ZERO.relative(facing).equals(front),
                        motion + " turns the stairs to the " + facing);
            }
        helper.succeed();
    }

    /** A block looks as its shape would once turned: the two halves of a chest have to swap in a mirror. */
    @GameTest
    public void everyBlockTurnsWithItsShape(GameTestHelper helper) {
        WorldPalette palette = new WorldPalette(helper.getLevel());
        Map<Block, String> wrong = new LinkedHashMap<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            // Bamboo is drawn a little aside, each one in its place. Petals are in an order no mirror keeps
            if (block.defaultBlockState().hasOffsetFunction() || block instanceof SegmentableBlock)
                continue;
            for (BlockState state : block.getStateDefinition().getPossibleStates())
                for (Motion motion : List.of(Motion.NONE.turned(1), Motion.NONE.mirroredEastWest())) {
                    BlockState after = palette.turned(new Content(state, null), motion).state();
                    VoxelShape wanted = turned(shape(state), motion);
                    // A candle is on the same side in all its states
                    if (!isSame(wanted, shape(after)) && block.getStateDefinition().getPossibleStates().stream()
                            .anyMatch(other -> isSame(wanted, shape(other))))
                        wrong.putIfAbsent(block, motion + " gives " + after);
                }
        }
        helper.assertTrue(wrong.isEmpty(), wrong.size() + " blocks: " + wrong);
        helper.succeed();
    }

    @GameTest
    public void theGroundIsKnown(GameTestHelper helper) {
        WorldPalette palette = new WorldPalette(helper.getLevel());
        Map<Block, String> wanted = new LinkedHashMap<>();
        for (Block block : List.of(Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.PODZOL, Blocks.STONE, Blocks.DEEPSLATE,
                Blocks.SAND, Blocks.RED_SAND, Blocks.GRAVEL, Blocks.CLAY, Blocks.SNOW_BLOCK, Blocks.TERRACOTTA,
                Blocks.NETHERRACK, Blocks.CRIMSON_NYLIUM, Blocks.END_STONE, Blocks.PACKED_ICE))
            wanted.put(block, "natural");
        wanted.put(Blocks.DIRT_PATH, "worked");
        wanted.put(Blocks.FARMLAND, "worked");
        for (Block block : List.of(Blocks.AIR, Blocks.CAVE_AIR, Blocks.WATER, Blocks.SHORT_GRASS, Blocks.SNOW))
            wanted.put(block, "opengives way");
        for (Block block : List.of(Blocks.POPPY, Blocks.SUNFLOWER, Blocks.BROWN_MUSHROOM))
            wanted.put(block, "gives way");
        for (Block block : List.of(Blocks.OAK_PLANKS, Blocks.COBBLESTONE, Blocks.STONE_BRICKS, Blocks.OAK_LOG,
                Blocks.GLASS, Blocks.BEDROCK, Blocks.SUSPICIOUS_SAND, Blocks.SUSPICIOUS_GRAVEL, Blocks.ICE,
                Blocks.PACKED_ICE_BRICKS, Blocks.CHISELED_PACKED_ICE, Blocks.DYED_TERRACOTTA.cyan(), Blocks.OAK_LEAVES,
                Blocks.CHEST))
            wanted.put(block, "");
        wanted.forEach((block, kind) -> {
            Content content = new Content(block.defaultBlockState(), null);
            String is = (palette.isNatural(content) ? "natural" : "") + (palette.isWorked(content) ? "worked" : "")
                    + (palette.isOpen(content) ? "open" : "") + (palette.givesWay(content) ? "gives way" : "");
            helper.assertTrue(is.equals(kind), block + " is " + is);
        });
        for (Block block : List.of(Blocks.STONE, Blocks.OAK_PLANKS, Blocks.DIRT_PATH, Blocks.ICE))
            helper.assertTrue(palette.holds(new Content(block.defaultBlockState(), null)), block + " holds nothing");
        for (Block block : List.of(Blocks.OAK_LEAVES, Blocks.OAK_LOG, Blocks.POPPY, Blocks.TORCH, Blocks.WATER))
            helper.assertFalse(palette.holds(new Content(block.defaultBlockState(), null)), block + " holds ground");
        for (Block block : List.of(Blocks.OAK_PLANKS, Blocks.OAK_LOG, Blocks.OAK_SLAB, Blocks.OAK_STAIRS,
                Blocks.OAK_TRAPDOOR, Blocks.ICE))
            helper.assertTrue(palette.covers(new Content(block.defaultBlockState(), null)), block + " is no floor");
        for (Block block : List.of(Blocks.OAK_LEAVES, Blocks.POPPY, Blocks.TORCH, Blocks.WATER, Blocks.KELP))
            helper.assertFalse(palette.covers(new Content(block.defaultBlockState(), null)), block + " is a floor");
        BlockState water = Blocks.WATER.defaultBlockState();
        for (BlockState state : List.of(water, Blocks.SEAGRASS.defaultBlockState(), Blocks.KELP.defaultBlockState()))
            helper.assertTrue(new Content(water, null).equals(palette.liquid(new Content(state, null))),
                    state + " is not in water");
        for (BlockState state : List.of(water.setValue(LiquidBlock.LEVEL, 3), Blocks.STONE.defaultBlockState(),
                Blocks.OAK_FENCE.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true)))
            helper.assertTrue(palette.liquid(new Content(state, null)) == null, state + " would fill a lake");
        for (Block block : List.of(Blocks.CRIMSON_NYLIUM, Blocks.WARPED_NYLIUM))
            helper.assertTrue(
                    palette.isSameBlock(new Content(block.defaultBlockState(), null),
                            new Content(Blocks.NETHERRACK.defaultBlockState(), null)),
                    block + " turns into netherrack alone");
        helper.assertFalse(palette.isSameBlock(new Content(Blocks.DIRT.defaultBlockState(), null),
                new Content(Blocks.NETHERRACK.defaultBlockState(), null)), "Dirt never turns into netherrack");
        helper.succeed();
    }

    /** Ground is put many times: whatever is hidden in the first one would exist as often. */
    @GameTest
    public void groundHidesNothing(GameTestHelper helper) {
        WorldPalette palette = new WorldPalette(helper.getLevel());
        helper.setBlock(ONE, Blocks.SUSPICIOUS_GRAVEL);
        Content gravel = Content.read(helper.getLevel(), helper.absolutePos(ONE));
        helper.assertTrue(gravel.data() != null, "It hides nothing by itself");
        helper.assertTrue(palette.bare(gravel).data() == null, "Still there: " + palette.bare(gravel));
        helper.succeed();
    }

    /** Whatever tells left from right tells the other one in a mirror, also when it looks the same. */
    @GameTest
    public void leftAndRightSwapInAMirror(GameTestHelper helper) {
        WorldPalette palette = new WorldPalette(helper.getLevel());
        Map<Block, String> wrong = new LinkedHashMap<>();
        int checked = 0;
        for (Block block : BuiltInRegistries.BLOCK)
            for (Property<?> property : block.getStateDefinition().getProperties()) {
                if (property.getPossibleValues().stream().noneMatch(value -> value.toString().endsWith("left")))
                    continue;
                checked++;
                for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                    String before = state.getValue(property).toString();
                    String wanted = before.endsWith("left")
                            ? before.replace("left", "right")
                            : before.replace("right", "left");
                    String after = palette.turned(new Content(state, null), Motion.NONE.mirroredEastWest()).state()
                            .getValue(property).toString();
                    if (!after.equals(wanted))
                        wrong.putIfAbsent(block, state + " gives " + after);
                }
            }
        helper.assertTrue(checked > 100, "Only " + checked + " blocks with a left and a right");
        helper.assertTrue(wrong.isEmpty(), wrong.size() + " blocks: " + wrong);
        helper.succeed();
    }

    private static VoxelShape shape(BlockState state) {
        return state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }

    private static boolean isSame(VoxelShape one, VoxelShape other) {
        if (one.equals(other))
            return true;
        double difference = Shapes.join(one, other, BooleanOp.NOT_SAME).toAabbs().stream()
                .mapToDouble(box -> box.getXsize() * box.getYsize() * box.getZsize()).sum();
        return difference < 0.001;
    }

    private static VoxelShape turned(VoxelShape shape, Motion motion) {
        VoxelShape turned = Shapes.empty();
        for (AABB box : shape.toAabbs()) {
            Spot one = motion.apply(new Spot(box.minX, box.minY, box.minZ), Cell.ZERO);
            Spot other = motion.apply(new Spot(box.maxX, box.maxY, box.maxZ), Cell.ZERO);
            turned = Shapes.or(turned, Shapes.box(Math.min(one.x(), other.x()), box.minY, Math.min(one.z(), other.z()),
                    Math.max(one.x(), other.x()), box.maxY, Math.max(one.z(), other.z())));
        }
        return turned;
    }

    @GameTest
    public void contentGoesWithItsBlock(GameTestHelper helper) {
        helper.setBlock(ONE, Blocks.CHEST);
        ChestBlockEntity chest = helper.getBlockEntity(ONE, ChestBlockEntity.class);
        chest.setItem(3, new ItemStack(Items.EMERALD, 5));
        Content read = Content.read(helper.getLevel(), helper.absolutePos(ONE));
        read.write(helper.getLevel(), helper.absolutePos(OTHER));
        ItemStack moved = helper.getBlockEntity(OTHER, ChestBlockEntity.class).getItem(3);
        helper.assertTrue(moved.is(Items.EMERALD) && moved.getCount() == 5, "Items lost: " + moved);

        // Onto another chest: its items must not stay
        helper.setBlock(ONE, Blocks.CHEST);
        helper.getBlockEntity(ONE, ChestBlockEntity.class).clearContent();
        Content.read(helper.getLevel(), helper.absolutePos(ONE)).write(helper.getLevel(), helper.absolutePos(OTHER));
        helper.assertTrue(helper.getBlockEntity(OTHER, ChestBlockEntity.class).isEmpty(), "Items of the old chest");
        helper.assertItemEntityNotPresent(Items.EMERALD);
        helper.succeed();
    }

    @GameTest
    public void replacedContainerDropsNothing(GameTestHelper helper) {
        helper.setBlock(ONE, Blocks.CHEST);
        helper.getBlockEntity(ONE, ChestBlockEntity.class).setItem(0, new ItemStack(Items.EMERALD));
        Content.AIR.write(helper.getLevel(), helper.absolutePos(ONE));
        helper.assertBlockPresent(Blocks.AIR, ONE);
        helper.assertTrue(helper.getLevel().getBlockEntity(helper.absolutePos(ONE)) == null,
                "The chest is still there");
        helper.assertItemEntityNotPresent(Items.EMERALD);
        helper.succeed();
    }

    /** What would exist twice stays with the first one. */
    @GameTest
    public void copiesAreEmpty(GameTestHelper helper) {
        WorldPalette palette = new WorldPalette(helper.getLevel());
        helper.setBlock(ONE, Blocks.CHEST);
        ChestBlockEntity chest = helper.getBlockEntity(ONE, ChestBlockEntity.class);
        chest.setItem(0, new ItemStack(Items.EMERALD));
        helper.setBlock(OTHER, Blocks.JUKEBOX);
        helper.getBlockEntity(OTHER, JukeboxBlockEntity.class).setTheItem(new ItemStack(Items.MUSIC_DISC_CAT));
        for (BlockPos pos : new BlockPos[]{ONE, OTHER}) {
            Content copy = palette.emptied(Content.read(helper.getLevel(), helper.absolutePos(pos)));
            String data = String.valueOf(copy.data());
            helper.assertFalse(data.contains("emerald") || data.contains("disc"), "The copy holds items: " + data);
        }
        helper.assertTrue(chest.getItem(0).is(Items.EMERALD), "The real chest was emptied");
        helper.succeed();
    }

    @GameTest
    public void copiesKeepTheirName(GameTestHelper helper) {
        helper.setBlock(ONE, Blocks.CHEST);
        ItemStack named = new ItemStack(Items.CHEST);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Treasure"));
        helper.getBlockEntity(ONE, ChestBlockEntity.class).applyComponentsFromItemStack(named);
        Content copy = new WorldPalette(helper.getLevel())
                .emptied(Content.read(helper.getLevel(), helper.absolutePos(ONE)));
        helper.assertTrue(String.valueOf(copy.data()).contains("Treasure"), "Name lost: " + copy.data());
        helper.succeed();
    }

    /** A lectern which shows a book it does not have would never take another one. */
    @GameTest
    public void copiesDoNotShowWhatTheyDoNotHave(GameTestHelper helper) {
        WorldPalette palette = new WorldPalette(helper.getLevel());
        helper.setBlock(ONE, Blocks.LECTERN.defaultBlockState().setValue(BlockStateProperties.HAS_BOOK, true));
        helper.getBlockEntity(ONE, LecternBlockEntity.class).setBook(new ItemStack(Items.WRITTEN_BOOK));
        Content lectern = Content.read(helper.getLevel(), helper.absolutePos(ONE));
        helper.assertFalse(palette.emptied(lectern).state().getValue(BlockStateProperties.HAS_BOOK), "It shows a book");
        helper.assertTrue(palette.holdsItems(lectern), "The book is not seen");
        helper.succeed();
    }

    /** What is lost with a block, and what is not. */
    @GameTest
    public void onlyItemsAreWorthAWarning(GameTestHelper helper) {
        WorldPalette palette = new WorldPalette(helper.getLevel());
        for (Block block : List.of(Blocks.CHEST, Blocks.BEEHIVE, Blocks.FURNACE, Blocks.OAK_SIGN, Blocks.LECTERN,
                Blocks.JUKEBOX, Blocks.STONE, Blocks.CHISELED_BOOKSHELF)) {
            helper.setBlock(ONE, block);
            Content content = Content.read(helper.getLevel(), helper.absolutePos(ONE));
            helper.assertFalse(palette.holdsItems(content), content + " holds nothing");
        }
        helper.setBlock(ONE, Blocks.CHEST);
        helper.getBlockEntity(ONE, ChestBlockEntity.class).setLootTable(BuiltInLootTables.SIMPLE_DUNGEON);
        Content chest = Content.read(helper.getLevel(), helper.absolutePos(ONE));
        helper.assertTrue(palette.holdsItems(chest), "A chest nobody opened yet is not empty");
        helper.assertFalse(String.valueOf(palette.emptied(chest).data()).contains("dungeon"), "Twice the treasure");
        helper.succeed();
    }

    /** The largest selection, moved: the server must not stop for long. */
    @GameTest(maxTicks = 4000)
    public void theLargestChangeIsMeasured(GameTestHelper helper) {
        BlockPos from = helper.absolutePos(BlockPos.ZERO).above(60);
        List<ChunkPos> chunks = ChunkPos.rangeClosed(ChunkPos.containing(from.offset(24, 0, 24)), 4).toList();
        chunks.forEach(chunk -> helper.getLevel().setChunkForced(chunk.x(), chunk.z(), true));
        // The game reads the entities a little after the blocks
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        chunks.stream().allMatch(chunk -> helper.getLevel().areEntitiesLoaded(chunk.pack())),
                        "Not loaded"))
                .thenExecute(() -> measure(helper, from)).thenSucceed();
    }

    private static void measure(GameTestHelper helper, BlockPos from) {
        Viewer viewer = Viewer.builder(helper);
        for (BlockPos pos : BlockPos.betweenClosed(from, from.offset(45, 45, 45)))
            helper.getLevel().setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_SKIP_ALL_SIDEEFFECTS);
        viewer.can(() -> viewer.workshop().create(viewer.actor(), null, viewer.level().dimension()));
        viewer.edit(Edit.addPoint(from, viewer.level().dimension()));
        viewer.edit(Edit.addPoint(from.offset(45, 45, 45), viewer.level().dimension()));
        viewer.edit(Edit.move(new BlockPos(0, 46, 0), false));
        long start = System.nanoTime();
        Works.Answer done = viewer.can(() -> viewer.workshop().works().request(viewer.player, Order.Kind.APPLY, null));
        long applied = System.nanoTime();
        viewer.can(() -> viewer.workshop().works().request(viewer.player, Order.Kind.UNDO, null));
        Cromlech.LOGGER.info("Largest change, {} blocks: {} ms to apply, {} ms to undo",
                done.order().changes().changes().size(), (applied - start) / 1_000_000,
                (System.nanoTime() - applied) / 1_000_000);
        for (BlockPos pos : BlockPos.betweenClosed(from, from.offset(45, 45, 45)))
            helper.getLevel().setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_SKIP_ALL_SIDEEFFECTS);
        Viewer.leave(viewer);
    }
}
