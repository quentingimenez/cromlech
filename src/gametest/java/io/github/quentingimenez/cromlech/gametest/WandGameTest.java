/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.gametest;

import io.github.quentingimenez.cromlech.core.Motion;
import io.github.quentingimenez.cromlech.operation.Edit;
import io.github.quentingimenez.cromlech.preview.Paint;
import io.github.quentingimenez.cromlech.project.Height;
import io.github.quentingimenez.cromlech.project.OutlineStyle;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.tool.Wand;
import io.github.quentingimenez.cromlech.world.Content;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** The wand without a block in front of it: every packet is one the game of a player sends. */
public class WandGameTest {
    private static final BlockPos STONE = new BlockPos(3, 1, 5);
    private static final float NORTH = 180;
    private static final int LEFT_OUT = Paint.of(DyeColor.RED);
    private static final int TAKEN_IN = Paint.of(DyeColor.LIME);
    /** The stone and the dirt hide one side of each other. */
    private static final int SIDES = 5;
    private static final int STRIPS_ON_A_SIDE = 4 * 8;
    /** Long enough for the clicks and the wheel, also when the server stops for half a second: the wand rests then. */
    private static final int A_WHILE = 50;

    private static Viewer prepare(GameTestHelper helper) {
        helper.setBlock(STONE, Blocks.STONE);
        Viewer viewer = Viewer.builder(helper);
        viewer.player.setItemInHand(InteractionHand.MAIN_HAND, Wand.create());
        viewer.player.getInventory().setItem(2, new ItemStack(Items.DIAMOND, 5));
        viewer.box(STONE, STONE.above());
        return viewer;
    }

    private static void punch(Viewer viewer) {
        viewer.player.connection.handlePunch(ServerboundPunchPacket.INSTANCE);
    }

    private static void useAir(Viewer viewer, float pitch) {
        viewer.player.connection
                .handleUseItem(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 0, NORTH, pitch));
    }

    /** The wheel only changes the slot in the game of the player: up is one less. */
    private static void slot(Viewer viewer, int slot) {
        viewer.player.connection.handleSetCarriedItem(new ServerboundSetCarriedItemPacket(slot));
    }

    private static Project project(Viewer viewer) {
        return viewer.can(() -> viewer.workshop().current(viewer.actor()));
    }

    private static void swap(Viewer viewer) {
        viewer.player.connection.handlePlayerAction(new ServerboundPlayerActionPacket(
                ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ZERO, Direction.DOWN));
    }

    private static void assertPoints(Viewer viewer, BlockPos... relative) {
        List<BlockPos> wanted = List.of(relative).stream().map(viewer.helper::absolutePos).toList();
        viewer.helper.assertTrue(project(viewer).points().equals(wanted),
                "Points " + project(viewer).points() + " and not " + wanted);
    }

    private static void assertShift(Viewer viewer, BlockPos wanted) {
        BlockPos shift = Content.pos(project(viewer).motion().shift());
        viewer.helper.assertTrue(shift.equals(wanted), "Moved by " + shift + " and not " + wanted);
    }

    @GameTest
    public void eachPunchInTheAirRemovesAPoint(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        viewer.edit(Edit.addPoint(helper.absolutePos(STONE.east()), helper.getLevel().dimension()));
        punch(viewer);
        assertPoints(viewer, STONE, STONE.above());
        // Two quick clicks are two clicks
        punch(viewer);
        assertPoints(viewer, STONE);

        viewer.player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        punch(viewer);
        assertPoints(viewer, STONE);
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** While the button is held on a block, the game says a punch at each tick, and the block again and again. */
    @GameTest(maxTicks = 1000)
    public void longClickOnABlockIsOnlyOneClick(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        for (int i = 0; i < 3; i++)
            viewer.edit(Edit.addPoint(helper.absolutePos(STONE.east(i + 1)), helper.getLevel().dimension()));
        helper.startSequence().thenExecute(() -> {
            int count = project(viewer).points().size();
            attack(viewer, STONE);
            for (int i = 0; i < 4; i++)
                punch(viewer);
            attack(viewer, STONE);
            punch(viewer);
            helper.assertBlockPresent(Blocks.STONE, STONE);
            helper.assertTrue(project(viewer).points().size() == count - 1,
                    "Points went from " + count + " to " + project(viewer).points().size());
        }).thenIdle(A_WHILE).thenExecute(() -> {
            int count = project(viewer).points().size();
            attack(viewer, STONE);
            punch(viewer);
            helper.assertTrue(project(viewer).points().size() == count - 1, "The next click is lost");
            Viewer.leave(viewer);
        }).thenSucceed();
    }

    static void attack(Viewer viewer, BlockPos relative) {
        viewer.player.gameMode.handleBlockBreakAction(viewer.helper.absolutePos(relative),
                ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, Direction.UP, viewer.level().getMaxY(), 0);
    }

    @GameTest
    public void wandHurtsNobody(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        Pig pig = helper.spawn(EntityTypes.PIG, new BlockPos(4, 2, 3));
        InteractionResult result = AttackEntityCallback.EVENT.invoker().interact(viewer.player, helper.getLevel(),
                InteractionHand.MAIN_HAND, pig, null);
        helper.assertTrue(result == InteractionResult.FAIL, "The wand hurts");
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** Before, the frame moves. After, the building does. */
    @GameTest(maxTicks = 1000)
    public void wheelMovesWhatIsSeen(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        viewer.edit(Edit.height(
                Optional.of(new Height(helper.absolutePos(STONE).getY(), helper.absolutePos(STONE).getY() + 1))));
        helper.startSequence().thenExecute(() -> {
            useAir(viewer, 0);
            for (int slot = 0; slot < 9; slot++)
                helper.assertTrue(Wand.isWand(viewer.seesInSlot(slot)), "No wand in the hand on slot " + slot);
            slot(viewer, 8);
            slot(viewer, 7);
        }).thenIdle(A_WHILE).thenExecute(() -> {
            assertPoints(viewer, STONE.north(2), STONE.north(2).above());
            slot(viewer, 8);
        }).thenIdle(A_WHILE).thenExecute(() -> {
            assertPoints(viewer, STONE.north(), STONE.north().above());
            slot(viewer, 0);
        }).thenIdle(A_WHILE).thenExecute(() -> {
            assertPoints(viewer, STONE, STONE.above());
            swap(viewer);
            slot(viewer, 8);
        }).thenIdle(A_WHILE).thenExecute(() -> {
            assertPoints(viewer, STONE, STONE.above());
            assertShift(viewer, new BlockPos(0, 0, -1));
            helper.assertTrue(viewer.sees(STONE.north()).is(Blocks.STONE), "The building is not seen there");
            // Looking up
            viewer.player.absSnapRotationTo(NORTH, -90);
            slot(viewer, 7);
        }).thenIdle(A_WHILE).thenExecute(() -> {
            assertShift(viewer, new BlockPos(0, 1, -1));
            useAir(viewer, -90);
            helper.assertTrue(viewer.seesInSlot(2).is(Items.DIAMOND), "The hotbar is not given back");
            helper.assertTrue(viewer.player.getInventory().getSelectedSlot() == 0, "Another slot is chosen");
            slot(viewer, 1);
        }).thenIdle(A_WHILE).thenExecute(() -> {
            assertShift(viewer, new BlockPos(0, 1, -1));
            helper.assertTrue(viewer.player.getInventory().getSelectedSlot() == 1, "The wheel is still taken");
            helper.assertBlockPresent(Blocks.STONE, STONE);
            Viewer.leave(viewer);
        }).thenSucceed();
    }

    @GameTest(maxTicks = 1000)
    public void punchPutsItBackWhereItWas(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        Project before = project(viewer);
        helper.startSequence().thenExecute(() -> {
            useAir(viewer, 0);
            slot(viewer, 8);
        }).thenIdle(A_WHILE).thenExecute(() -> {
            swap(viewer);
            slot(viewer, 7);
        }).thenIdle(A_WHILE).thenExecute(() -> {
            helper.assertFalse(project(viewer).equals(before), "Nothing moved");
            punch(viewer);
            helper.assertTrue(project(viewer).equals(before), "Not back: " + project(viewer));
            slot(viewer, 6);
        }).thenIdle(A_WHILE).thenExecute(() -> {
            helper.assertTrue(project(viewer).equals(before), "The wheel is still taken");
            Viewer.leave(viewer);
        }).thenSucceed();
    }

    /** In creative mode, the game of the player decides what the slots hold: these are not the real ones. */
    @GameTest
    public void shownWandsNeverReplaceItems(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        useAir(viewer, 0);
        viewer.player.connection
                .handleSetCreativeModeSlot(new ServerboundSetCreativeModeSlotPacket((short) (36 + 2), Wand.create()));
        helper.assertTrue(viewer.player.getInventory().getItem(2).is(Items.DIAMOND), "Items lost");
        helper.assertTrue(viewer.seesInSlot(2).is(Items.DIAMOND), "The hotbar is not given back");
        Stage3GameTest.answerPings(viewer);
        viewer.player.connection.handleSetCreativeModeSlot(
                new ServerboundSetCreativeModeSlotPacket((short) (36 + 3), new ItemStack(Items.DIRT)));
        helper.assertTrue(viewer.player.getInventory().getItem(3).is(Items.DIRT), "Slots stay locked");
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest(maxTicks = 1000)
    public void unreasonableMovesAreRefused(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        int top = helper.getLevel().getMaxY();
        // The stone is at the very top: the air above it may leave the world, the stone may not
        int up = top - helper.absolutePos(STONE).getY();
        viewer.edit(Edit.move(new BlockPos(0, up, 0), false));
        helper.startSequence().thenExecute(() -> {
            swap(viewer);
            useAir(viewer, -90);
            slot(viewer, 8);
        }).thenIdle(A_WHILE).thenExecute(() -> {
            assertShift(viewer, new BlockPos(0, up, 0));
            helper.assertTrue(viewer.told().contains("cromlech.refusal.out_of_world"), "Not told why");
            // Still after: otherwise the next turn of the wheel would move the frame
            helper.assertTrue(viewer.sees(STONE).isAir(), "Not after any more");
            punch(viewer);
            viewer.edit(Edit.clearPoints());
            viewer.forgetPackets();
        }).thenIdle(A_WHILE).thenExecute(() -> {
            useAir(viewer, 0);
            helper.assertTrue(viewer.told().contains("cromlech.refusal.too_few_points"),
                    "Took nothing: " + viewer.told());
            slot(viewer, 1);
            helper.assertTrue(viewer.player.getInventory().getSelectedSlot() == 1, "The wheel is taken");
            Viewer.leave(viewer);
        }).thenSucceed();
    }

    @GameTest(maxTicks = 1000)
    public void losingTheWandLetsGo(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        useAir(viewer, 0);
        viewer.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
        helper.startSequence().thenIdle(A_WHILE).thenExecute(() -> {
            slot(viewer, 4);
            helper.assertTrue(viewer.player.getInventory().getSelectedSlot() == 4, "The wheel is still taken");
            helper.assertTrue(viewer.seesInSlot(2).is(Items.DIAMOND), "The hotbar is not given back");
            Viewer.leave(viewer);
        }).thenSucceed();
    }

    /** A block left out, or taken in, is marked. Back to what the shape says, it is not any more. */
    @GameTest(maxTicks = 1000)
    public void blocksChosenByHandAreMarked(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        BlockPos outside = STONE.east();
        helper.setBlock(outside, Blocks.DIRT);
        viewer.player.setShiftKeyDown(true);
        helper.startSequence().thenExecute(() -> {
            clickBlock(viewer, STONE);
            assertMarked(viewer, LEFT_OUT, SIDES);
            // The light has the color of the line around the selection
            viewer.forgetPackets();
            viewer.workshop().setOutline(viewer.player, false, new OutlineStyle(true, DyeColor.MAGENTA));
            assertMarked(viewer, Paint.of(DyeColor.MAGENTA), SIDES);
            viewer.workshop().setOutline(viewer.player, false, new OutlineStyle(true, DyeColor.RED));
        }).thenIdle(A_WHILE).thenExecute(() -> {
            clickBlock(viewer, STONE);
            assertMarked(viewer, LEFT_OUT, 0);
        }).thenIdle(A_WHILE).thenExecute(() -> {
            helper.setBlock(outside.above(), Blocks.STONE);
            clickBlock(viewer, outside);
            assertMarked(viewer, TAKEN_IN, SIDES - 1);
        }).thenIdle(A_WHILE).thenExecute(() -> {
            clickBlock(viewer, outside);
            assertMarked(viewer, TAKEN_IN, 0);
        }).thenIdle(A_WHILE).thenExecute(() -> {
            // In the air, there is nothing to take
            viewer.forgetPackets();
            punch(viewer);
            helper.assertTrue(viewer.told().equals(List.of("cromlech.refusal.no_block_there")),
                    "Told " + viewer.told());
            Viewer.leave(viewer);
        }).thenSucceed();
    }

    /** A light on each side which is not hidden. The block keeps its color: nothing is drawn over it. */
    private static void assertMarked(Viewer viewer, int color, int sides) {
        long panels = viewer.countPanels(color);
        viewer.helper.assertTrue(panels == sides * STRIPS_ON_A_SIDE, panels + " panels and not on " + sides + " sides");
        boolean isMarked = sides > 0;
        boolean isForgotten = project(viewer).added().isEmpty() && project(viewer).removed().isEmpty();
        viewer.helper.assertTrue(isForgotten != isMarked, "Remembered blocks, should be " + isMarked);
    }

    private static void clickBlock(Viewer viewer, BlockPos relative) {
        viewer.forgetPackets();
        attack(viewer, relative);
        punch(viewer);
    }

    /** The height, and the blocks chosen by hand, follow the frame. */
    @GameTest(maxTicks = 1000)
    public void wholeFrameMoves(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        Height height = new Height(helper.absolutePos(STONE).getY(), helper.absolutePos(STONE).getY() + 3);
        viewer.edit(Edit.height(Optional.of(height)));
        viewer.edit(Edit.chooseBlock(helper.absolutePos(STONE), false));
        viewer.edit(Edit.chooseBlock(helper.absolutePos(STONE.west()), true));
        useAir(viewer, -90);
        slot(viewer, 8);
        // Put before the wheel had time to act
        helper.startSequence().thenIdle(1).thenExecute(() -> slot(viewer, 7)).thenIdle(A_WHILE).thenExecute(() -> {
            slot(viewer, 6);
            useAir(viewer, -90);
            Project project = project(viewer);
            assertPoints(viewer, STONE.above(3), STONE.above(4));
            helper.assertTrue(project.height().equals(Optional.of(new Height(height.bottom() + 3, height.top() + 3))),
                    "The height is " + project.height());
            helper.assertTrue(
                    project.removed().equals(List.of(helper.absolutePos(STONE.above(3))))
                            && project.added().equals(List.of(helper.absolutePos(STONE.west().above(3)))),
                    "The blocks chosen by hand did not follow");
            Viewer.leave(viewer);
        }).thenSucceed();
    }

    /** What was decided for a building is not for the next one. */
    @GameTest
    public void newSelectionForgetsTheLastOne(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        viewer.edit(Edit.ignore("minecraft:dirt"));
        viewer.edit(Edit.height(Optional.of(new Height(0, 5))));
        viewer.edit(Edit.chooseBlock(helper.absolutePos(STONE), false));
        viewer.edit(Edit.chooseBlock(helper.absolutePos(STONE.west()), true));
        viewer.edit(Edit.move(new BlockPos(0, 0, -5), true));
        punch(viewer);
        helper.assertFalse(project(viewer).motion().equals(Motion.NONE), "One point is still there");
        punch(viewer);

        viewer.edit(Edit.addPoint(helper.absolutePos(STONE.east()), helper.getLevel().dimension()));
        Project project = project(viewer);
        helper.assertTrue(project.motion().equals(Motion.NONE) && !project.isCopy(), "Still moved: " + project);
        helper.assertTrue(project.removed().isEmpty() && project.added().isEmpty(), "Old blocks: " + project);
        helper.assertTrue(project.height().isEmpty(), "Old height: " + project);
        helper.assertTrue(project.ignored().contains("minecraft:dirt"), "What is ignored everywhere is lost");
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** The building is often in front of the player: a click on it takes it too. */
    @GameTest(maxTicks = 1000)
    public void afterIsOnlyForTheBuilding(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        Project before = project(viewer);
        swap(viewer);
        helper.startSequence().thenExecute(() -> {
            useBlock(viewer, STONE);
            helper.assertTrue(Wand.isWand(viewer.seesInSlot(5)), "The building is not taken");
            slot(viewer, 8);
        }).thenIdle(A_WHILE).thenExecute(() -> {
            useBlock(viewer, STONE);
            assertShift(viewer, new BlockPos(0, 0, -1));
            helper.assertTrue(project(viewer).points().equals(before.points()), "The points changed");
        }).thenIdle(A_WHILE).thenExecute(() -> {
            for (boolean isSneaking : new boolean[]{false, true}) {
                viewer.player.setShiftKeyDown(isSneaking);
                Project now = project(viewer);
                viewer.forgetPackets();
                punch(viewer);
                helper.assertTrue(viewer.told().equals(List.of("cromlech.refusal.only_before")),
                        "Told " + viewer.told());
                helper.assertTrue(project(viewer).equals(now), "The selection changed");
            }
            Viewer.leave(viewer);
        }).thenSucceed();
    }

    private static void useBlock(Viewer viewer, BlockPos relative) {
        BlockPos pos = viewer.helper.absolutePos(relative);
        viewer.player.absSnapRotationTo(NORTH, 0);
        viewer.player.gameMode.useItemOn(viewer.player, viewer.level(), viewer.player.getMainHandItem(),
                InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
    }
}
