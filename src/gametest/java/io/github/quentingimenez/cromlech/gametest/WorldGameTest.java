/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.gametest;

import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.Motion;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.WorldPalette;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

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
}
