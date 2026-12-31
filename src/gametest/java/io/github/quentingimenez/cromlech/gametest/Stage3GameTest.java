/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.gametest;

import io.github.quentingimenez.cromlech.core.Motion;
import io.github.quentingimenez.cromlech.operation.Edit;
import io.github.quentingimenez.cromlech.preview.PreviewMode;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.tool.Carrying;
import io.github.quentingimenez.cromlech.tool.Wand;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** The wand and the commands where they meet the rest of the game: other screens, other hands, other rights. */
public class Stage3GameTest {
    private static final BlockPos STONE = new BlockPos(3, 1, 5);
    /** The game numbers the hotbar like this in the inventory. */
    private static final int HOTBAR = 36;
    private static final int A_WHILE = 6;
    private static final String LET_GO = "cromlech.carry.ended";

    private static Viewer prepare(GameTestHelper helper) {
        helper.setBlock(STONE, Blocks.STONE);
        Viewer viewer = Viewer.builder(helper);
        viewer.player.setItemInHand(InteractionHand.MAIN_HAND, Wand.create());
        viewer.player.getInventory().setItem(2, new ItemStack(Items.DIAMOND, 5));
        viewer.box(STONE, STONE.above());
        return viewer;
    }

    private static void useAir(Viewer viewer) {
        viewer.player.connection.handleUseItem(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 0, 180, 0));
    }

    private static void slot(Viewer viewer, int slot) {
        viewer.player.connection.handleSetCarriedItem(new ServerboundSetCarriedItemPacket(slot));
    }

    private static void punch(Viewer viewer) {
        viewer.player.connection.handlePunch(ServerboundPunchPacket.INSTANCE);
    }

    private static void act(Viewer viewer, ServerboundPlayerActionPacket.Action action, BlockPos pos) {
        viewer.player.connection.handlePlayerAction(new ServerboundPlayerActionPacket(action, pos, Direction.UP));
    }

    private static void swap(Viewer viewer) {
        act(viewer, ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ZERO);
    }

    private static Project project(Viewer viewer) {
        return viewer.can(() -> viewer.workshop().current(viewer.actor()));
    }

    private static void creativeSlot(Viewer viewer, int slot, ItemStack item) {
        viewer.player.connection
                .handleSetCreativeModeSlot(new ServerboundSetCreativeModeSlotPacket((short) (HOTBAR + slot), item));
    }

    /** The game of the player read everything it was sent, and says so. */
    static void answerPings(Viewer viewer) {
        for (var packet : List.copyOf(viewer.packets()))
            if (packet instanceof ClientboundPingPacket ping)
                viewer.player.connection.handlePong(new ServerboundPongPacket(ping.getId()));
        viewer.forgetPackets();
    }

    private static void assertHolds(Viewer viewer, int slot, ItemStack wanted) {
        ItemStack item = viewer.player.getInventory().getItem(slot);
        viewer.helper.assertTrue(ItemStack.matches(item, wanted), "Slot " + slot + " holds " + item);
    }

    // --- The hotbar shown while something is pushed

    /** Opening the creative inventory, the game says at once what it believes each slot holds. */
    @GameTest
    public void creativeInventoryKeepsTheRealItems(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        ItemStack diamonds = new ItemStack(Items.DIAMOND, 5);
        useAir(viewer);
        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++)
            creativeSlot(viewer, slot, Wand.create());
        assertHolds(viewer, 2, diamonds);
        // Swapped with a wand which is not there, or thrown away
        creativeSlot(viewer, 2, new ItemStack(Items.DIRT));
        creativeSlot(viewer, 2, ItemStack.EMPTY);
        assertHolds(viewer, 2, diamonds);
        helper.assertTrue(viewer.seesInSlot(2).is(Items.DIAMOND), "The hotbar is not given back");
        answerPings(viewer);
        creativeSlot(viewer, 2, new ItemStack(Items.DIRT));
        assertHolds(viewer, 2, new ItemStack(Items.DIRT));
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** Put, then the inventory opened before the game of the player heard of the real hotbar. */
    @GameTest(maxTicks = 100)
    public void lateCreativeSlotsAreRefused(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        useAir(viewer);
        helper.startSequence().thenIdle(A_WHILE).thenExecute(() -> {
            useAir(viewer);
            creativeSlot(viewer, 2, Wand.create());
            assertHolds(viewer, 2, new ItemStack(Items.DIAMOND, 5));
            // An answer to something else
            viewer.player.connection.handlePong(new ServerboundPongPacket(0));
            creativeSlot(viewer, 2, Wand.create());
            assertHolds(viewer, 2, new ItemStack(Items.DIAMOND, 5));
            // A wand is an item like the others
            answerPings(viewer);
            creativeSlot(viewer, 2, Wand.create());
            helper.assertTrue(Wand.isWand(viewer.player.getInventory().getItem(2)), "A wand cannot be copied");
            Viewer.leave(viewer);
        }).thenSucceed();
    }

    // --- What is pushed is not there any more

    private static void assertLetGo(Viewer viewer, String when) {
        viewer.helper.assertTrue(viewer.told().contains(LET_GO), when + ": told " + viewer.told());
        slot(viewer, 1);
        viewer.helper.assertTrue(viewer.player.getInventory().getSelectedSlot() == 1, when + ": the wheel is taken");
        slot(viewer, 0);
    }

    private static void letsGo(GameTestHelper helper, String when, Consumer<Viewer> change) {
        Viewer viewer = prepare(helper);
        useAir(viewer);
        viewer.forgetPackets();
        change.accept(viewer);
        assertLetGo(viewer, when);
        Viewer.leave(viewer);
    }

    @GameTest
    public void changesFromElsewhereLetGo(GameTestHelper helper) {
        letsGo(helper, "Another place", viewer -> viewer.workshop().arrive(viewer.player));
        letsGo(helper, "Edited", viewer -> viewer.edit(Edit.turn(1)));
        letsGo(helper, "Another item", viewer -> {
            viewer.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
            Carrying.tick(viewer.player);
        });
        letsGo(helper, "Hidden", viewer -> viewer.workshop().hide(viewer.player));
        letsGo(helper, "Deleted", viewer -> viewer.can(() -> {
            viewer.workshop().delete(viewer.actor(), project(viewer).name());
            return null;
        }));
        helper.succeed();
    }

    /** The wheel would push the other one, and a left click only put the first one back. */
    @GameTest
    public void openingAnotherProjectLetsGo(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        String other = project(viewer).name();
        viewer.box(STONE, STONE.above(2));
        useAir(viewer);
        List<String> told = viewer.types("cromlech open " + other);
        helper.assertTrue(told.equals(List.of(LET_GO, "cromlech.project.opened")), "Told " + told);
        assertLetGo(viewer, "Another project");
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** The answer to a left click would otherwise bring the project back where the building is not any more. */
    @GameTest
    public void appliedProjectStaysWithItsBuilding(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        viewer.edit(Edit.move(new BlockPos(2, 0, 0), false));
        swap(viewer);
        useAir(viewer);
        List<String> told = viewer.types("cromlech apply");
        helper.assertTrue(told.equals(List.of(LET_GO, "cromlech.work.applied")), "Told " + told);
        helper.assertBlockPresent(Blocks.STONE, STONE.east(2));
        Project after = project(viewer);
        helper.assertTrue(after.points().getFirst().equals(helper.absolutePos(STONE.east(2))), "Did not follow");
        slot(viewer, 1);
        helper.assertTrue(viewer.player.getInventory().getSelectedSlot() == 1, "The wheel is taken");
        helper.assertTrue(project(viewer).equals(after), "The project left its building");
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** Two operators at the same project: the wheel of one lets the other go. */
    @GameTest(maxTicks = 100)
    public void onlyOnePushes(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        Viewer admin = Viewer.builder(helper);
        admin(admin);
        admin.player.setItemInHand(InteractionHand.MAIN_HAND, Wand.create());
        admin.can(() -> admin.workshop().open(admin.actor(), project(viewer).name()));
        useAir(viewer);
        useAir(admin);
        slot(admin, 8);
        helper.startSequence().thenIdle(A_WHILE).thenExecute(() -> {
            assertLetGo(viewer, "Pushed by somebody else");
            helper.assertTrue(Wand.isWand(admin.seesInSlot(5)), "Whoever pushes lost it too");
            Viewer.leave(viewer, admin);
        }).thenSucceed();
    }

    /** On foot, the view goes back to before: the wheel would move the frame and not the building any more. */
    @GameTest(maxTicks = 100)
    public void landingLetsGo(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        viewer.edit(Edit.move(new BlockPos(2, 0, 0), false));
        swap(viewer);
        useAir(viewer);
        viewer.forgetPackets();
        viewer.player.setGameMode(GameType.SURVIVAL);
        viewer.workshop().tick();
        assertLetGo(viewer, "Landed");
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** In the view after, every click is for the building. Without any building, nothing could be started again. */
    @GameTest
    public void deletedProjectLeavesTheViewAfter(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        viewer.edit(Edit.move(new BlockPos(2, 0, 0), false));
        swap(viewer);
        viewer.types("cromlech delete " + project(viewer).name());
        helper.assertTrue(viewer.workshop().mode(viewer.player.getUUID()) == PreviewMode.BEFORE, "Still after");
        PreviewGameTest.use(viewer, STONE);
        helper.assertTrue(project(viewer).points().equals(List.of(helper.absolutePos(STONE))),
                "No new project: " + viewer.told());
        Viewer.leave(viewer);
        helper.succeed();
    }

    // --- The real world

    @GameTest
    public void otherHandDoesNothing(GameTestHelper helper) {
        helper.setBlock(STONE, Blocks.STONE);
        Viewer viewer = Viewer.builder(helper);
        viewer.player.setGameMode(GameType.SURVIVAL);
        viewer.player.setItemInHand(InteractionHand.MAIN_HAND, Wand.create());
        viewer.player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.DIRT, 8));
        viewer.standAt(Vec3.atBottomCenterOf(helper.absolutePos(STONE.west())));
        BlockPos pos = helper.absolutePos(STONE);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos).add(0, 0.5, 0), Direction.UP, pos, false);
        for (InteractionHand hand : InteractionHand.values())
            viewer.player.connection.handleUseItemOn(new ServerboundUseItemOnPacket(hand, hit, 0));
        helper.assertTrue(project(viewer).points().size() == 1, "The click is lost");
        helper.assertTrue(helper.getBlockState(STONE.above()).isAir(), "The other hand placed its block");
        // The game of the player believes that it placed it
        helper.assertTrue(
                viewer.packets().stream()
                        .anyMatch(packet -> packet instanceof ClientboundSetPlayerInventoryPacket item
                                && item.slot() == Inventory.SLOT_OFFHAND && item.contents().getCount() == 8),
                "The block is not given back");

        viewer.player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.ENDER_PEARL, 4));
        viewer.player.connection.handleUseItem(new ServerboundUseItemPacket(InteractionHand.OFF_HAND, 0, 0, 0));
        helper.assertTrue(viewer.player.getOffhandItem().getCount() == 4, "The other hand threw its pearl");
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** The game only remembers which block was hit last, not with what. */
    @GameTest(maxTicks = 300)
    public void wandBreaksNothing(GameTestHelper helper) {
        BlockPos dirt = new BlockPos(4, 4, 5);
        BlockPos pos = helper.absolutePos(dirt);
        helper.setBlock(dirt, Blocks.DIRT);
        Viewer viewer = Viewer.visitor(helper, GameType.SURVIVAL);
        act(viewer, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, pos);
        act(viewer, ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, pos);
        viewer.player.setItemInHand(InteractionHand.MAIN_HAND, Wand.create());
        helper.startSequence().thenExecute(() -> {
            // At once, the game would finish it later by itself
            act(viewer, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, pos);
            act(viewer, ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, pos);
        }).thenIdle(100).thenExecute(() -> {
            helper.assertBlockPresent(Blocks.DIRT, dirt);
            viewer.forgetPackets();
            act(viewer, ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, pos);
            helper.assertBlockPresent(Blocks.DIRT, dirt);
            helper.assertTrue(
                    viewer.packets().stream()
                            .anyMatch(packet -> packet instanceof ClientboundBlockUpdatePacket update
                                    && update.getPos().equals(pos) && update.getBlockState().is(Blocks.DIRT)),
                    "The game of the player is not told that the block is still there");
            viewer.player.connection.handlePlayerAction(new ServerboundPlayerActionPacket(
                    ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, pos, Direction.UP, 7));
            viewer.forgetPackets();
            viewer.player.connection.tick();
            helper.assertTrue(
                    viewer.packets().stream().anyMatch(
                            packet -> packet instanceof ClientboundBlockChangedAckPacket ack && ack.sequence() == 7),
                    "Not acknowledged");
            // With anything else in the hand, the game goes on as usual
            viewer.player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            act(viewer, ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, pos);
            helper.assertTrue(helper.getBlockState(dirt).isAir(), "Nothing can be broken any more");
            Viewer.leave(viewer);
        }).thenSucceed();
    }

    @GameTest
    public void fullInventoryIsTold(GameTestHelper helper) {
        Viewer viewer = Viewer.builder(helper);
        for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++)
            viewer.player.getInventory().setItem(slot, new ItemStack(Items.DIRT));
        List<String> told = viewer.types("cromlech wand");
        helper.assertTrue(told.equals(List.of("cromlech.refusal.no_room")), "Told " + told);
        Viewer.leave(viewer);
        helper.succeed();
    }

    // --- Rights

    private static void admin(Viewer viewer) {
        viewer.level().getServer().getPlayerList().op(viewer.player.nameAndId(),
                Optional.of(LevelBasedPermissionSet.ADMIN), Optional.empty());
    }

    private static void run(Viewer viewer, CommandSourceStack source, Viewer as, String command) {
        viewer.level().getServer().getCommands().performPrefixedCommand(source,
                "execute as " + as.player.getPlainTextName() + " run cromlech " + command);
    }

    @GameTest
    public void nobodyBorrowsRights(GameTestHelper helper) {
        Viewer owner = prepare(helper);
        String name = project(owner).name();
        Viewer admin = Viewer.builder(helper);
        admin(admin);
        Viewer master = Viewer.builder(helper);
        for (Viewer as : List.of(admin, owner)) {
            master.forgetPackets();
            run(master, master.player.createCommandSourceStack(), as, "delete " + name);
            helper.assertTrue(owner.workshop().store().get(name) != null, "Deleted with the rights of another one");
            helper.assertTrue(master.told().equals(List.of("cromlech.refusal.not_allowed")), "Told " + master.told());
        }
        // Themselves, and somebody who may do everything
        run(owner, owner.player.createCommandSourceStack(), owner, "rotate 90");
        helper.assertTrue(project(owner).motion().turns() == 1, "Not for oneself");
        run(admin, admin.player.createCommandSourceStack(), owner, "reset");
        helper.assertTrue(project(owner).motion().equals(Motion.NONE), "Not for an admin");
        run(owner, helper.getLevel().getServer().createCommandSourceStack(), owner, "delete " + name);
        helper.assertTrue(owner.workshop().store().get(name) == null, "Not for the console");
        Viewer.leave(owner, admin, master);
        helper.succeed();
    }

    // --- Points

    /** The point which is held is this one, whatever its number becomes. */
    @GameTest
    public void heldPointKeepsItsPlace(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        viewer.edit(Edit.addPoint(helper.absolutePos(STONE.east()), helper.getLevel().dimension()));
        viewer.can(() -> viewer.workshop().holdOrPut(viewer.player, helper.absolutePos(STONE.above())));
        viewer.edit(Edit.removePoint(0));
        viewer.can(() -> viewer.workshop().holdOrPut(viewer.player, helper.absolutePos(STONE.west())));
        List<BlockPos> wanted = List.of(helper.absolutePos(STONE.west()), helper.absolutePos(STONE.east()));
        helper.assertTrue(project(viewer).points().equals(wanted), "Points " + project(viewer).points());

        viewer.can(() -> viewer.workshop().holdOrPut(viewer.player, helper.absolutePos(STONE.west())));
        viewer.edit(Edit.removePoint(0));
        viewer.cannot("no_point_here",
                () -> viewer.workshop().holdOrPut(viewer.player, helper.absolutePos(STONE.west())));
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void noPointIsLeft(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        viewer.edit(Edit.clearPoints());
        viewer.forgetPackets();
        punch(viewer);
        helper.assertTrue(viewer.told().equals(List.of("cromlech.refusal.no_point_left")), "Told " + viewer.told());
        Viewer.leave(viewer);
        helper.succeed();
    }

    // --- Far projects

    /** Working out a large building again each second, for nothing, slows the server down. */
    @GameTest
    public void farProjectWaitsForItsPlace(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        viewer.edit(Edit.move(new BlockPos(6000, 0, 0), false));
        viewer.forgetPackets();
        viewer.workshop().tick();
        helper.assertTrue(viewer.packets().isEmpty(), "Drawn again for nothing");
        // Next to it is not enough
        helper.getLevel().getChunk(helper.absolutePos(STONE).east(6100));
        viewer.workshop().tick();
        helper.assertTrue(viewer.packets().isEmpty(), "Drawn again because of another place");
        // Those around it too: it may arrive at the edge of a chunk
        for (int x = -16; x <= 16; x += 16)
            for (int z = -16; z <= 16; z += 16)
                helper.getLevel().getChunk(helper.absolutePos(STONE).offset(6000 + x, 0, z));
        viewer.workshop().tick();
        helper.assertFalse(viewer.packets().isEmpty(), "Not drawn once loaded");
        Viewer.leave(viewer);
        helper.succeed();
    }
}
