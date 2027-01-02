/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.gametest;

import io.github.quentingimenez.cromlech.operation.Edit;
import io.github.quentingimenez.cromlech.preview.PreviewMode;
import io.github.quentingimenez.cromlech.preview.Previews;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.project.ShapeKind;
import io.github.quentingimenez.cromlech.tool.Wand;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignTextSlot;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** What an audit of the preview found: ways around it. */
public class Stage4GameTest {
    private static final BlockPos LOW = new BlockPos(1, 1, 1);
    private static final int EAST = 3;
    private static final BlockPos GROUND = LOW.below().east(EAST);

    private static void look(Viewer viewer, PreviewMode mode) {
        viewer.can(() -> {
            viewer.workshop().look(viewer.player, mode);
            return mode;
        });
    }

    /** Two blocks on the ground, seen three blocks further to the east. */
    private static Viewer moved(GameTestHelper helper) {
        for (int x = 0; x <= 7; x++)
            helper.setBlock(new BlockPos(x, 0, 1), Blocks.STONE);
        Viewer viewer = Viewer.builder(helper);
        viewer.box(LOW, LOW.above());
        viewer.edit(Edit.move(new BlockPos(EAST, 0, 0), false));
        look(viewer, PreviewMode.AFTER);
        return viewer;
    }

    /** From above, straight down: the game says it when a click on a block did nothing. */
    private static void useDown(Viewer viewer, BlockPos feet, Item item) {
        viewer.standAt(Vec3.atBottomCenterOf(viewer.helper.absolutePos(feet)));
        viewer.player.setXRot(90);
        viewer.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item));
        viewer.player.gameMode.useItem(viewer.player, viewer.level(), viewer.player.getMainHandItem(),
                InteractionHand.MAIN_HAND);
    }

    @GameTest
    public void aBucketStaysFullInFrontOfAPreview(GameTestHelper helper) {
        helper.setBlock(LOW, Blocks.STONE);
        helper.setBlock(LOW.above(), Blocks.STONE);
        Viewer viewer = moved(helper);
        useDown(viewer, LOW.above(2).east(EAST), Items.WATER_BUCKET);
        helper.assertBlockPresent(Blocks.AIR, LOW.east(EAST));
        helper.assertTrue(viewer.told().contains("cromlech.only_a_preview"), "Not told why");
        useDown(viewer, LOW.above(2), Items.WATER_BUCKET);
        helper.assertBlockPresent(Blocks.AIR, LOW.above(2));

        // Beside the preview, and once it is hidden
        useDown(viewer, new BlockPos(6, 2, 1), Items.WATER_BUCKET);
        helper.assertBlockPresent(Blocks.WATER, new BlockPos(6, 1, 1));
        helper.setBlock(new BlockPos(6, 1, 1), Blocks.AIR);
        look(viewer, PreviewMode.BEFORE);
        useDown(viewer, LOW.above(2), Items.WATER_BUCKET);
        helper.assertBlockPresent(Blocks.WATER, LOW.above(2));
        helper.setBlock(LOW.above(2), Blocks.AIR);
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** The ground can be clicked around a thin block which is not there. */
    @GameTest
    public void nothingIsPlacedInsideAPreview(GameTestHelper helper) {
        helper.setBlock(LOW, Blocks.OAK_FENCE);
        helper.setBlock(LOW.above(), Blocks.OAK_FENCE);
        Viewer viewer = moved(helper);
        viewer.standAt(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(5, 1, 3))));
        viewer.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIRT));
        place(viewer, GROUND);
        helper.assertBlockPresent(Blocks.AIR, GROUND.above());
        place(viewer, GROUND.east());
        helper.assertBlockPresent(Blocks.DIRT, GROUND.east().above());
        Viewer.leave(viewer);
        helper.succeed();
    }

    private static void place(Viewer viewer, BlockPos ground) {
        BlockPos pos = viewer.helper.absolutePos(ground);
        viewer.player.gameMode.useItemOn(viewer.player, viewer.level(), viewer.player.getMainHandItem(),
                InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos).add(0.4, 0.5, 0.4), Direction.UP, pos, false));
    }

    /**
     * In creative mode, the game breaks the block by itself, and puts a new one back when it is told that it may not.
     */
    @GameTest
    public void aSignKeepsItsTextWhenItIsHit(GameTestHelper helper) {
        helper.setBlock(LOW, Blocks.OAK_SIGN);
        helper.getBlockEntity(LOW, SignBlockEntity.class).updateText(
                text -> text.asMutable().setLine(0, Component.literal("Hello")).asImmutable(), SignTextSlot.FRONT);
        Viewer viewer = moved(helper);
        viewer.standAt(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(3, 1, 3))));
        ServerboundPlayerActionPacket.Action hit = ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK;
        this.checkTextAfter(hit, viewer, new ItemStack(Items.DIRT), LOW.east(EAST));
        this.checkTextAfter(hit, viewer, Wand.create(), LOW.east(EAST));
        look(viewer, PreviewMode.BEFORE);
        this.checkTextAfter(hit, viewer, Wand.create(), LOW);
        // In survival mode, the button is held until the block breaks
        this.checkTextAfter(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, viewer, Wand.create(), LOW);
        helper.assertBlockPresent(Blocks.OAK_SIGN, LOW);
        Viewer.leave(viewer);
        helper.succeed();
    }

    private void checkTextAfter(ServerboundPlayerActionPacket.Action action, Viewer viewer, ItemStack held,
            BlockPos relative) {
        BlockPos pos = viewer.helper.absolutePos(relative);
        viewer.player.setItemInHand(InteractionHand.MAIN_HAND, held);
        viewer.forgetPackets();
        viewer.player.connection.handlePlayerAction(new ServerboundPlayerActionPacket(action, pos, Direction.UP, 1));
        viewer.player.connection.tick();
        boolean isBack = false;
        boolean isTold = false;
        for (Packet<?> packet : viewer.packets()) {
            isBack |= packet instanceof ClientboundBlockChangedAckPacket;
            // Before that, there is no sign to write on
            isTold |= isBack && packet instanceof ClientboundBlockEntityDataPacket data && data.getPos().equals(pos)
                    && data.getTag().toString().contains("Hello");
        }
        viewer.helper.assertTrue(isBack, "The click was not answered");
        viewer.helper.assertTrue(isTold, "Blank sign at " + relative + " after " + action + " with " + held);
    }

    @GameTest
    public void aBundleHidesNothingLess(GameTestHelper helper) {
        helper.setBlock(LOW, Blocks.STONE);
        Viewer viewer = moved(helper);
        viewer.forgetPackets();
        helper.setBlock(LOW.above(4), Blocks.IRON_BLOCK);
        viewer.player.connection.send(new ClientboundBundlePacket(
                List.of(new ClientboundBlockUpdatePacket(helper.getLevel(), helper.absolutePos(LOW)),
                        new ClientboundBlockUpdatePacket(helper.getLevel(), helper.absolutePos(LOW.above(4))))));
        helper.assertTrue(viewer.sees(LOW).isAir(), "Sees " + viewer.sees(LOW) + " after a bundle");
        helper.assertTrue(viewer.sees(LOW.above(4)).is(Blocks.IRON_BLOCK), "The rest of the bundle is lost");
        // Its parts are noted first
        helper.assertTrue(viewer.packets().size() == 3 && viewer.packets().getLast() instanceof ClientboundBundlePacket,
                "No longer one bundle: " + viewer.packets());
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** The whole chunk again, like when the player comes back from far away. */
    @GameTest
    public void aChunkSentAgainKeepsThePreview(GameTestHelper helper) {
        helper.setBlock(LOW, Blocks.STONE);
        Viewer viewer = moved(helper);
        viewer.forgetPackets();
        BlockPos hidden = helper.absolutePos(LOW);
        viewer.player.connection.send(new ClientboundLevelChunkWithLightPacket(helper.getLevel().getChunkAt(hidden),
                helper.getLevel().getLightEngine(), null, null));
        List<Packet<?>> packets = viewer.packets();
        helper.assertTrue(packets.getFirst() instanceof ClientboundLevelChunkWithLightPacket, "No chunk first");
        helper.assertTrue(packets.size() > 1, "Nothing covers the chunk");
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** With another mod, somebody may fly in survival mode. */
    @GameTest
    public void whoeverFliesGoesThroughHiddenWalls(GameTestHelper helper) {
        for (int y = 1; y <= 5; y++)
            for (int z = 0; z <= 7; z++)
                helper.setBlock(new BlockPos(2, y, z), Blocks.STONE);
        Viewer viewer = Viewer.builder(helper);
        viewer.box(new BlockPos(2, 1, 0), new BlockPos(2, 1, 7));
        viewer.edit(Edit.move(new BlockPos(0, 10, 0), false));
        viewer.player.setGameMode(GameType.SURVIVAL);
        viewer.player.getAbilities().mayfly = true;
        viewer.player.getAbilities().flying = true;
        Vec3 start = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(3, 2, 3)));
        Vec3 wall = start.add(-0.7, 0, 0);
        viewer.standAt(start);
        helper.assertFalse(this.canFlyTo(viewer, wall), "Went through a wall which is there");
        viewer.standAt(start);
        look(viewer, PreviewMode.AFTER);
        helper.assertTrue(this.canFlyTo(viewer, wall), "Thrown back by a hidden wall");
        Viewer.leave(viewer);
        helper.succeed();
    }

    private boolean canFlyTo(Viewer viewer, Vec3 place) {
        viewer.player.connection.tick();
        viewer.player.connection.handleClientTickEnd(new ServerboundClientTickEndPacket());
        viewer.player.connection.handleMovePlayer(new ServerboundMovePlayerPacket.Pos(place, false, false));
        return viewer.player.position().closerThan(place, 0.01);
    }

    /** A project too far to be read is tried again each second: it must cost nothing. */
    @GameTest
    public void aFarShapeDoesNotSlowTheServer(GameTestHelper helper) {
        Viewer viewer = Viewer.builder(helper);
        viewer.can(() -> viewer.workshop().create(viewer.actor(), null, viewer.level().dimension()));
        viewer.edit(Edit.shape(Optional.of(ShapeKind.POLYGON)));
        BlockPos middle = helper.absolutePos(LOW).offset(20_000, 0, 20_000);
        for (int i = 0; i < 12; i++) {
            double angle = Math.PI * (i + 0.5) / 6;
            viewer.edit(Edit.addPoint(middle.offset((int) (480 * Math.cos(angle)), 0, (int) (480 * Math.sin(angle))),
                    viewer.level().dimension()));
        }
        // The best of a few: the others play at the same time
        long best = IntStream.range(0, 3).mapToLong(i -> {
            long start = System.nanoTime();
            viewer.workshop().redraw(viewer.player.getUUID());
            return (System.nanoTime() - start) / 1_000_000;
        }).min().orElseThrow();
        helper.assertTrue(best < 100, best + " ms each second");
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** What is covered in one world is not in the next one. */
    @GameTest
    public void anotherWorldIsNotCovered(GameTestHelper helper) {
        helper.setBlock(LOW, Blocks.STONE);
        Viewer viewer = moved(helper);
        ServerLevel here = helper.getLevel();
        PlayerList players = here.getServer().getPlayerList();
        Vec3 place = viewer.player.position();
        players.respawn(viewer.player, false, Entity.RemovalReason.KILLED);
        ServerPlayer again = players.getPlayer(viewer.player.getUUID());
        helper.assertFalse(Previews.isCovered(again), "Still covered after dying");
        helper.assertTrue(Previews.countDrawn(again) > 0, "No outline after dying");

        again.setGameMode(GameType.CREATIVE);
        viewer.can(() -> {
            viewer.workshop().look(again, PreviewMode.AFTER);
            return null;
        });
        helper.assertTrue(Previews.isCovered(again), "Not covered again");
        viewer.forgetPackets();
        again.teleportTo(here.getServer().getLevel(Level.NETHER), 0, 100, 0, EnumSet.noneOf(Relative.class), 0, 0,
                true);
        helper.assertFalse(Previews.isCovered(again), "Covered in the Nether");
        // Giving the real blocks back would put them in the wrong world
        helper.assertFalse(viewer.packets().stream().anyMatch(ClientboundSectionBlocksUpdatePacket.class::isInstance),
                "Told in the Nether about the blocks of the other world");
        helper.assertTrue(Previews.countDrawn(again) == 0, "Outlines in the Nether");
        again.teleportTo(here, place.x, place.y, place.z, EnumSet.noneOf(Relative.class), 0, 0, true);
        helper.assertTrue(Previews.countDrawn(again) > 0, "No outline once back");

        for (Project project : List.copyOf(viewer.workshop().store().all()))
            if (project.owner().equals(again.getUUID()))
                viewer.workshop().store().remove(project.name());
        viewer.deop();
        players.remove(again);
        helper.succeed();
    }
}
