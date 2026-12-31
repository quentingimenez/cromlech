/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.gametest;

import io.github.quentingimenez.cromlech.Cromlech;
import io.github.quentingimenez.cromlech.apply.Order;
import io.github.quentingimenez.cromlech.apply.Works;
import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.Motion;
import io.github.quentingimenez.cromlech.operation.Edit;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.WorldPalette;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;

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
    @GameTest
    public void theLargestChangeIsMeasured(GameTestHelper helper) {
        Viewer viewer = Viewer.builder(helper);
        BlockPos from = helper.absolutePos(BlockPos.ZERO).above(60);
        for (int x = -2; x <= 5; x++)
            for (int z = -2; z <= 5; z++)
                helper.getLevel().getChunk((from.getX() >> 4) + x, (from.getZ() >> 4) + z);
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
        helper.succeed();
    }
}
