/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.gametest;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import io.github.quentingimenez.cromlech.Limits;
import io.github.quentingimenez.cromlech.apply.Order;
import io.github.quentingimenez.cromlech.apply.Report;
import io.github.quentingimenez.cromlech.apply.Works;
import io.github.quentingimenez.cromlech.core.Runs;
import io.github.quentingimenez.cromlech.operation.Edit;
import io.github.quentingimenez.cromlech.operation.Plan;
import io.github.quentingimenez.cromlech.operation.Selection;
import io.github.quentingimenez.cromlech.project.Height;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.project.ShapeKind;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.Scene;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.HoneycombItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.WeatheringCopper;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.ChiseledBookShelfBlockEntity;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

/** What a plan chooses, where it goes, and what the way back gives. */
public class Stage2GameTest {
    private static final BlockPos ONE = new BlockPos(1, 1, 1);
    private static final int BY = 4;

    private static Works.Answer request(Viewer viewer, Order.Kind kind) {
        return viewer.can(() -> viewer.workshop().works().request(viewer.player, kind, null));
    }

    private static Report done(Viewer viewer, Order.Kind kind) {
        Works.Answer answer = request(viewer, kind);
        viewer.helper.assertTrue(answer.outcome() == Works.Outcome.DONE, kind + " is " + answer);
        return answer.order().report();
    }

    private static Report confirmed(Viewer viewer, Order.Kind kind) {
        Works.Answer answer = request(viewer, kind);
        viewer.helper.assertTrue(answer.outcome() == Works.Outcome.ASKED, kind + " is " + answer);
        viewer.can(() -> viewer.workshop().works().confirm(viewer.player));
        return answer.order().report();
    }

    private static Project project(Viewer viewer) {
        return viewer.can(() -> viewer.workshop().current(viewer.actor()));
    }

    /** These show what they hold in another way than with it. */
    @GameTest
    public void whatIsShownComesBackWithWhatIsHeld(GameTestHelper helper) {
        BlockPos shelf = ONE.east();
        BlockPos jukebox = shelf.east();
        helper.setBlock(ONE, Blocks.LECTERN);
        helper.setBlock(shelf, Blocks.CHISELED_BOOKSHELF);
        helper.setBlock(jukebox, Blocks.JUKEBOX);
        Viewer viewer = Viewer.builder(helper);
        viewer.box(ONE, jukebox);
        viewer.edit(Edit.move(new BlockPos(0, 0, BY), false));
        done(viewer, Order.Kind.APPLY);

        // Filled after the move: undone with it
        placeBook(helper, ONE.south(BY));
        helper.getBlockEntity(shelf.south(BY), ChiseledBookShelfBlockEntity.class).setItem(2,
                new ItemStack(Items.BOOK));
        helper.getBlockEntity(jukebox.south(BY), JukeboxBlockEntity.class)
                .setTheItem(new ItemStack(Items.MUSIC_DISC_CAT));
        done(viewer, Order.Kind.UNDO);
        helper.assertFalse(placeBook(helper, ONE), "The lectern hides its book, and takes another one in its place");
        helper.assertBlockProperty(shelf, BlockStateProperties.SLOT_2_OCCUPIED, true);
        helper.assertBlockProperty(shelf, BlockStateProperties.SLOT_1_OCCUPIED, false);
        helper.assertBlockProperty(jukebox, BlockStateProperties.HAS_RECORD, true);

        // Emptied before doing it again
        LecternBlock.resetBookState(null, helper.getLevel(), helper.absolutePos(ONE), helper.getBlockState(ONE), false);
        helper.getBlockEntity(ONE, LecternBlockEntity.class).setBook(ItemStack.EMPTY);
        helper.getBlockEntity(shelf, ChiseledBookShelfBlockEntity.class).removeItem(2, 1);
        done(viewer, Order.Kind.REDO);
        helper.assertTrue(placeBook(helper, ONE.south(BY)), "The lectern shows a book it does not have");
        helper.assertBlockProperty(shelf.south(BY), BlockStateProperties.SLOT_2_OCCUPIED, false);
        Viewer.leave(viewer);
        helper.succeed();
    }

    private static boolean placeBook(GameTestHelper helper, BlockPos pos) {
        return LecternBlock.tryPlaceBook(null, helper.getLevel(), helper.absolutePos(pos), helper.getBlockState(pos),
                new ItemStack(Items.WRITTEN_BOOK));
    }

    private static void fill(GameTestHelper helper, BlockPos pos, int diamonds) {
        helper.getBlockEntity(pos, BaseContainerBlockEntity.class).setItem(0, new ItemStack(Items.DIAMOND, diamonds));
    }

    private static int diamonds(GameTestHelper helper, BlockPos pos) {
        return helper.getLevel().getBlockEntity(helper.absolutePos(pos)) instanceof BaseContainerBlockEntity container
                ? container.getItem(0).getCount()
                : 0;
    }

    /** As the game does: what is inside stays there. */
    private static void turnInto(GameTestHelper helper, BlockPos pos, Block block) {
        BlockState now = block.withPropertiesOf(helper.getBlockState(pos));
        helper.getLevel().setBlockAndUpdate(helper.absolutePos(pos), now);
    }

    private static Viewer moveCopperChest(GameTestHelper helper) {
        helper.setBlock(ONE, Blocks.COPPER_CHEST.weathering().unaffected());
        fill(helper, ONE, 5);
        Viewer viewer = Viewer.builder(helper);
        viewer.box(ONE, ONE.above());
        viewer.edit(Edit.move(new BlockPos(0, 0, BY), false));
        done(viewer, Order.Kind.APPLY);
        return viewer;
    }

    @GameTest
    public void aCopperChestGetsOlderWithItsItems(GameTestHelper helper) {
        Viewer viewer = moveCopperChest(helper);
        Block old = WeatheringCopper.getNext(helper.getBlockState(ONE.south(BY)).getBlock()).orElseThrow();
        turnInto(helper, ONE.south(BY), old);
        helper.assertTrue(diamonds(helper, ONE.south(BY)) == 5, "The game emptied the chest");
        // Nobody built anything: there is nothing to ask
        done(viewer, Order.Kind.UNDO);
        helper.assertTrue(diamonds(helper, ONE) == 5, "The items are lost");
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void aWaxedChestKeepsItsItems(GameTestHelper helper) {
        Viewer viewer = moveCopperChest(helper);
        BlockPos there = ONE.south(BY);
        turnInto(helper, there, HoneycombItem.getWaxed(helper.getBlockState(there)).orElseThrow().getBlock());
        // The wax goes away: it is told
        Report report = confirmed(viewer, Order.Kind.UNDO);
        helper.assertTrue(report.lost().isEmpty() && report.changedSince().size() == 1, "Told: " + report);
        helper.assertTrue(diamonds(helper, ONE) == 5, "The items are lost");
        done(viewer, Order.Kind.REDO);
        helper.assertTrue(diamonds(helper, there) == 5 && diamonds(helper, ONE) == 0, "Not done again");
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void aBarrelInPlaceOfAChestIsTold(GameTestHelper helper) {
        Viewer viewer = moveCopperChest(helper);
        BlockPos there = ONE.south(BY);
        helper.setBlock(there, Blocks.BARREL);
        fill(helper, there, 7);
        Report report = confirmed(viewer, Order.Kind.UNDO);
        helper.assertTrue(report.lost().equals(List.of(Content.cell(helper.absolutePos(there)))), "Told: " + report);
        helper.assertTrue(diamonds(helper, ONE) == 0, "Items from nowhere");
        done(viewer, Order.Kind.REDO);
        helper.assertBlockPresent(Blocks.BARREL, there);
        helper.assertTrue(diamonds(helper, there) == 7, "The items did not come back");
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** Whatever is typed or read, the server never goes through millions of layers. */
    @GameTest
    public void noHeightGoesOutOfAllWorlds(GameTestHelper helper) {
        Viewer viewer = Viewer.builder(helper);
        viewer.box(ONE, ONE.offset(1, 1, 1));
        viewer.types("cromlech height 0 2147483647");
        viewer.types("cromlech height -2147483648 0");
        helper.assertTrue(project(viewer).height().isEmpty(), "Accepted: " + project(viewer).height());
        viewer.types("cromlech height -2032 2031");
        helper.assertTrue(project(viewer).height().equals(Optional.of(new Height(-2032, 2031))), "Refused");

        // From an old file: the project is still there, and its height is one of a world
        Project old = project(viewer).withHeight(Optional.of(new Height(0, Integer.MAX_VALUE)));
        viewer.cannot("too_large",
                () -> Selection.of(old, new Scene(viewer.level()), Limits.current().largestSelection()));
        JsonObject saved = Project.CODEC.encodeStart(JsonOps.INSTANCE, old).getOrThrow().getAsJsonObject();
        saved.remove("land");
        Project read = Project.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        helper.assertTrue(read.equals(old.withHeight(Optional.of(new Height(0, 2031)))), "Read: " + read);

        viewer.edit(Edit.height(Optional.of(new Height(0, 2031))));
        viewer.cannot("out_of_world", () -> Edit.moveFrame(new BlockPos(0, 1, 0)).apply(project(viewer)));
        viewer.edit(Edit.moveFrame(new BlockPos(0, -1, 0)));
        helper.assertTrue(project(viewer).height().equals(Optional.of(new Height(-1, 2030))), "The frame is stuck");
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** A polygon this large can never be chosen: that it is far away does not matter. */
    @GameTest
    public void aHugePolygonIsRefusedForItsSize(GameTestHelper helper) {
        Viewer viewer = Viewer.builder(helper);
        viewer.box(ONE, ONE.east());
        BlockPos from = helper.absolutePos(ONE);
        viewer.edit(Edit.shape(Optional.of(ShapeKind.POLYGON)));
        viewer.edit(Edit.movePoint(1, from.offset(900, 0, 0), viewer.level().dimension()));
        viewer.edit(Edit.addPoint(from.offset(0, 0, 900), viewer.level().dimension()));
        viewer.cannot("polygon.too_large", () -> Selection.of(project(viewer), new Scene(viewer.level()), 400_000));
        viewer.cannot("not_loaded", () -> Selection.of(project(viewer), new Scene(viewer.level()), 1_000_000));
        Viewer.leave(viewer);
        helper.succeed();
    }

    private static Viewer build(GameTestHelper helper, int width, int depth) {
        BlockPos.betweenClosed(ONE, ONE.offset(width - 1, 0, depth - 1))
                .forEach(pos -> helper.setBlock(pos, Blocks.OAK_PLANKS));
        helper.setBlock(ONE, Blocks.GOLD_BLOCK);
        Viewer viewer = Viewer.builder(helper);
        viewer.standAt(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(0, 5, 0))));
        viewer.box(ONE, ONE.offset(width - 1, 0, depth - 1));
        return viewer;
    }

    /** An even side has its middle between two blocks. */
    @GameTest
    public void aBuildingTurnedOnItselfStaysOnItsPlace(GameTestHelper helper) {
        for (int[] size : new int[][]{{4, 3}, {4, 2}, {3, 3}}) {
            Viewer viewer = build(helper, size[0], size[1]);
            for (Edit edit : List.of(Edit.turn(2), Edit.mirror(true), Edit.mirror(false))) {
                viewer.edit(edit);
                Plan plan = viewer.can(() -> viewer.workshop().plan(project(viewer)));
                helper.assertTrue(new HashSet<>(plan.outlineAfter()).equals(new HashSet<>(plan.outlineBefore())),
                        size[0] + " by " + size[1] + " goes elsewhere: " + project(viewer).motion());
                viewer.edit(Edit.resetMotion());
            }
            Viewer.leave(viewer);
        }
        helper.succeed();
    }

    @GameTest
    public void fourTurnsForRealGiveThePlaceBack(GameTestHelper helper) {
        Viewer viewer = build(helper, 4, 3);
        Project before = project(viewer);
        for (int i = 0; i < 4; i++) {
            viewer.edit(Edit.turn(1));
            done(viewer, Order.Kind.APPLY);
        }
        helper.assertBlockPresent(Blocks.GOLD_BLOCK, ONE);
        helper.assertTrue(project(viewer).points().equals(before.points()), "The frame is at " + project(viewer));
        for (int i = 0; i < 2; i++) {
            viewer.edit(Edit.mirror(true));
            done(viewer, Order.Kind.APPLY);
        }
        helper.assertBlockPresent(Blocks.GOLD_BLOCK, ONE);
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** A leaf where the open air of the building arrives: it neither goes away nor leaves with the building. */
    @GameTest
    public void whatWasThereStaysThere(GameTestHelper helper) {
        BlockPos leaf = ONE.offset(2, 1, 0);
        helper.setBlock(ONE, Blocks.OAK_PLANKS);
        helper.setBlock(ONE.east(), Blocks.OAK_PLANKS);
        helper.setBlock(ONE.above(), Blocks.OAK_PLANKS);
        helper.setBlock(ONE.offset(1, 1, 1), Blocks.OAK_PLANKS);
        helper.setBlock(leaf, Blocks.GRASS_BLOCK);
        Viewer viewer = Viewer.builder(helper);
        viewer.box(ONE, ONE.offset(1, 1, 1));
        viewer.edit(Edit.move(new BlockPos(1, 0, 0), false));
        Project before = project(viewer);
        done(viewer, Order.Kind.APPLY);
        helper.assertBlockPresent(Blocks.GRASS_BLOCK, leaf);
        // Not the planks of the other row, which were there and moved
        helper.assertTrue(
                project(viewer).land().equals(
                        Map.of("minecraft:grass_block", Runs.of(List.of(Content.cell(helper.absolutePos(leaf)))))),
                "Left there: " + project(viewer).land());
        // Without light, it is still what was there
        helper.setBlock(leaf, Blocks.DIRT);
        viewer.edit(Edit.move(new BlockPos(0, 0, 2), false));
        done(viewer, Order.Kind.APPLY);
        helper.assertBlockPresent(Blocks.DIRT, leaf);
        helper.assertBlockPresent(Blocks.OAK_PLANKS, ONE.offset(1, 1, 2));
        helper.assertBlockPresent(Blocks.AIR, leaf.south(2));
        done(viewer, Order.Kind.UNDO);
        // The second move is there again, still to do: the frame follows all the same. A guest stays invited
        Viewer guest = Viewer.builder(helper);
        viewer.edit(Edit.invite(guest.player.nameAndId()));
        done(viewer, Order.Kind.UNDO);
        helper.assertTrue(project(viewer).equals(before.withGuests(project(viewer).guests())),
                "The project did not come back: " + project(viewer));
        helper.assertTrue(project(viewer).isSeenBy(guest.player.getUUID()), "The guest is forgotten");
        Viewer.leave(guest);

        // What is built there since belongs to the building
        done(viewer, Order.Kind.REDO);
        helper.setBlock(leaf, Blocks.BRICKS);
        viewer.edit(Edit.move(new BlockPos(0, 0, 2), false));
        done(viewer, Order.Kind.APPLY);
        helper.assertBlockPresent(Blocks.AIR, leaf);
        helper.assertBlockPresent(Blocks.BRICKS, leaf.south(2));
        viewer.edit(Edit.clearPoints());
        helper.assertTrue(project(viewer).land().isEmpty(), "The next building has the land of this one");
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void theAirOfACaveIsNotCounted(GameTestHelper helper) {
        BlockPos.betweenClosed(ONE, ONE.offset(2, 2, 2)).forEach(pos -> helper.setBlock(pos, Blocks.STONE));
        helper.setBlock(ONE.offset(1, 1, 1), Blocks.CAVE_AIR);
        Viewer viewer = Viewer.builder(helper);
        viewer.box(ONE, ONE.offset(2, 2, 2));
        viewer.edit(Edit.move(new BlockPos(0, 0, BY), false));
        Report report = viewer.can(() -> viewer.workshop().works().look(viewer.player)).order().report();
        helper.assertTrue(report.added() == 26 && report.removed() == 26, "Told: " + report);
        Viewer.leave(viewer);
        helper.succeed();
    }
}
