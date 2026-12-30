/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.gametest;

import io.github.quentingimenez.cromlech.operation.Edit;
import io.github.quentingimenez.cromlech.preview.PreviewMode;
import io.github.quentingimenez.cromlech.preview.Previews;
import io.github.quentingimenez.cromlech.project.OutlineStyle;
import it.unimi.dsi.fastutil.shorts.ShortOpenHashSet;
import it.unimi.dsi.fastutil.shorts.ShortSet;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

public class PreviewGameTest {
    private static final BlockPos STONE = new BlockPos(1, 1, 1);
    private static final BlockPos CHEST = new BlockPos(2, 1, 1);
    private static final BlockPos EAST = new BlockPos(3, 0, 0);
    private static final BlockPos GRASS = STONE.offset(EAST);

    /** A stone and a full chest, which go three blocks to the east, onto a block of moss. */
    private static Viewer prepare(GameTestHelper helper) {
        helper.setBlock(STONE, Blocks.STONE);
        helper.setBlock(CHEST, Blocks.CHEST);
        helper.setBlock(GRASS, Blocks.MOSS_BLOCK);
        helper.getBlockEntity(CHEST, ChestBlockEntity.class).setItem(4, new ItemStack(Items.DIAMOND, 7));
        Viewer viewer = Viewer.builder(helper);
        viewer.box(STONE, CHEST);
        viewer.edit(Edit.move(EAST, false));
        return viewer;
    }

    private static void look(Viewer viewer, PreviewMode mode) {
        viewer.can(() -> {
            viewer.workshop().look(viewer.player, mode);
            return mode;
        });
    }

    private static void assertWorldUntouched(GameTestHelper helper) {
        helper.assertBlockPresent(Blocks.STONE, STONE);
        helper.assertBlockPresent(Blocks.CHEST, CHEST);
        helper.assertBlockPresent(Blocks.MOSS_BLOCK, GRASS);
        helper.assertBlockPresent(Blocks.AIR, CHEST.offset(EAST));
        helper.assertTrue(helper.getBlockEntity(CHEST, ChestBlockEntity.class).getItem(4).getCount() == 7,
                "The items of the chest changed");
    }

    private static void assertSees(Viewer viewer, BlockPos pos, Block block) {
        BlockState seen = viewer.sees(pos);
        viewer.helper.assertTrue(seen.is(block), "Sees " + seen + " and not " + block + " at " + pos);
    }

    private static void assertSeesAfter(Viewer viewer) {
        assertSees(viewer, STONE, Blocks.AIR);
        assertSees(viewer, CHEST, Blocks.AIR);
        assertSees(viewer, GRASS, Blocks.STONE);
        assertSees(viewer, CHEST.offset(EAST), Blocks.CHEST);
    }

    @GameTest
    public void onlyOnePlayerSeesAfter(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        Viewer other = Viewer.builder(helper);
        other.forgetPackets();

        look(viewer, PreviewMode.AFTER);
        assertSeesAfter(viewer);
        for (BlockPos pos : new BlockPos[]{STONE, CHEST, GRASS, CHEST.offset(EAST)})
            helper.assertFalse(other.wasToldAbout(pos), "Somebody else was told about " + pos);
        assertWorldUntouched(helper);

        look(viewer, PreviewMode.BEFORE);
        assertSees(viewer, STONE, Blocks.STONE);
        assertSees(viewer, CHEST, Blocks.CHEST);
        assertSees(viewer, GRASS, Blocks.MOSS_BLOCK);
        assertSees(viewer, CHEST.offset(EAST), Blocks.AIR);
        assertWorldUntouched(helper);
        Viewer.leave(viewer, other);
        helper.succeed();
    }

    @GameTest
    public void changesAreMadeOfGlass(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        look(viewer, PreviewMode.CHANGES);
        assertSees(viewer, STONE, Blocks.STAINED_GLASS.red());
        assertSees(viewer, CHEST, Blocks.STAINED_GLASS.red());
        assertSees(viewer, GRASS, Blocks.STAINED_GLASS.orange());
        assertSees(viewer, CHEST.offset(EAST), Blocks.STAINED_GLASS.lime());
        assertWorldUntouched(helper);
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void previewHoldsWhenTheWorldChanges(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        look(viewer, PreviewMode.AFTER);
        BlockPos hidden = helper.absolutePos(STONE);
        BlockPos beside = helper.absolutePos(STONE.above(2));

        helper.setBlock(STONE, Blocks.GOLD_BLOCK);
        viewer.player.connection.send(new ClientboundBlockUpdatePacket(helper.getLevel(), hidden));
        assertSees(viewer, STONE, Blocks.AIR);

        viewer.player.connection
                .send(ClientboundBlockEntityDataPacket.create(helper.getBlockEntity(CHEST, ChestBlockEntity.class)));
        helper.assertTrue(viewer.seesInside(CHEST) == null, "Told about the chest which is hidden");

        helper.setBlock(STONE.above(2), Blocks.IRON_BLOCK);
        viewer.player.connection.send(new ClientboundBlockUpdatePacket(helper.getLevel(), beside));
        assertSees(viewer, STONE.above(2), Blocks.IRON_BLOCK);

        SectionPos section = SectionPos.of(hidden);
        ShortSet both = new ShortOpenHashSet();
        both.add(SectionPos.sectionRelativePos(hidden));
        viewer.player.connection.send(new ClientboundSectionBlocksUpdatePacket(section, both,
                helper.getLevel().getChunkAt(hidden).getSection(helper.getLevel().getSectionIndex(hidden.getY()))));
        assertSeesAfter(viewer);

        look(viewer, PreviewMode.BEFORE);
        assertSees(viewer, STONE, Blocks.GOLD_BLOCK);
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void eachNewStepIsShownAtOnce(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        look(viewer, PreviewMode.AFTER);
        viewer.edit(Edit.move(new BlockPos(0, 2, 0), false));
        assertSees(viewer, GRASS, Blocks.MOSS_BLOCK);
        assertSees(viewer, CHEST.offset(EAST), Blocks.AIR);
        assertSees(viewer, GRASS.above(2), Blocks.STONE);
        assertSees(viewer, CHEST.offset(EAST).above(2), Blocks.CHEST);
        viewer.edit(Edit.resetMotion());
        assertSees(viewer, STONE, Blocks.STONE);
        assertSees(viewer, GRASS.above(2), Blocks.AIR);
        assertWorldUntouched(helper);
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void hiddenBlocksCannotBeTouched(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        look(viewer, PreviewMode.AFTER);
        viewer.forgetPackets();
        BlockPos hidden = helper.absolutePos(STONE);
        viewer.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIRT));
        viewer.player.gameMode.handleBlockBreakAction(hidden, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK,
                Direction.UP, helper.getLevel().getMaxY(), 0);
        use(viewer, STONE);
        assertWorldUntouched(helper);
        helper.assertBlockPresent(Blocks.AIR, STONE.above());
        helper.assertTrue(viewer.told().contains("cromlech.only_a_preview"), "Not told why");

        look(viewer, PreviewMode.BEFORE);
        use(viewer, STONE);
        helper.assertBlockPresent(Blocks.DIRT, STONE.above());
        Viewer.leave(viewer);
        helper.succeed();
    }

    static void use(Viewer viewer, BlockPos relative) {
        BlockPos pos = viewer.helper.absolutePos(relative);
        viewer.player.gameMode.useItemOn(viewer.player, viewer.level(), viewer.player.getMainHandItem(),
                InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos).add(0, 0.5, 0), Direction.UP, pos, false));
    }

    @GameTest
    public void onlyWhoFliesSeesAfter(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        look(viewer, PreviewMode.AFTER);
        viewer.player.setGameMode(GameType.SURVIVAL);
        viewer.workshop().tick();
        assertSees(viewer, STONE, Blocks.STONE);
        assertSees(viewer, GRASS, Blocks.MOSS_BLOCK);
        helper.assertFalse(Previews.isCovered(viewer.player), "Still covered on foot");
        viewer.cannot("needs_flight", () -> {
            viewer.workshop().look(viewer.player, PreviewMode.AFTER);
            return null;
        });
        look(viewer, PreviewMode.BEFORE);
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** They see nothing there: being thrown back would look like a bug. */
    @GameTest
    public void hiddenWallsLetFlyersThrough(GameTestHelper helper) {
        for (int y = 1; y <= 5; y++)
            for (int z = 0; z <= 7; z++)
                helper.setBlock(new BlockPos(2, y, z), Blocks.STONE);
        Viewer viewer = Viewer.builder(helper);
        viewer.box(new BlockPos(2, 1, 0), new BlockPos(2, 1, 7));
        viewer.edit(Edit.move(new BlockPos(0, 10, 0), false));
        Vec3 start = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(3, 2, 3)));
        Vec3 free = start.add(0.2, 0, 0);
        Vec3 wall = start.add(-0.7, 0, 0);
        viewer.standAt(start);
        helper.assertTrue(this.canFlyTo(viewer, free), "Cannot fly at all");
        helper.assertFalse(this.canFlyTo(viewer, wall), "Went through a wall which is there");
        viewer.standAt(start);
        look(viewer, PreviewMode.AFTER);
        helper.assertTrue(this.canFlyTo(viewer, wall), "Thrown back by a hidden wall");
        Viewer.leave(viewer);
        helper.succeed();
    }

    private boolean canFlyTo(Viewer viewer, Vec3 place) {
        // One move in each tick of the game of the player, and the server only knows the ticks of real connections
        viewer.player.connection.tick();
        viewer.player.connection.handleClientTickEnd(new ServerboundClientTickEndPacket());
        viewer.player.connection.handleMovePlayer(new ServerboundMovePlayerPacket.Pos(place, false, false));
        viewer.helper.assertFalse(viewer.packets().stream().anyMatch(ClientboundDisconnectPacket.class::isInstance),
                "Disconnected");
        return viewer.player.position().closerThan(place, 0.01);
    }

    @GameTest
    public void eachOutlineHasItsColorAndCanBeHidden(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        Set<BlockState> first = this.redrawn(viewer);
        helper.assertTrue(first.contains(Blocks.CONCRETE.red().defaultBlockState()), "No red outline before");
        helper.assertTrue(first.contains(Blocks.CONCRETE.lime().defaultBlockState()), "No green outline after");

        viewer.workshop().setOutline(viewer.player, false, new OutlineStyle(false, DyeColor.RED));
        Set<BlockState> second = this.redrawn(viewer);
        helper.assertFalse(second.contains(Blocks.CONCRETE.red().defaultBlockState()), "The outline is not hidden");
        helper.assertTrue(second.contains(Blocks.CONCRETE.lime().defaultBlockState()), "Both outlines are hidden");

        viewer.workshop().setOutline(viewer.player, false, new OutlineStyle(true, DyeColor.BLUE));
        viewer.workshop().setOutline(viewer.player, true, new OutlineStyle(false, DyeColor.LIME));
        Set<BlockState> third = this.redrawn(viewer);
        helper.assertTrue(third.contains(Blocks.CONCRETE.blue().defaultBlockState()), "The color did not change");
        helper.assertFalse(third.contains(Blocks.CONCRETE.lime().defaultBlockState()), "Outline after not hidden");
        Viewer.leave(viewer);
        helper.succeed();
    }

    private Set<BlockState> redrawn(Viewer viewer) {
        viewer.forgetPackets();
        viewer.workshop().redraw(viewer.player.getUUID());
        return viewer.drawnWith();
    }

    @GameTest
    public void hidingLeavesNothing(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        look(viewer, PreviewMode.AFTER);
        helper.assertTrue(Previews.countDrawn(viewer.player) > 0, "Nothing drawn");
        viewer.workshop().hide(viewer.player);
        helper.assertTrue(Previews.countDrawn(viewer.player) == 0, "Something is still drawn");
        assertSees(viewer, STONE, Blocks.STONE);
        assertSees(viewer, CHEST.offset(EAST), Blocks.AIR);

        look(viewer, PreviewMode.AFTER);
        viewer.withProject(project -> viewer.can(() -> {
            viewer.workshop().delete(viewer.actor(), project.name());
            return null;
        }));
        helper.assertTrue(Previews.countDrawn(viewer.player) == 0, "A deleted project is still drawn");
        assertSees(viewer, STONE, Blocks.STONE);
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** Moved along one side, both outlines have lines at the same place: with the same faces, they would flicker. */
    @GameTest
    public void outlinesHaveNoFaceInCommon(GameTestHelper helper) {
        Viewer viewer = Viewer.builder(helper);
        BlockPos stone = new BlockPos(3, 1, 5);
        helper.setBlock(stone, Blocks.STONE);
        viewer.box(stone, stone.above());
        viewer.edit(Edit.move(new BlockPos(0, 0, -1), false));
        Set<Float> before = viewer.thicknessOf(Blocks.CONCRETE.red());
        Set<Float> after = viewer.thicknessOf(Blocks.CONCRETE.lime());
        helper.assertTrue(before.size() == 1 && after.size() == 1, "Lines of " + before + " and " + after);
        float gap = (after.iterator().next() - before.iterator().next()) / 2;
        // Less than that is not seen from far away
        helper.assertTrue(gap > 0.015, "Only " + gap + " between them");
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** What was shown when the player left is shown again, without the building, and what was hidden stays hidden. */
    @GameTest
    public void comingBackShowsItAgain(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        int drawn = Previews.countDrawn(viewer.player);
        helper.assertTrue(drawn > 0, "Nothing drawn");
        look(viewer, PreviewMode.AFTER);
        viewer.disconnect();
        helper.assertTrue(Previews.countDrawn(viewer.player) == 0, "Still drawn for somebody who left");

        Viewer back = viewer.comeBack();
        helper.assertTrue(Previews.countDrawn(back.player) == drawn,
                "Once back, " + Previews.countDrawn(back.player) + " drawn and not " + drawn);
        helper.assertTrue(back.workshop().mode(back.player.getUUID()) == PreviewMode.BEFORE,
                "The building is not real: it is not shown to somebody who arrives");

        back.workshop().hide(back.player);
        back.disconnect();
        Viewer hidden = back.comeBack();
        helper.assertTrue(Previews.countDrawn(hidden.player) == 0, "It was hidden");
        look(hidden, PreviewMode.BEFORE);
        helper.assertTrue(Previews.countDrawn(hidden.player) == drawn, "It cannot be shown again");
        Viewer.leave(hidden);
        helper.succeed();
    }
}
