/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.Cromlech;
import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.ChangeSet;
import io.github.quentingimenez.cromlech.core.ChangeSet.Change;
import io.github.quentingimenez.cromlech.core.Changes;
import io.github.quentingimenez.cromlech.core.Hops;
import io.github.quentingimenez.cromlech.core.Motion;
import io.github.quentingimenez.cromlech.core.Spot;
import io.github.quentingimenez.cromlech.core.Trail;
import io.github.quentingimenez.cromlech.gametest.Viewer;
import io.github.quentingimenez.cromlech.operation.Edit;
import io.github.quentingimenez.cromlech.operation.Plan;
import io.github.quentingimenez.cromlech.operation.Refusal;
import io.github.quentingimenez.cromlech.operation.TooLarge;
import io.github.quentingimenez.cromlech.operation.Workshop;
import io.github.quentingimenez.cromlech.preview.PreviewMode;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.Pending;
import io.github.quentingimenez.cromlech.world.Scene;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.decoration.painting.Painting;
import net.minecraft.world.entity.decoration.painting.PaintingVariants;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.ComparatorBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** In the package it tests: a crash and a failure cannot be asked for from outside. */
public class ApplyGameTest {
    /** Changes in the history. */
    private static final int KEPT = 60;
    /** A wall with a chest against it, a torch and an item frame on it, and an armor stand. */
    private static final BlockPos WALL = new BlockPos(1, 1, 2);
    private static final BlockPos CHEST = new BlockPos(1, 1, 3);
    private static final BlockPos TORCH = new BlockPos(1, 2, 3);
    private static final BlockPos STAND = new BlockPos(1, 1, 4);
    private static final int BY = 4;
    private static final int MIDDLE = 2;
    static final String COPY = "cromlech:copy";

    private static Viewer prepare(GameTestHelper helper) {
        helper.setBlock(WALL.below(), Blocks.STONE);
        helper.setBlock(WALL, Blocks.STONE);
        helper.setBlock(WALL.above(), Blocks.STONE);
        fill(helper, CHEST, Blocks.CHEST, 3);
        helper.setBlock(TORCH, Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH));
        Viewer viewer = Viewer.builder(helper);
        viewer.box(WALL, STAND.above());
        viewer.edit(Edit.move(new BlockPos(BY, 0, 0), false));
        return viewer;
    }

    private static void fill(GameTestHelper helper, BlockPos pos, Block block, int diamonds) {
        helper.setBlock(pos, block);
        helper.getBlockEntity(pos, BaseContainerBlockEntity.class).setItem(0, new ItemStack(Items.DIAMOND, diamonds));
    }

    private static int diamonds(GameTestHelper helper, BlockPos pos) {
        return helper.getLevel().getBlockEntity(helper.absolutePos(pos)) instanceof BaseContainerBlockEntity container
                ? container.getItem(0).getCount()
                : -1;
    }

    private static <T extends Entity> List<T> around(GameTestHelper helper, Class<T> type) {
        return helper.getLevel().getEntitiesOfClass(type,
                new AABB(helper.absolutePos(BlockPos.ZERO)).expandTowards(8, 8, 8).inflate(1));
    }

    private static Works works(Viewer viewer) {
        return viewer.workshop().works();
    }

    private static Works.Answer request(Viewer viewer, Order.Kind kind, Works.Outcome wanted) {
        Works.Answer answer = viewer.can(() -> works(viewer).request(viewer.player, kind, null));
        viewer.helper.assertTrue(answer.outcome() == wanted, kind + " is " + answer);
        return answer;
    }

    private static Project project(Viewer viewer) {
        return viewer.can(() -> viewer.workshop().current(viewer.actor()));
    }

    private static void assertMoved(GameTestHelper helper, boolean isMoved, int diamonds) {
        BlockPos by = new BlockPos(BY, 0, 0);
        BlockPos here = isMoved ? by : BlockPos.ZERO;
        BlockPos there = isMoved ? BlockPos.ZERO : by;
        helper.assertBlockPresent(Blocks.STONE, WALL.offset(here));
        helper.assertBlockPresent(Blocks.STONE, WALL.above().offset(here));
        helper.assertBlockPresent(Blocks.WALL_TORCH, TORCH.offset(here));
        helper.assertTrue(diamonds(helper, CHEST.offset(here)) == diamonds,
                "The chest holds " + diamonds(helper, CHEST.offset(here)));
        for (BlockPos pos : List.of(WALL, WALL.above(), TORCH, CHEST))
            helper.assertBlockPresent(Blocks.AIR, pos.offset(there));
        helper.assertItemEntityCountIs(Items.DIAMOND, CHEST, 8, 0);
        helper.assertItemEntityCountIs(Items.TORCH, CHEST, 8, 0);
    }

    @GameTest
    public void applyUndoAndDoAgain(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        Project before = project(viewer);
        int number = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().number();
        assertMoved(helper, true, 3);
        Project after = project(viewer);
        helper.assertTrue(after.points().equals(before.points().stream().map(pos -> pos.east(BY)).toList())
                && after.motion().equals(Motion.NONE), "The project did not follow: " + after);
        viewer.cannot("nothing_to_change", () -> works(viewer).request(viewer.player, Order.Kind.APPLY, null));

        // What the chest holds now comes back, not what it held
        fill(helper, CHEST.east(BY), Blocks.CHEST, 1);
        helper.assertTrue(request(viewer, Order.Kind.UNDO, Works.Outcome.DONE).order().number() == number,
                "Another entry");
        assertMoved(helper, false, 1);
        helper.assertTrue(project(viewer).equals(before), "The project did not come back: " + project(viewer));
        viewer.cannot("nothing_to_undo", () -> works(viewer).request(viewer.player, Order.Kind.UNDO, null));

        fill(helper, CHEST, Blocks.CHEST, 7);
        request(viewer, Order.Kind.REDO, Works.Outcome.DONE);
        assertMoved(helper, true, 7);
        helper.assertTrue(project(viewer).equals(after), "The project did not follow again");
        viewer.cannot("nothing_to_redo", () -> works(viewer).request(viewer.player, Order.Kind.REDO, null));
        request(viewer, Order.Kind.UNDO, Works.Outcome.DONE);
        assertMoved(helper, false, 7);
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** The last one done is the first undone, whatever their numbers are. */
    @GameTest
    public void undoGoesBackInOrder(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        int first = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().number();
        viewer.edit(Edit.move(new BlockPos(0, 2, 0), false));
        int second = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().number();
        for (int number : new int[]{second, first})
            helper.assertTrue(request(viewer, Order.Kind.UNDO, Works.Outcome.DONE).order().number() == number,
                    "Not undone in order");
        assertMoved(helper, false, 3);
        for (int number : new int[]{first, second})
            helper.assertTrue(request(viewer, Order.Kind.REDO, Works.Outcome.DONE).order().number() == number,
                    "Not done again in order");
        helper.assertBlockPresent(Blocks.CHEST, CHEST.east(BY).above(2));
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void decorationsGoAlong(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        BlockPos wall = helper.absolutePos(WALL.above());
        // On the back of the wall: out of the selection
        ItemFrame frame = new ItemFrame(helper.getLevel(), wall.north(), Direction.NORTH);
        frame.setItem(new ItemStack(Items.CLOCK), false);
        ArmorStand stand = helper.spawn(EntityTypes.ARMOR_STAND, STAND);
        stand.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
        stand.setYRot(90);
        // On another wall, which stays
        helper.setBlock(new BlockPos(1, 2, 6), Blocks.STONE);
        ItemFrame other = new ItemFrame(helper.getLevel(), helper.absolutePos(new BlockPos(1, 2, 5)), Direction.NORTH);
        helper.getLevel().addFreshEntity(frame);
        helper.getLevel().addFreshEntity(other);
        Vec3 from = frame.position();

        Report report = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().report();
        helper.assertTrue(report.decorations() == 2, "Decorations: " + report);
        ItemFrame moved = (ItemFrame) helper.getLevel().getEntity(frame.getUUID());
        helper.assertTrue(moved != null && moved.position().equals(from.add(BY, 0, 0))
                && moved.getDirection() == Direction.NORTH && moved.survives(), "The frame is " + moved);
        helper.assertTrue(helper.getLevel().getEntity(stand.getUUID()) instanceof ArmorStand there
                && there.blockPosition().equals(helper.absolutePos(STAND.east(BY))) && there.getYRot() == 90
                && there.getItemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET), "The stand did not go along");
        helper.assertTrue(!other.isRemoved() && other.blockPosition().equals(helper.absolutePos(new BlockPos(1, 2, 5))),
                "The other frame moved");

        // What the frame shows now comes back with it
        moved.setItem(new ItemStack(Items.COMPASS), false);
        request(viewer, Order.Kind.UNDO, Works.Outcome.DONE);
        helper.assertTrue(helper.getLevel().getEntity(frame.getUUID()) instanceof ItemFrame back
                && back.position().equals(from) && back.getItem().is(Items.COMPASS), "The frame did not come back");
        helper.assertTrue(around(helper, ItemFrame.class).size() == 2 && around(helper, ArmorStand.class).size() == 1,
                "Some decorations are there twice");

        // One which was taken away stays away
        helper.getLevel().getEntity(stand.getUUID()).discard();
        request(viewer, Order.Kind.REDO, Works.Outcome.DONE);
        helper.assertTrue(around(helper, ArmorStand.class).isEmpty(), "The stand came back from nowhere");
        around(helper, ItemFrame.class).forEach(Entity::discard);
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** Grass with dirt under it, two blocks lower to the east. A house of planks takes the place of some grass. */
    private static Viewer prepareGround(GameTestHelper helper) {
        for (int x = 0; x < 8; x++)
            for (int z = 0; z < 8; z++) {
                int top = x < 5 ? 3 : 1;
                for (int y = 0; y < top; y++)
                    helper.setBlock(new BlockPos(x, y, z), Blocks.DIRT);
                helper.setBlock(new BlockPos(x, top, z),
                        Blocks.GRASS_BLOCK.defaultBlockState().setValue(BlockStateProperties.SNOWY, x < 5));
            }
        BlockPos.betweenClosed(HOUSE, HOUSE.offset(1, 1, 1)).forEach(pos -> helper.setBlock(pos, Blocks.OAK_PLANKS));
        Viewer viewer = Viewer.builder(helper);
        viewer.standAt(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(0, 6, 0))));
        viewer.box(HOUSE, HOUSE.offset(1, 1, 1));
        viewer.edit(Edit.move(new BlockPos(BY, 0, 0), false));
        viewer.edit(Edit.healGround(true));
        return viewer;
    }

    private static final BlockPos HOUSE = new BlockPos(1, 3, 3);

    @GameTest
    public void theGroundIsMended(GameTestHelper helper) {
        Viewer viewer = prepareGround(helper);
        BlockPos under = HOUSE.east(BY).below();
        Order order = viewer.can(() -> works(viewer).look(viewer.player)).order();
        // The hole is smaller than somebody: only the ground is there
        Vec3 hole = Vec3.atLowerCornerOf(helper.absolutePos(under));
        helper.assertTrue(
                order.space().holds(new Spot(hole.x + 0.2, hole.y + 0.1, hole.z + 0.2),
                        new Spot(hole.x + 0.8, hole.y + 0.9, hole.z + 0.8)),
                "Nobody is watched where the ground arrives");

        request(viewer, Order.Kind.APPLY, Works.Outcome.DONE);
        for (BlockPos pos : List.of(HOUSE, HOUSE.offset(1, 0, 1))) {
            helper.assertBlockPresent(Blocks.GRASS_BLOCK, pos);
            helper.assertBlockProperty(pos, BlockStateProperties.SNOWY, false);
            helper.assertBlockPresent(Blocks.AIR, pos.above());
            helper.assertBlockPresent(Blocks.OAK_PLANKS, pos.east(BY));
            helper.assertBlockPresent(Blocks.DIRT, pos.east(BY).below());
        }
        // Grass grows on what is in the light: nobody built there
        helper.setBlock(under, Blocks.GRASS_BLOCK);
        request(viewer, Order.Kind.UNDO, Works.Outcome.DONE);
        helper.assertBlockPresent(Blocks.AIR, under);
        helper.assertBlockPresent(Blocks.OAK_PLANKS, HOUSE);
        request(viewer, Order.Kind.REDO, Works.Outcome.DONE);
        helper.setBlock(under, Blocks.STONE);
        request(viewer, Order.Kind.UNDO, Works.Outcome.ASKED);
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** The ground may be much larger than the building. */
    @GameTest
    public void tooMuchGroundIsRefused(GameTestHelper helper) {
        Viewer viewer = prepareGround(helper);
        viewer.edit(Edit.move(new BlockPos(0, 4, 0), false));
        // Eight blocks: sixteen changes, and twenty more of dirt under them
        viewer.cannot("too_large", () -> Plan.of(project(viewer), new Scene(helper.getLevel()), 8));
        viewer.edit(Edit.healGround(false));
        viewer.can(() -> Plan.of(project(viewer), new Scene(helper.getLevel()), 8));
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** What a frame shows and what a stand wears would exist twice. */
    @GameTest
    public void aCopyHasItsOwnDecorations(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        viewer.edit(Edit.move(BlockPos.ZERO, true));
        ItemFrame frame = new ItemFrame(helper.getLevel(), helper.absolutePos(WALL.above()).north(), Direction.NORTH);
        frame.setItem(new ItemStack(Items.CLOCK), false);
        helper.getLevel().addFreshEntity(frame);
        ArmorStand stand = helper.spawn(EntityTypes.ARMOR_STAND, STAND);
        stand.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));

        Report report = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().report();
        helper.assertTrue(report.decorations() == 2, "Decorations: " + report);
        ItemFrame copy = copyOf(helper, frame);
        assertCopies(helper, frame, stand);

        // Undone, only the copies go away
        request(viewer, Order.Kind.UNDO, Works.Outcome.DONE);
        helper.assertTrue(around(helper, ItemFrame.class).equals(List.of(frame))
                && around(helper, ArmorStand.class).equals(List.of(stand)), "The copies are still there");
        helper.assertTrue(helper.getLevel().getEntity(copy.getUUID()) == null, "The copy is still there");
        request(viewer, Order.Kind.REDO, Works.Outcome.DONE);
        assertCopies(helper, frame, stand);

        // Once more at the same place, for a block which is missing: these are there already
        helper.setBlock(WALL.east(BY), Blocks.AIR);
        report = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().report();
        helper.assertTrue(report.decorations() == 0, "Twice at the same place: " + report);
        assertCopies(helper, frame, stand);
        request(viewer, Order.Kind.UNDO, Works.Outcome.DONE);
        assertCopies(helper, frame, stand);
        helper.setBlock(WALL.east(BY), Blocks.STONE);

        // What was put there since would be lost
        copyOf(helper, frame).setItem(new ItemStack(Items.DIAMOND), false);
        Report lost = request(viewer, Order.Kind.UNDO, Works.Outcome.ASKED).order().report();
        helper.assertTrue(lost.lost().equals(List.of(Content.cell(copyOf(helper, frame).blockPosition()))),
                "Lost: " + lost);
        viewer.can(() -> works(viewer).confirm(viewer.player));
        helper.assertTrue(around(helper, ItemFrame.class).equals(List.of(frame)), "The copy is still there");
        frame.discard();
        Viewer.leave(viewer);
        helper.succeed();
    }

    private static ItemFrame copyOf(GameTestHelper helper, ItemFrame frame) {
        return around(helper, ItemFrame.class).stream().filter(other -> other != frame).findFirst()
                .orElseThrow(() -> helper.assertionException(Component.literal("The frame has no copy")));
    }

    private static void assertCopies(GameTestHelper helper, ItemFrame frame, ArmorStand stand) {
        helper.assertTrue(!frame.isRemoved() && frame.getItem().is(Items.CLOCK) && !stand.isRemoved()
                && stand.getItemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET), "The first ones changed");
        ItemFrame copy = copyOf(helper, frame);
        helper.assertTrue(
                copy.position().equals(frame.position().add(BY, 0, 0)) && copy.getItem().isEmpty()
                        && around(helper, ItemFrame.class).size() == 2,
                "The copy is " + copy + " with " + copy.getItem());
        List<ArmorStand> stands = around(helper, ArmorStand.class);
        helper.assertTrue(
                stands.size() == 2
                        && stands.stream().filter(other -> other != stand)
                                .allMatch(other -> other.position().equals(stand.position().add(BY, 0, 0))
                                        && other.getItemBySlot(EquipmentSlot.HEAD).isEmpty()),
                "The stands are " + stands);
    }

    /** Four blocks wide: its place is not in the middle of what it covers. */
    @GameTest
    public void paintingsTurnWithTheirWall(GameTestHelper helper) {
        for (int turn = 0; turn < 4; turn++) {
            for (boolean isMirrored : new boolean[]{false, true}) {
                // As large as the painting: it holds nowhere else
                List<BlockPos> wall = BlockPos.betweenClosedStream(new BlockPos(2, 1, 4), new BlockPos(5, 2, 4))
                        .map(BlockPos::immutable).toList();
                wall.forEach(pos -> helper.setBlock(pos, Blocks.STONE));
                Painting painting = wall.stream()
                        .map(pos -> new Painting(helper.getLevel(), helper.absolutePos(pos.north()), Direction.NORTH,
                                helper.getLevel().registryAccess().lookupOrThrow(Registries.PAINTING_VARIANT)
                                        .getOrThrow(PaintingVariants.FIGHTERS)))
                        .filter(Painting::survives).findFirst().orElseThrow();
                helper.getLevel().addFreshEntity(painting);
                Viewer viewer = Viewer.builder(helper);
                viewer.standAt(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(0, 1, 0))));
                viewer.box(wall.getFirst(), wall.getLast());
                viewer.edit(Edit.move(new BlockPos(0, 3, 0), false));
                for (int i = 0; i < turn; i++)
                    viewer.edit(Edit.turn(1));
                if (isMirrored)
                    viewer.edit(Edit.mirror(true));
                request(viewer, Order.Kind.APPLY, Works.Outcome.DONE);
                List<Painting> paintings = around(helper, Painting.class);
                helper.assertTrue(paintings.size() == 1 && paintings.getFirst().survives(),
                        "Turned " + turn + ", mirrored " + isMirrored + ": " + paintings);
                request(viewer, Order.Kind.UNDO, Works.Outcome.DONE);
                paintings = around(helper, Painting.class);
                helper.assertTrue(
                        paintings.size() == 1
                                && paintings.getFirst().getBoundingBox().equals(painting.getBoundingBox()),
                        "Not back: " + paintings);
                paintings.getFirst().discard();
                Viewer.leave(viewer);
            }
        }
        helper.succeed();
    }

    @GameTest
    public void lostItemsMustBeConfirmed(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        BlockPos barrel = CHEST.east(BY);
        fill(helper, barrel, Blocks.BARREL, 9);
        Report report = request(viewer, Order.Kind.APPLY, Works.Outcome.ASKED).order().report();
        helper.assertTrue(report.lost().equals(List.of(Content.cell(helper.absolutePos(barrel)))), "Lost: " + report);
        helper.assertTrue(diamonds(helper, barrel) == 9 && diamonds(helper, CHEST) == 3, "It did not wait");

        helper.assertTrue(works(viewer).cancel(viewer.player) != null, "Nothing to cancel");
        viewer.cannot("nothing_to_confirm", () -> works(viewer).confirm(viewer.player));
        request(viewer, Order.Kind.APPLY, Works.Outcome.ASKED);
        // Agreeing is only about what was told
        BlockPos other = WALL.east(BY);
        fill(helper, other, Blocks.BARREL, 2);
        Works.Answer again = viewer.can(() -> works(viewer).confirm(viewer.player));
        helper.assertTrue(again.outcome() == Works.Outcome.ASKED && again.order().report().lost().size() == 2,
                "Confirmed without telling: " + again);
        Works.Answer done = viewer.can(() -> works(viewer).confirm(viewer.player));
        helper.assertTrue(done.outcome() == Works.Outcome.DONE, "Not done: " + done);
        helper.assertTrue(diamonds(helper, barrel) == 3, "The chest is not there");

        request(viewer, Order.Kind.UNDO, Works.Outcome.DONE);
        helper.assertTrue(diamonds(helper, barrel) == 9 && diamonds(helper, other) == 2 && diamonds(helper, CHEST) == 3,
                "Not everything came back");
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void whatWouldFallMustBeConfirmed(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        // One which stays on a wall which goes
        BlockPos left = WALL.above().west();
        helper.setBlock(left, Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.WEST));
        // Sand whose support goes, and some which hangs in the air already where the wall arrives
        BlockPos sand = WALL.above(2);
        helper.setBlock(sand, Blocks.SAND);
        helper.getLevel().setBlock(helper.absolutePos(new BlockPos(6, 2, 2)), Blocks.SAND.defaultBlockState(),
                Block.UPDATE_SKIP_ALL_SIDEEFFECTS);
        viewer.box(WALL, STAND.above());
        viewer.edit(Edit.move(new BlockPos(BY, 0, 0), false));
        viewer.edit(Edit.chooseBlock(helper.absolutePos(sand), false));
        List<Cell> loose = request(viewer, Order.Kind.APPLY, Works.Outcome.ASKED).order().report().loose();
        helper.assertTrue(loose.size() == 2 && loose.contains(Content.cell(helper.absolutePos(left)))
                && loose.contains(Content.cell(helper.absolutePos(sand))), "Loose: " + loose);
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void onlyWhatWasShownIsApplied(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        viewer.can(() -> {
            viewer.workshop().look(viewer.player, PreviewMode.AFTER);
            return null;
        });
        helper.setBlock(WALL.above(), Blocks.GOLD_BLOCK);
        viewer.cannot("changed_since_shown", () -> works(viewer).request(viewer.player, Order.Kind.APPLY, null));
        helper.assertBlockPresent(Blocks.GOLD_BLOCK, WALL.above());
        helper.assertTrue(viewer.sees(WALL.above().east(BY)).is(Blocks.GOLD_BLOCK), "It is not shown again");
        request(viewer, Order.Kind.APPLY, Works.Outcome.DONE);
        helper.assertBlockPresent(Blocks.GOLD_BLOCK, WALL.above().east(BY));
        helper.assertTrue(viewer.workshop().mode(viewer.player.getUUID()) == PreviewMode.BEFORE, "Still a preview");
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void itWaitsUntilNobodyIsInside(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        Viewer visitor = Viewer.visitor(helper, GameType.SURVIVAL);
        visitor.standAt(Vec3.atBottomCenterOf(helper.absolutePos(CHEST.above())));
        visitor.forgetPackets();
        request(viewer, Order.Kind.APPLY, Works.Outcome.WAITING);
        // Somebody else does something meanwhile
        Viewer other = Viewer.builder(helper);
        helper.setBlock(new BlockPos(7, 1, 0), Blocks.STONE);
        other.box(new BlockPos(7, 1, 0), new BlockPos(7, 1, 0).above());
        other.edit(Edit.move(new BlockPos(0, 2, 0), false));
        request(other, Order.Kind.APPLY, Works.Outcome.DONE);
        helper.assertTrue(visitor.told().contains("cromlech.work.step_out"), "Not asked to step out");
        helper.runAfterDelay(5, () -> {
            assertMoved(helper, false, 3);
            visitor.standAt(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(3, 1, 7))));
        });
        helper.runAfterDelay(10, () -> {
            assertMoved(helper, true, 3);
            helper.assertTrue(viewer.told().contains("cromlech.work.applied"), "Not told");
            Viewer.leave(viewer, visitor, other);
            helper.succeed();
        });
    }

    /**
     * A post and a roof on a floor, which arrive where the same floor is already: only the post and the roof change.
     */
    private static Viewer prepareOnTheSameFloor(GameTestHelper helper) {
        for (BlockPos pos : BlockPos.betweenClosed(new BlockPos(1, 1, 1), new BlockPos(2, 1, 3)))
            for (int x : new int[]{0, BY})
                helper.setBlock(pos.east(x), Blocks.STONE);
        helper.setBlock(new BlockPos(1, 2, 1), Blocks.OAK_PLANKS);
        helper.setBlock(new BlockPos(2, 5, 1), Blocks.OAK_PLANKS);
        Viewer viewer = Viewer.builder(helper);
        viewer.box(new BlockPos(1, 1, 1), new BlockPos(2, 5, 3));
        viewer.edit(Edit.move(new BlockPos(BY, 0, 0), false));
        return viewer;
    }

    private static void standOn(Viewer viewer, BlockPos floor) {
        viewer.standAt(Vec3.atBottomCenterOf(viewer.helper.absolutePos(floor.above())));
    }

    /** Under the roof which arrives, and where nothing changes: inside the outline is inside. */
    @GameTest
    public void itWaitsForThoseWhereItArrives(GameTestHelper helper) {
        Viewer viewer = prepareOnTheSameFloor(helper);
        Viewer visitor = Viewer.visitor(helper, GameType.SURVIVAL);
        BlockPos away = new BlockPos(3, 0, 6);
        for (BlockPos floor : List.of(new BlockPos(2, 1, 1), new BlockPos(2, 1, 3))) {
            for (int x : new int[]{BY, 0}) {
                standOn(visitor, floor.east(x));
                visitor.forgetPackets();
                request(viewer, Order.Kind.APPLY, Works.Outcome.WAITING);
                helper.assertTrue(visitor.told().contains("cromlech.work.step_out"), "Not asked to step out");
            }
        }
        standOn(visitor, away);
        request(viewer, Order.Kind.APPLY, Works.Outcome.DONE);
        for (int x : new int[]{0, BY}) {
            standOn(visitor, new BlockPos(2 + x, 1, 3));
            request(viewer, Order.Kind.UNDO, Works.Outcome.WAITING);
        }
        standOn(visitor, away);
        request(viewer, Order.Kind.UNDO, Works.Outcome.DONE);
        helper.assertBlockPresent(Blocks.OAK_PLANKS, new BlockPos(2, 5, 1));
        Viewer.leave(viewer, visitor);
        helper.succeed();
    }

    /** What is copied does not change: only its copy is in the way of somebody. */
    @GameTest
    public void aCopyWaitsOnlyWhereItArrives(GameTestHelper helper) {
        Viewer viewer = prepareOnTheSameFloor(helper);
        viewer.edit(Edit.resetMotion());
        viewer.edit(Edit.move(new BlockPos(BY, 0, 0), true));
        standOn(viewer, new BlockPos(2 + BY, 1, 3));
        request(viewer, Order.Kind.APPLY, Works.Outcome.WAITING);
        standOn(viewer, new BlockPos(2, 1, 3));
        request(viewer, Order.Kind.APPLY, Works.Outcome.DONE);
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void whatChangedWhileWaitingIsNotDone(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        viewer.standAt(Vec3.atBottomCenterOf(helper.absolutePos(CHEST.above())));
        request(viewer, Order.Kind.APPLY, Works.Outcome.WAITING);
        helper.setBlock(WALL.above(), Blocks.GOLD_BLOCK);
        viewer.standAt(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(3, 1, 7))));
        helper.runAfterDelay(5, () -> {
            helper.assertBlockPresent(Blocks.GOLD_BLOCK, WALL.above());
            helper.assertTrue(viewer.told().contains("cromlech.refusal.changed_while_waiting"), "Not told");
            Viewer.leave(viewer);
            helper.succeed();
        });
    }

    @GameTest
    public void buildingSinceMustBeConfirmed(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        request(viewer, Order.Kind.APPLY, Works.Outcome.DONE);
        helper.setBlock(WALL, Blocks.GOLD_BLOCK);
        Report report = request(viewer, Order.Kind.UNDO, Works.Outcome.ASKED).order().report();
        helper.assertTrue(report.changedSince().equals(List.of(Content.cell(helper.absolutePos(WALL)))),
                "Changed: " + report);
        helper.assertBlockPresent(Blocks.GOLD_BLOCK, WALL);
        Works.Answer done = viewer.can(() -> works(viewer).confirm(viewer.player));
        helper.assertTrue(done.outcome() == Works.Outcome.DONE, "Not done: " + done);
        assertMoved(helper, false, 3);
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void rightsAreChecked(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        Viewer other = Viewer.builder(helper);
        int number = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().number();
        other.cannot("not_yours", () -> works(other).request(other.player, Order.Kind.UNDO, number));
        other.cannot("nothing_to_undo", () -> works(other).request(other.player, Order.Kind.UNDO, null));
        viewer.deop();
        viewer.cannot("not_allowed", () -> works(viewer).request(viewer.player, Order.Kind.UNDO, number));
        viewer.op();
        request(viewer, Order.Kind.UNDO, Works.Outcome.DONE);
        // Taken away between the question and the answer
        fill(helper, CHEST.east(BY), Blocks.BARREL, 9);
        request(viewer, Order.Kind.APPLY, Works.Outcome.ASKED);
        viewer.deop();
        viewer.cannot("not_allowed", () -> works(viewer).confirm(viewer.player));
        assertBarrel(helper);
        viewer.op();
        Viewer.leave(viewer, other);
        helper.succeed();
    }

    private static Viewer prepareCopy(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        viewer.edit(Edit.resetMotion());
        viewer.edit(Edit.move(new BlockPos(BY, 0, 0), true));
        return viewer;
    }

    private static void assertCopied(GameTestHelper helper) {
        for (BlockPos pos : List.of(WALL, WALL.east(BY)))
            helper.assertBlockPresent(Blocks.STONE, pos);
    }

    /** What exists twice is more than what moves: undoing it takes it away, and doing it again does not. */
    @GameTest
    public void copyingNeedsItsOwnPermission(GameTestHelper helper) {
        Viewer viewer = prepareCopy(helper);
        viewer.decide(COPY, false);
        viewer.cannot("copy_not_allowed", () -> works(viewer).request(viewer.player, Order.Kind.APPLY, null));
        assertMoved(helper, false, 3);
        viewer.decide(COPY, true);
        int number = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().number();
        assertCopied(helper);
        viewer.decide(COPY, false);
        request(viewer, Order.Kind.UNDO, Works.Outcome.DONE);
        assertMoved(helper, false, 3);
        for (Integer one : Arrays.asList(null, number))
            viewer.cannot("copy_not_allowed", () -> works(viewer).request(viewer.player, Order.Kind.REDO, one));
        assertMoved(helper, false, 3);
        viewer.decide(COPY, true);
        request(viewer, Order.Kind.REDO, Works.Outcome.DONE);
        assertCopied(helper);
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** Somebody who is no operator, and got the other permissions one by one. */
    @GameTest
    public void applyIsEnoughToMoveAndNotToCopy(GameTestHelper helper) {
        Viewer viewer = prepareCopy(helper);
        viewer.deop();
        viewer.decide("cromlech:use", true);
        viewer.decide("cromlech:apply", true);
        List<String> told = viewer.types("cromlech apply");
        helper.assertTrue(told.equals(List.of("cromlech.refusal.copy_not_allowed")), "Told " + told);
        assertMoved(helper, false, 3);
        viewer.edit(Edit.move(BlockPos.ZERO, false));
        request(viewer, Order.Kind.APPLY, Works.Outcome.DONE);
        assertMoved(helper, true, 3);
        request(viewer, Order.Kind.UNDO, Works.Outcome.DONE);
        request(viewer, Order.Kind.REDO, Works.Outcome.DONE);
        assertMoved(helper, true, 3);
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void copyingIsCheckedAgainWhenItIsConfirmed(GameTestHelper helper) {
        Viewer viewer = prepareCopy(helper);
        fill(helper, CHEST.east(BY), Blocks.BARREL, 9);
        request(viewer, Order.Kind.APPLY, Works.Outcome.ASKED);
        viewer.decide(COPY, false);
        viewer.cannot("copy_not_allowed", () -> works(viewer).confirm(viewer.player));
        assertBarrel(helper);
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void copyingIsCheckedAgainAfterWaiting(GameTestHelper helper) {
        Viewer viewer = prepareCopy(helper);
        viewer.standAt(Vec3.atBottomCenterOf(helper.absolutePos(CHEST.east(BY).above())));
        request(viewer, Order.Kind.APPLY, Works.Outcome.WAITING);
        viewer.decide(COPY, false);
        viewer.standAt(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(3, 1, 7))));
        helper.runAfterDelay(5, () -> {
            assertMoved(helper, false, 3);
            helper.assertTrue(viewer.told().contains("cromlech.refusal.copy_not_allowed"), "Told " + viewer.told());
            Viewer.leave(viewer);
            helper.succeed();
        });
    }

    /** It is not the copy which was asked for. */
    @GameTest
    public void aMoveWhichBecameACopyWhileWaitingIsNotDone(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        viewer.decide(COPY, false);
        viewer.standAt(Vec3.atBottomCenterOf(helper.absolutePos(CHEST.above())));
        request(viewer, Order.Kind.APPLY, Works.Outcome.WAITING);
        viewer.edit(Edit.move(BlockPos.ZERO, true));
        viewer.standAt(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(3, 1, 7))));
        helper.runAfterDelay(5, () -> {
            assertMoved(helper, false, 3);
            List<String> told = viewer.chat();
            helper.assertTrue(told.equals(List.of("cromlech.refusal.changed_while_waiting")), "Told " + told);
            Viewer.leave(viewer);
            helper.succeed();
        });
    }

    /** Told before anything is asked for, and only to those who could apply it otherwise. */
    @GameTest
    public void theReportTellsThatCopyingIsNotAllowed(GameTestHelper helper) {
        Viewer viewer = prepareCopy(helper);
        viewer.decide(COPY, false);
        viewer.types("cromlech report");
        helper.assertTrue(viewer.reads().contains("cromlech.refusal.copy_not_allowed"), "Reads " + viewer.reads());
        helper.assertFalse(works(viewer).isAsked(viewer.player), "It can be confirmed");
        viewer.decide("cromlech:apply", false);
        viewer.types("cromlech report");
        helper.assertFalse(viewer.reads().contains("cromlech.refusal.copy_not_allowed"), "Reads " + viewer.reads());
        viewer.decide("cromlech:apply", true);
        viewer.edit(Edit.move(BlockPos.ZERO, false));
        viewer.types("cromlech report");
        helper.assertFalse(viewer.reads().contains("cromlech.refusal.copy_not_allowed"), "Reads " + viewer.reads());
        helper.assertTrue(works(viewer).isAsked(viewer.player), "A move cannot be confirmed");
        // The last window is the one which counts
        viewer.edit(Edit.move(BlockPos.ZERO, true));
        viewer.types("cromlech report");
        helper.assertFalse(works(viewer).isAsked(viewer.player), "The question before can still be answered");
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** The ground in the hole comes from nowhere, and can be dug out: without it, the building still moves. */
    @GameTest
    public void mendingTheGroundNeedsThePermissionToCopy(GameTestHelper helper) {
        Viewer viewer = prepareGround(helper);
        viewer.decide(COPY, false);
        List<String> told = viewer.types("cromlech apply");
        helper.assertTrue(told.equals(List.of("cromlech.refusal.ground_not_allowed")), "Told " + told);
        helper.assertBlockPresent(Blocks.OAK_PLANKS, HOUSE);
        viewer.types("cromlech report");
        helper.assertTrue(viewer.reads().contains("cromlech.refusal.ground_not_allowed"), "Reads " + viewer.reads());
        helper.assertFalse(works(viewer).isAsked(viewer.player), "It can be confirmed");

        viewer.types("cromlech ground leave");
        for (Order.Kind kind : List.of(Order.Kind.APPLY, Order.Kind.UNDO, Order.Kind.REDO)) {
            request(viewer, kind, Works.Outcome.DONE);
            helper.assertBlockPresent(kind == Order.Kind.UNDO ? Blocks.OAK_PLANKS : Blocks.AIR, HOUSE);
        }
        request(viewer, Order.Kind.UNDO, Works.Outcome.DONE);

        viewer.edit(Edit.healGround(true));
        viewer.decide(COPY, true);
        request(viewer, Order.Kind.APPLY, Works.Outcome.DONE);
        helper.assertBlockPresent(Blocks.GRASS_BLOCK, HOUSE);
        viewer.decide(COPY, false);
        request(viewer, Order.Kind.UNDO, Works.Outcome.DONE);
        helper.assertBlockPresent(Blocks.OAK_PLANKS, HOUSE);
        viewer.cannot("ground_not_allowed", () -> works(viewer).request(viewer.player, Order.Kind.REDO, null));
        helper.assertBlockPresent(Blocks.OAK_PLANKS, HOUSE);
        Viewer.leave(viewer);
        helper.succeed();
    }

    private static void assertBarrel(GameTestHelper helper) {
        helper.assertTrue(diamonds(helper, CHEST.east(BY)) == 9, "It was applied");
    }

    @GameTest
    public void someBlocksCannotMove(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        helper.setBlock(STAND, Blocks.LODESTONE);
        viewer.cannot("bound_to_place", () -> works(viewer).request(viewer.player, Order.Kind.APPLY, null));
        assertMoved(helper, false, 3);
        viewer.edit(Edit.chooseBlock(helper.absolutePos(STAND), false));
        request(viewer, Order.Kind.APPLY, Works.Outcome.DONE);
        helper.assertBlockPresent(Blocks.LODESTONE, STAND);
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** Its items would otherwise be taken from a chest which is not there any more, and exist twice. */
    @GameTest
    public void openChestsAreClosed(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        viewer.player.openMenu(helper.getBlockEntity(CHEST, BaseContainerBlockEntity.class));
        helper.assertTrue(viewer.player.containerMenu != viewer.player.inventoryMenu, "The chest is not open");
        request(viewer, Order.Kind.APPLY, Works.Outcome.DONE);
        helper.assertTrue(viewer.player.containerMenu == viewer.player.inventoryMenu, "The chest is still open");
        Viewer.leave(viewer);
        helper.succeed();
    }

    // --- Several changes which go together

    /** From here to {@link #BY}, then back to the middle: the numbers of both changes. */
    private static List<Integer> moveTwice(Viewer viewer) {
        int first = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().number();
        viewer.edit(Edit.move(new BlockPos(MIDDLE - BY, 0, 0), false));
        int second = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().number();
        assertOnlyAt(viewer.helper, MIDDLE);
        return List.of(first, second);
    }

    /** The building is there, and at none of the other places. */
    private static void assertOnlyAt(GameTestHelper helper, int by) {
        for (int place : new int[]{0, MIDDLE, BY}) {
            helper.assertBlockPresent(place == by ? Blocks.STONE : Blocks.AIR, WALL.above().east(place));
            helper.assertTrue(diamonds(helper, CHEST.east(place)) == (place == by ? 3 : -1),
                    "The chest at " + place + " holds " + diamonds(helper, CHEST.east(place)));
        }
        helper.assertItemEntityCountIs(Items.DIAMOND, CHEST, 8, 0);
    }

    private static boolean isUndone(Viewer viewer, int number) {
        return works(viewer).history().get(number).isUndone();
    }

    private static Works.Answer ask(Viewer viewer, Order.Kind kind, int number, List<Integer> together) {
        Works.Answer answer = viewer.can(() -> works(viewer).request(viewer.player, kind, number));
        viewer.helper.assertTrue(answer.outcome() == Works.Outcome.ASKED, kind + " is " + answer);
        List<Integer> told = answer.chain().stream().map(Works.Step::number).toList();
        viewer.helper.assertTrue(told.equals(together), "Together: " + told + ", not " + together);
        return answer;
    }

    /** Alone, it would put the building back and leave it where it is now too. */
    @GameTest
    public void undoingAnOlderMoveTakesTheLaterOnesAlong(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        List<Integer> both = moveTwice(viewer);
        helper.assertTrue(viewer.types("cromlech undo " + both.getFirst()).isEmpty(), "Told " + viewer.told());
        helper.assertTrue(viewer.reads().equals(List.of("cromlech.report.title", "cromlech.work.together",
                "cromlech.history.undo", "cromlech.history.undo")), "Reads " + viewer.reads());
        helper.assertTrue(works(viewer).isAsked(viewer.player), "Nothing to confirm");
        assertOnlyAt(helper, MIDDLE);
        viewer.clicks("cromlech.work.yes");
        helper.runAfterDelay(5, () -> {
            assertOnlyAt(helper, 0);
            helper.assertTrue(isUndone(viewer, both.getFirst()) && isUndone(viewer, both.getLast()), "Not undone");
            // The other way, in the other order
            ask(viewer, Order.Kind.REDO, both.getLast(), both);
            viewer.can(() -> works(viewer).confirm(viewer.player));
        });
        helper.runAfterDelay(10, () -> {
            assertOnlyAt(helper, MIDDLE);
            // The last one needs nothing else
            request(viewer, Order.Kind.UNDO, Works.Outcome.DONE);
            assertOnlyAt(helper, BY);
            Viewer.leave(viewer);
            helper.succeed();
        });
    }

    /** The one which was asked for is always in the list. */
    @GameTest
    public void aLongListIsCut(GameTestHelper helper) {
        Viewer viewer = Viewer.builder(helper);
        helper.setBlock(WALL, Blocks.STONE);
        viewer.box(WALL, WALL.above());
        int first = 0;
        for (int count = 1; count <= 11; count++) {
            viewer.edit(Edit.move(new BlockPos(count % 2 == 0 ? -1 : 1, 0, 0), false));
            int number = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().number();
            first = count == 1 ? number : first;
            if (count < 10)
                continue;
            viewer.types("cromlech undo " + first);
            List<String> lines = viewer.reads();
            helper.assertTrue(lines.size() == (count == 10 ? 12 : 13)
                    && lines.contains("cromlech.work.together.more") == (count == 11)
                    && lines.getLast().equals("cromlech.history.undo"), count + ": " + lines);
        }
        viewer.clicks("cromlech.work.yes");
        helper.runAfterDelay(20, () -> {
            helper.assertBlockPresent(Blocks.STONE, WALL);
            helper.assertBlockPresent(Blocks.AIR, WALL.east());
            Viewer.leave(viewer);
            helper.succeed();
        });
    }

    @GameTest
    public void sayingNoToSeveralChangesChangesNothing(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        int first = moveTwice(viewer).getFirst();
        viewer.types("cromlech undo " + first);
        viewer.clicks("gui.cancel");
        viewer.cannot("nothing_to_confirm", () -> works(viewer).confirm(viewer.player));
        viewer.types("cromlech undo " + first);
        helper.assertTrue(Component.translatable("cromlech.work.cancelled").equals(works(viewer).cancel(viewer.player)),
                "Nothing to cancel");
        viewer.cannot("nothing_to_confirm", () -> works(viewer).confirm(viewer.player));
        // The last window is the one which counts
        viewer.edit(Edit.move(new BlockPos(1, 0, 0), false));
        viewer.types("cromlech undo " + first);
        viewer.types("cromlech report");
        viewer.can(() -> works(viewer).confirm(viewer.player));
        helper.assertBlockPresent(Blocks.STONE, WALL.east(MIDDLE + 1));
        helper.assertFalse(isUndone(viewer, first), "It was undone");
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** The player agreed with other changes. */
    @GameTest
    public void severalChangesAreAskedAboutAgainWhenOneMoreCame(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        List<Integer> both = moveTwice(viewer);
        viewer.edit(Edit.move(new BlockPos(1, 0, 0), false));
        ask(viewer, Order.Kind.UNDO, both.getFirst(), both.reversed());
        Order third = viewer.can(() -> works(viewer).prepare(viewer.player, Order.Kind.APPLY, null));
        viewer.can(() -> {
            works(viewer).carryOut(viewer.player, third);
            return null;
        });
        int last = works(viewer).history().all().stream().filter(entry -> entry.owner().equals(viewer.player.getUUID()))
                .mapToInt(Entry::number).max().orElseThrow();
        Works.Answer again = viewer.can(() -> works(viewer).confirm(viewer.player));
        helper.assertTrue(again.outcome() == Works.Outcome.ASKED && again.chain().stream().map(Works.Step::number)
                .toList().equals(List.of(last, both.getLast(), both.getFirst())), "Not asked again: " + again);
        helper.assertBlockPresent(Blocks.STONE, WALL.east(MIDDLE + 1));
        viewer.deop();
        viewer.cannot("not_allowed", () -> works(viewer).confirm(viewer.player));
        helper.runAfterDelay(3, () -> {
            helper.assertBlockPresent(Blocks.STONE, WALL.east(MIDDLE + 1));
            Viewer.leave(viewer);
            helper.succeed();
        });
    }

    /** What is missing is told, and the player may still go on. */
    @GameTest
    public void aMissingBlockIsToldOnTheWay(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        List<Integer> both = moveTwice(viewer);
        helper.setBlock(WALL.east(MIDDLE), Blocks.AIR);
        ask(viewer, Order.Kind.UNDO, both.getFirst(), both.reversed());
        viewer.types("cromlech confirm");
        helper.assertTrue(viewer.reads().contains("cromlech.report.missing"), "Reads " + viewer.reads());
        helper.runAfterDelay(3, () -> {
            helper.assertFalse(isUndone(viewer, both.getLast()), "It did not wait for the answer");
            viewer.clicks("cromlech.work.yes");
            viewer.forgetPackets();
        });
        helper.runAfterDelay(6, () -> {
            helper.assertTrue(isUndone(viewer, both.getLast()) && !isUndone(viewer, both.getFirst()), "Not one by one");
            helper.assertTrue(viewer.reads().contains("cromlech.report.missing"), "Reads " + viewer.reads());
            viewer.clicks("cromlech.work.yes");
        });
        helper.runAfterDelay(11, () -> {
            assertOnlyAt(helper, 0);
            // It was taken away: it does not come back from nowhere
            helper.assertBlockPresent(Blocks.AIR, WALL);
            Viewer.leave(viewer);
            helper.succeed();
        });
    }

    @GameTest
    public void sayingNoOnTheWayLeavesTheRest(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        List<Integer> both = moveTwice(viewer);
        helper.setBlock(WALL.east(MIDDLE), Blocks.AIR);
        ask(viewer, Order.Kind.UNDO, both.getFirst(), both.reversed());
        viewer.types("cromlech confirm");
        viewer.clicks("gui.cancel");
        helper.runAfterDelay(3, () -> {
            helper.assertFalse(isUndone(viewer, both.getLast()) || isUndone(viewer, both.getFirst()), "Undone");
            helper.assertFalse(works(viewer).isAsked(viewer.player), "Asked about the rest");
            // Nothing is left of it: this one goes alone
            viewer.types("cromlech undo " + both.getLast());
            viewer.clicks("cromlech.work.yes");
        });
        helper.runAfterDelay(8, () -> {
            assertOnlyAt(helper, BY);
            helper.assertFalse(isUndone(viewer, both.getFirst()), "It went on");
            Viewer.leave(viewer);
            helper.succeed();
        });
    }

    @GameTest
    public void sayingNoToTheSecondOneTellsWhatIsDone(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        List<Integer> both = moveTwice(viewer);
        helper.setBlock(WALL, Blocks.GOLD_BLOCK);
        ask(viewer, Order.Kind.UNDO, both.getFirst(), both.reversed());
        viewer.types("cromlech confirm");
        helper.runAfterDelay(3, () -> {
            helper.assertTrue(viewer.reads().contains("cromlech.report.changed_since"), "Reads " + viewer.reads());
            viewer.clicks("gui.cancel");
        });
        helper.runAfterDelay(6, () -> {
            helper.assertTrue(viewer.told().contains("cromlech.work.stopped"), "Told " + viewer.told());
            helper.assertBlockPresent(Blocks.GOLD_BLOCK, WALL);
            helper.assertBlockPresent(Blocks.STONE, WALL.east(BY));
            Viewer.leave(viewer);
            helper.succeed();
        });
    }

    /** Somebody is where only the first one goes, then where only the second one goes. */
    @GameTest
    public void eachOneWaitsUntilNobodyIsInside(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        List<Integer> both = moveTwice(viewer);
        Viewer other = Viewer.builder(helper);
        other.standAt(Vec3.atBottomCenterOf(helper.absolutePos(STAND.east(MIDDLE))));
        ask(viewer, Order.Kind.UNDO, both.getFirst(), both.reversed());
        viewer.can(() -> works(viewer).confirm(viewer.player));
        helper.runAfterDelay(5, () -> {
            assertOnlyAt(helper, MIDDLE);
            other.standAt(Vec3.atBottomCenterOf(helper.absolutePos(STAND)));
        });
        helper.runAfterDelay(10, () -> {
            assertOnlyAt(helper, BY);
            other.standAt(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(3, 1, 7))));
        });
        helper.runAfterDelay(17, () -> {
            assertOnlyAt(helper, 0);
            Viewer.leave(viewer, other);
            helper.succeed();
        });
    }

    @GameTest
    public void cancellingOnTheWayLeavesTheRest(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        List<Integer> both = moveTwice(viewer);
        Viewer other = Viewer.builder(helper);
        other.standAt(Vec3.atBottomCenterOf(helper.absolutePos(STAND)));
        ask(viewer, Order.Kind.UNDO, both.getFirst(), both.reversed());
        viewer.can(() -> works(viewer).confirm(viewer.player));
        helper.runAfterDelay(5, () -> {
            List<String> told = viewer.types("cromlech cancel");
            helper.assertTrue(told.equals(List.of("cromlech.work.stopped")), "Told " + told);
            other.standAt(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(3, 1, 7))));
        });
        helper.runAfterDelay(10, () -> {
            assertOnlyAt(helper, BY);
            helper.assertTrue(works(viewer).cancel(viewer.player) == null, "Something is left");
            Viewer.leave(viewer, other);
            helper.succeed();
        });
    }

    /** The building is not put back without what moved it meanwhile. */
    @GameTest
    public void whatIsDoneOnTheWayIsAskedAbout(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        List<Integer> both = moveTwice(viewer);
        viewer.edit(Edit.move(new BlockPos(1, 0, 0), false));
        Viewer other = Viewer.builder(helper);
        other.standAt(Vec3.atBottomCenterOf(helper.absolutePos(STAND.east(MIDDLE))));
        ask(viewer, Order.Kind.UNDO, both.getFirst(), both.reversed());
        viewer.can(() -> works(viewer).confirm(viewer.player));
        viewer.types("cromlech report");
        other.standAt(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(3, 1, 7))));
        helper.runAfterDelay(5, () -> {
            assertOnlyAt(helper, BY);
            viewer.forgetPackets();
            Works.Answer applied = viewer.can(() -> works(viewer).confirm(viewer.player));
            helper.assertTrue(applied.outcome() == Works.Outcome.DONE, "Not applied: " + applied);
            helper.assertBlockPresent(Blocks.AIR, WALL.above().east(BY));
        });
        helper.runAfterDelay(10, () -> {
            helper.assertTrue(viewer.reads().contains("cromlech.work.together"), "Reads " + viewer.reads());
            helper.assertBlockPresent(Blocks.AIR, WALL.above());
            helper.assertFalse(isUndone(viewer, both.getFirst()), "Undone");
            viewer.forgetPackets();
            works(viewer).decline(viewer.player);
            helper.assertTrue(viewer.told().equals(List.of("cromlech.work.stopped")), "Told " + viewer.told());
            viewer.cannot("nothing_to_confirm", () -> works(viewer).confirm(viewer.player));
            Viewer.leave(viewer, other);
            helper.succeed();
        });
    }

    /** Moves from there to there what somebody else put there. */
    private static int move(Viewer viewer, int from, int to) {
        viewer.box(WALL.east(from), STAND.above().east(from));
        viewer.edit(Edit.move(new BlockPos(to - from, 0, 0), false));
        int number = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().number();
        assertOnlyAt(viewer.helper, to);
        return number;
    }

    @GameTest
    public void aQuestionAboutOneChangeBecomesAQuestionAboutSeveral(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        Viewer other = Viewer.builder(helper);
        viewer.decide("cromlech:manage", true);
        int mine = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().number();
        helper.setBlock(WALL.east(BY), Blocks.GOLD_BLOCK);
        request(viewer, Order.Kind.UNDO, Works.Outcome.ASKED);
        int theirs = move(other, BY, MIDDLE);
        Works.Answer again = viewer.can(() -> works(viewer).confirm(viewer.player));
        helper.assertTrue(
                again.chain().equals(
                        List.of(new Works.Step(theirs, Order.Kind.UNDO), new Works.Step(mine, Order.Kind.UNDO))),
                "Not asked about both: " + again);
        assertOnlyAt(helper, MIDDLE);
        Viewer.leave(viewer, other);
        helper.succeed();
    }

    /** The first ones are done already: the player agreed with more than what is left. */
    @GameTest
    public void whatSomebodyElseUndidMeanwhileIsNotAskedAgain(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        List<Integer> both = moveTwice(viewer);
        Viewer other = Viewer.builder(helper);
        other.decide("cromlech:manage", true);
        ask(viewer, Order.Kind.UNDO, both.getFirst(), both.reversed());
        viewer.can(() -> works(other).request(other.player, Order.Kind.UNDO, both.getLast()));
        Works.Answer done = viewer.can(() -> works(viewer).confirm(viewer.player));
        helper.assertTrue(done.outcome() == Works.Outcome.DONE, "Is " + done);
        assertOnlyAt(helper, 0);
        Viewer.leave(viewer, other);
        helper.succeed();
    }

    /** Somebody undid the first move without the second one, which was not theirs: the building stays where it is. */
    @GameTest(maxTicks = 200)
    public void oneChangeMayGoBackAndForth(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        Viewer other = Viewer.builder(helper);
        int first = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().number();
        int second = move(other, BY, MIDDLE);
        int third = move(viewer, MIDDLE, BY);
        request(viewer, Order.Kind.UNDO, Works.Outcome.DONE);
        viewer.can(() -> works(viewer).request(viewer.player, Order.Kind.UNDO, first));
        viewer.can(() -> works(viewer).confirm(viewer.player));
        helper.assertTrue(isUndone(viewer, first) && isUndone(viewer, third) && !isUndone(viewer, second), "Not so");
        assertOnlyAt(helper, MIDDLE);
        viewer.decide("cromlech:manage", true);
        List<Order.Kind> kinds = ask(viewer, Order.Kind.REDO, third, List.of(second, first, second, third)).chain()
                .stream().map(Works.Step::kind).toList();
        helper.assertTrue(kinds.equals(List.of(Order.Kind.UNDO, Order.Kind.REDO, Order.Kind.REDO, Order.Kind.REDO)),
                "To do: " + kinds);
        viewer.types("cromlech redo " + third);
        helper.onEachTick(() -> {
            if (!isUndone(viewer, third)) {
                helper.assertFalse(isUndone(viewer, first) || isUndone(viewer, second), "Left out");
                assertOnlyAt(helper, BY);
                Viewer.leave(viewer, other);
                helper.succeed();
            } else if (works(viewer).isAsked(viewer.player))
                viewer.types("cromlech confirm");
        });
    }

    @GameTest
    public void aRefusalOnTheWayTellsWhatIsDone(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        List<Integer> both = moveTwice(viewer);
        ask(viewer, Order.Kind.UNDO, both.getFirst(), both.reversed());
        viewer.forgetPackets();
        viewer.can(() -> works(viewer).confirm(viewer.player));
        viewer.deop();
        helper.runAfterDelay(3, () -> {
            assertOnlyAt(helper, BY);
            List<String> told = viewer.told();
            helper.assertTrue(told.contains("cromlech.refusal.not_allowed") && told.contains("cromlech.work.stopped"),
                    "Told " + told);
            Viewer.leave(viewer);
            helper.succeed();
        });
    }

    /** Told before the first one, and not when half of it is done. */
    @GameTest
    public void aCopyOnTheWayNeedsItsPermission(GameTestHelper helper) {
        Viewer viewer = prepareCopy(helper);
        int copy = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().number();
        // The project stays with what was copied
        viewer.box(WALL.east(BY), STAND.above().east(BY));
        viewer.edit(Edit.move(new BlockPos(MIDDLE - BY, 0, 0), false));
        int move = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().number();
        ask(viewer, Order.Kind.UNDO, copy, List.of(move, copy));
        viewer.can(() -> works(viewer).confirm(viewer.player));
        helper.runAfterDelay(5, () -> {
            assertOnlyAt(helper, 0);
            viewer.decide(COPY, false);
            viewer.cannot("copy_not_allowed", () -> works(viewer).request(viewer.player, Order.Kind.REDO, move));
            helper.assertFalse(works(viewer).isAsked(viewer.player), "It can be confirmed");
            Viewer.leave(viewer);
            helper.succeed();
        });
    }

    /** Without the right to manage, nobody undoes what somebody else did. */
    @GameTest
    public void whatOthersDidAtTheSamePlaceStays(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        int mine = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().number();
        Viewer other = Viewer.builder(helper);
        other.box(WALL.east(BY), WALL.east(BY).above());
        other.edit(Edit.move(new BlockPos(MIDDLE - BY, 0, 0), false));
        int theirs = request(other, Order.Kind.APPLY, Works.Outcome.ASKED).order().number();
        viewer.can(() -> works(other).confirm(other.player));
        helper.assertBlockPresent(Blocks.STONE, WALL.east(MIDDLE));
        viewer.decide("cromlech:manage", true);
        List<Integer> told = viewer.can(() -> works(viewer).request(viewer.player, Order.Kind.UNDO, mine)).chain()
                .stream().map(Works.Step::number).toList();
        helper.assertTrue(told.size() == 2 && told.getLast() == mine, "Together " + told);
        viewer.decide("cromlech:manage", false);
        Works.Answer alone = viewer.can(() -> works(viewer).request(viewer.player, Order.Kind.UNDO, mine));
        helper.assertTrue(alone.outcome() == Works.Outcome.ASKED && alone.chain().isEmpty()
                && !alone.order().report().missing().isEmpty(), "Alone: " + alone);
        helper.assertFalse(isUndone(viewer, told.getFirst()), "Undone: " + theirs);
        Viewer.leave(viewer, other);
        helper.succeed();
    }

    @GameTest
    public void theSamePlaceOfAnotherDimensionIsElsewhere(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        List<Integer> both = moveTwice(viewer);
        History history = works(viewer).history();
        Entry here = history.get(both.getLast());
        Project there = viewer.can(() -> viewer.workshop().create(viewer.actor(), null, Level.NETHER));
        int number = history.nextNumber();
        history.put(new Entry(number, history.nextStep(), here.owner(), here.ownerName(), 7, false, here.dataVersion(),
                there, there, here.size(), here.place(), List.of(), List.of()));
        viewer.can(() -> viewer.workshop().open(viewer.actor(), here.after().name()));
        ask(viewer, Order.Kind.UNDO, both.getFirst(), both.reversed());
        viewer.edit(Edit.move(new BlockPos(1, 0, 0), false));
        int last = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().number();
        List<Integer> over = history.get(last).over();
        history.drop(number, null);
        // The first one never was where it goes now
        helper.assertTrue(over.equals(List.of(both.getLast())), "Over " + over + ", with " + number);
        // What was undone by then does not count
        request(viewer, Order.Kind.UNDO, Works.Outcome.DONE);
        int instead = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().number();
        helper.assertTrue(history.get(instead).over().equals(over), "Over " + history.get(instead).over());
        ask(viewer, Order.Kind.REDO, last, List.of(instead, last));
        Viewer.leave(viewer);
        helper.succeed();
    }

    // --- Nothing exists twice

    /** What the player is asked about, they agree with. */
    private static Order goBack(Viewer viewer, Order.Kind kind, int number) {
        Works.Answer answer = viewer.can(() -> works(viewer).request(viewer.player, kind, number));
        if (answer.outcome() == Works.Outcome.ASKED)
            answer = viewer.can(() -> works(viewer).confirm(viewer.player));
        viewer.helper.assertTrue(answer.outcome() == Works.Outcome.DONE, kind + " is " + answer);
        return answer.order();
    }

    /** How many of them are on the ground. */
    private static int dropped(GameTestHelper helper, Item item) {
        return around(helper, ItemEntity.class).stream().map(ItemEntity::getItem).filter(stack -> stack.is(item))
                .mapToInt(ItemStack::getCount).sum();
    }

    private static int count(GameTestHelper helper, Block block) {
        int count = 0;
        for (BlockPos pos : BlockPos.betweenClosed(0, 0, 0, 8, 8, 8))
            if (helper.getBlockState(pos).is(block))
                count++;
        return count;
    }

    /** Two players, and no right to manage: the one who undoes the first move does not get a second building. */
    @GameTest
    public void whatSomebodyElseMovedOnIsNotDoubled(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        ItemFrame frame = new ItemFrame(helper.getLevel(), helper.absolutePos(WALL.above()).north(), Direction.NORTH);
        frame.setItem(new ItemStack(Items.CLOCK), false);
        helper.getLevel().addFreshEntity(frame);
        int mine = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().number();
        Viewer other = Viewer.builder(helper);
        int theirs = move(other, BY, MIDDLE);

        viewer.types("cromlech undo " + mine);
        helper.assertTrue(viewer.reads().containsAll(List.of("cromlech.report.missing", "cromlech.report.moved_on"))
                && !viewer.reads().contains("cromlech.report.changed_since"), "Reads " + viewer.reads());
        Report report = viewer.can(() -> works(viewer).prepare(viewer.player, Order.Kind.UNDO, mine)).report();
        Entry moved = works(viewer).history().get(theirs);
        helper.assertTrue(report.missing().size() == 4 && report.movedOn().equals(List.of(new Report.MovedOn(moved, 4)))
                && moved.ownerName().equals(other.player.getPlainTextName()), "Told " + report);
        viewer.clicks("cromlech.work.yes");
        helper.assertTrue(isUndone(viewer, mine) && !isUndone(viewer, theirs), "Not only this one");
        assertOnlyAt(helper, MIDDLE);
        assertHangsAt(helper, frame, MIDDLE);
        for (Order.Kind kind : List.of(Order.Kind.REDO, Order.Kind.UNDO, Order.Kind.REDO)) {
            goBack(viewer, kind, mine);
            assertOnlyAt(helper, MIDDLE);
            assertHangsAt(helper, frame, MIDDLE);
        }
        goBack(other, Order.Kind.UNDO, theirs);
        assertOnlyAt(helper, BY);
        assertHangsAt(helper, frame, BY);
        goBack(viewer, Order.Kind.UNDO, mine);
        assertOnlyAt(helper, BY);
        around(helper, ItemFrame.class).forEach(Entity::discard);
        Viewer.leave(viewer, other);
        helper.succeed();
    }

    private static void assertHangsAt(GameTestHelper helper, ItemFrame frame, int by) {
        List<ItemFrame> frames = around(helper, ItemFrame.class);
        helper.assertTrue(
                frames.size() == 1 && frames.getFirst().getUUID().equals(frame.getUUID())
                        && frames.getFirst().getItem().is(Items.CLOCK) && frames.getFirst().survives()
                        && frames.getFirst().getPos().equals(helper.absolutePos(WALL.above().east(by)).north()),
                "Not at " + by + ": " + frames);
    }

    /** What was mined is in the pocket of somebody: the torch, the chest and what it held. */
    @GameTest
    public void whatWasMinedIsNotDoubled(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        int number = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().number();
        for (BlockPos pos : List.of(TORCH, CHEST, WALL))
            helper.getLevel().destroyBlock(helper.absolutePos(pos.east(BY)), true);
        helper.assertTrue(dropped(helper, Items.DIAMOND) == 3 && dropped(helper, Items.CHEST) == 1
                && dropped(helper, Items.TORCH) == 1, "Not dropped");
        for (Order.Kind kind : List.of(Order.Kind.UNDO, Order.Kind.REDO, Order.Kind.UNDO)) {
            Report report = goBack(viewer, kind, number).report();
            helper.assertTrue(
                    report.movedOn().isEmpty()
                            && report.missing()
                                    .size() == (kind == Order.Kind.UNDO && report.missing()
                                            .contains(Content.cell(helper.absolutePos(WALL.east(BY)))) ? 3 : 0),
                    kind + ": " + report);
            BlockPos there = WALL.above().east(kind == Order.Kind.UNDO ? 0 : BY);
            helper.assertBlockPresent(Blocks.STONE, there);
            // The floor too
            helper.assertTrue(
                    count(helper, Blocks.STONE) == 2 && count(helper, Blocks.CHEST) == 0
                            && count(helper, Blocks.WALL_TORCH) == 0 && dropped(helper, Items.DIAMOND) == 3,
                    kind + ": something came back");
        }
        around(helper, ItemEntity.class).forEach(Entity::discard);
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** What was there was destroyed once: it comes back once. */
    @GameTest
    public void aChestWhichWasCoveredComesBackOnce(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        fill(helper, CHEST.east(BY), Blocks.CHEST, 5);
        request(viewer, Order.Kind.APPLY, Works.Outcome.ASKED);
        int number = viewer.can(() -> works(viewer).confirm(viewer.player)).order().number();
        helper.assertTrue(diamonds(helper, CHEST.east(BY)) == 3 && dropped(helper, Items.DIAMOND) == 0, "Dropped");
        helper.getLevel().destroyBlock(helper.absolutePos(CHEST.east(BY)), true);
        goBack(viewer, Order.Kind.UNDO, number);
        helper.assertTrue(diamonds(helper, CHEST.east(BY)) == 5 && diamonds(helper, CHEST) == -1,
                "Not the covered one");
        helper.getLevel().destroyBlock(helper.absolutePos(CHEST.east(BY)), true);
        for (Order.Kind kind : List.of(Order.Kind.REDO, Order.Kind.UNDO)) {
            goBack(viewer, kind, number);
            helper.assertTrue(count(helper, Blocks.CHEST) == 0 && dropped(helper, Items.DIAMOND) == 8
                    && dropped(helper, Items.CHEST) == 2, kind + ": it came back again");
        }
        around(helper, ItemEntity.class).forEach(Entity::discard);
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** A machine may have pushed a block into the next chunk: it is taken from there, and the disk has to know. */
    @GameTest
    public void eachChunkWhichIsWrittenIsTouched(GameTestHelper helper) {
        Content stone = new Content(Blocks.STONE.defaultBlockState(), null);
        Change<Content> gone = new Change<>(stone, new Content(Blocks.AIR.defaultBlockState(), null), null);
        ChangeSet<Content> back = new ChangeSet<>(Map.of(new Cell(0, 0, 0), gone));
        Changes<Content> changes = new Changes<>(Map.of(new Cell(16, 0, 0), gone));
        Changes<Content> same = new Changes<>(Map.of(new Cell(0, 0, 16), new Change<>(stone, stone, Cell.ZERO)));
        Set<ChunkPos> chunks = Touched.of(back, new ChangeSet<>(changes, same)).chunks();
        helper.assertTrue(chunks.equals(Set.of(new ChunkPos(0, 0), new ChunkPos(1, 0), new ChunkPos(0, 1))),
                "Chunks: " + chunks);
        helper.succeed();
    }

    /** One block may be several items, or hold something which is none of its items. */
    @GameTest
    public void onlyAsManyComeBackAsThereAre(GameTestHelper helper) {
        BlockState slab = Blocks.STONE_SLAB.defaultBlockState();
        BlockState candles = Blocks.CANDLE.defaultBlockState();
        BlockState snow = Blocks.SNOW.defaultBlockState();
        BlockState lichen = Blocks.GLOW_LICHEN.defaultBlockState().setValue(BlockStateProperties.DOWN, true);
        BlockState cauldron = Blocks.WATER_CAULDRON.defaultBlockState();
        BlockState fence = Blocks.OAK_FENCE.defaultBlockState();
        // What was moved, and what somebody made of it
        List<List<BlockState>> all = List.of(
                List.of(slab.setValue(BlockStateProperties.SLAB_TYPE, SlabType.DOUBLE),
                        slab.setValue(BlockStateProperties.SLAB_TYPE, SlabType.BOTTOM)),
                List.of(slab, slab.setValue(BlockStateProperties.SLAB_TYPE, SlabType.DOUBLE)),
                List.of(candles.setValue(BlockStateProperties.CANDLES, 4), candles),
                List.of(Blocks.SEA_PICKLE.defaultBlockState().setValue(BlockStateProperties.PICKLES, 3),
                        Blocks.SEA_PICKLE.defaultBlockState()),
                List.of(Blocks.TURTLE_EGG.defaultBlockState().setValue(BlockStateProperties.EGGS, 4),
                        Blocks.TURTLE_EGG.defaultBlockState()),
                List.of(snow.setValue(BlockStateProperties.LAYERS, 8), snow),
                List.of(Blocks.POTTED_POPPY.defaultBlockState(), Blocks.FLOWER_POT.defaultBlockState()),
                List.of(cauldron.setValue(BlockStateProperties.LEVEL_CAULDRON, 3), Blocks.CAULDRON.defaultBlockState()),
                List.of(Blocks.LAVA_CAULDRON.defaultBlockState(), Blocks.CAULDRON.defaultBlockState()),
                List.of(Blocks.COMPOSTER.defaultBlockState().setValue(BlockStateProperties.LEVEL_COMPOSTER, 8),
                        Blocks.COMPOSTER.defaultBlockState()),
                List.of(lichen.setValue(BlockStateProperties.NORTH, true), lichen),
                List.of(lichen, lichen.setValue(BlockStateProperties.NORTH, true)),
                List.of(lichen.setValue(BlockStateProperties.NORTH, true),
                        lichen.setValue(BlockStateProperties.NORTH, true).setValue(BlockStateProperties.DOWN, false)),
                List.of(fence.setValue(BlockStateProperties.WATERLOGGED, true), fence),
                List.of(Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(BlockStateProperties.AGE_3, 3),
                        Blocks.SWEET_BERRY_BUSH.defaultBlockState()),
                List.of(Blocks.END_PORTAL_FRAME.defaultBlockState().setValue(BlockStateProperties.EYE, true),
                        Blocks.END_PORTAL_FRAME.defaultBlockState()),
                List.of(Blocks.RESPAWN_ANCHOR.defaultBlockState().setValue(BlockStateProperties.RESPAWN_ANCHOR_CHARGES,
                        4), Blocks.RESPAWN_ANCHOR.defaultBlockState()),
                // As it is now, and not a new one
                List.of(Blocks.COPPER_BLOCK.waxed().unaffected().defaultBlockState(),
                        Blocks.COPPER_BLOCK.weathering().exposed().defaultBlockState()),
                // Somebody took it, and put something else there
                List.of(Blocks.GOLD_BLOCK.defaultBlockState(), Blocks.AIR.defaultBlockState()));
        ServerLevel level = helper.getLevel();
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS;
        BlockPos from = helper.absolutePos(new BlockPos(1, 2, 1));
        for (List<BlockState> one : all) {
            level.setBlock(from, one.getFirst(), flags);
            level.setBlock(from.east(), Blocks.STONE.defaultBlockState(), flags);
            Viewer viewer = Viewer.builder(helper);
            viewer.box(new BlockPos(1, 2, 1), new BlockPos(2, 2, 1));
            viewer.edit(Edit.move(new BlockPos(0, 0, BY), false));
            int number = goOn(viewer).number();
            level.setBlock(from.south(BY), one.getLast(), flags);
            goBack(viewer, Order.Kind.UNDO, number);
            helper.assertTrue(level.getBlockState(from) == one.getLast(),
                    one.getLast() + " came back as " + level.getBlockState(from));
            helper.assertTrue(level.getBlockState(from.south(BY)).isAir(), one.getLast() + " is still there too");
            level.setBlock(from, Blocks.AIR.defaultBlockState(), flags);
            level.setBlock(from.east(), Blocks.AIR.defaultBlockState(), flags);
            Viewer.leave(viewer);
        }
        helper.succeed();
    }

    private static Order goOn(Viewer viewer) {
        Works.Answer answer = viewer.can(() -> works(viewer).request(viewer.player, Order.Kind.APPLY, null));
        if (answer.outcome() == Works.Outcome.ASKED)
            answer = viewer.can(() -> works(viewer).confirm(viewer.player));
        viewer.helper.assertTrue(answer.outcome() == Works.Outcome.DONE, "Applied: " + answer);
        return answer.order();
    }

    /** Half of a door is no door, and half of a double chest is a chest. */
    @GameTest
    public void halfOfSomethingIsNotDoubled(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos door = new BlockPos(1, 1, 2);
        BlockPos bed = new BlockPos(2, 1, 2);
        BlockPos chest = new BlockPos(1, 1, 5);
        for (BlockPos pos : BlockPos.betweenClosed(1, 0, 2, 2 + BY, 0, 5))
            helper.setBlock(pos, Blocks.STONE);
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS;
        BlockState lower = Blocks.OAK_DOOR.defaultBlockState();
        BlockState foot = Blocks.BED.red().defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,
                Direction.SOUTH);
        BlockState left = Blocks.CHEST.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,
                Direction.NORTH);
        for (Map.Entry<BlockPos, BlockState> one : Map.of(door, lower, door.above(),
                lower.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER), bed, foot, bed.south(),
                foot.setValue(BlockStateProperties.BED_PART, BedPart.HEAD), chest,
                left.setValue(BlockStateProperties.CHEST_TYPE, ChestType.LEFT), chest.east(),
                left.setValue(BlockStateProperties.CHEST_TYPE, ChestType.RIGHT)).entrySet())
            level.setBlock(helper.absolutePos(one.getKey()), one.getValue(), flags);
        helper.getBlockEntity(chest, BaseContainerBlockEntity.class).setItem(0, new ItemStack(Items.DIAMOND, 2));
        helper.getBlockEntity(chest.east(), BaseContainerBlockEntity.class).setItem(0, new ItemStack(Items.DIAMOND, 7));
        Viewer viewer = Viewer.builder(helper);
        viewer.box(door, new BlockPos(2, 2, 5));
        viewer.edit(Edit.move(new BlockPos(BY, 0, 0), false));
        int number = goOn(viewer).number();
        for (BlockPos pos : List.of(door, bed.south(), chest))
            level.destroyBlock(helper.absolutePos(pos.east(BY)), true);
        helper.assertTrue(
                helper.getBlockState(chest.east(BY + 1)).getValue(BlockStateProperties.CHEST_TYPE) == ChestType.SINGLE,
                "Still a half");
        for (Order.Kind kind : List.of(Order.Kind.UNDO, Order.Kind.REDO, Order.Kind.UNDO)) {
            goBack(viewer, kind, number);
            BlockPos there = chest.east(kind == Order.Kind.UNDO ? 1 : 1 + BY);
            helper.assertTrue(diamonds(helper, there) == 7
                    && helper.getBlockState(there).getValue(BlockStateProperties.CHEST_TYPE) == ChestType.SINGLE,
                    kind + ": " + helper.getBlockState(there));
            int doors = count(helper, Blocks.OAK_DOOR) + dropped(helper, Items.OAK_DOOR);
            int beds = count(helper, Blocks.BED.red()) + dropped(helper, Items.BED.red());
            helper.assertTrue(doors == 1 && beds == 1, kind + ": " + doors + " doors and " + beds + " beds");
            helper.assertTrue(
                    count(helper, Blocks.CHEST) == 1 && dropped(helper, Items.CHEST) == 1
                            && dropped(helper, Items.DIAMOND) == 2,
                    kind + ": " + count(helper, Blocks.CHEST) + " chests, " + dropped(helper, Items.DIAMOND));
        }
        around(helper, ItemEntity.class).forEach(Entity::discard);
        Viewer.leave(viewer);
        helper.succeed();
    }

    // --- Where a block was

    private static List<Trail.Event> events(Viewer viewer, History history) {
        return new Tracks(history, history.all(), viewer.level().dimension(), Long.MAX_VALUE).events();
    }

    private static History readAgain(GameTestHelper helper) {
        return new History(
                helper.getLevel().getServer().getWorldPath(LevelResource.ROOT).resolve("cromlech").resolve("history"),
                1000, Long.MAX_VALUE);
    }

    /** Whatever was asked about it. */
    private static void carryOut(Viewer viewer, Order.Kind kind, int number) {
        viewer.can(() -> {
            works(viewer).carryOut(viewer.player, works(viewer).prepare(viewer.player, kind, number));
            return null;
        });
    }

    /** Two players move a block four times, one after the other: each place is known, also after a restart. */
    @GameTest
    public void everyPlaceOfABlockIsKnown(GameTestHelper helper) {
        helper.setBlock(WALL, Blocks.STONE);
        List<Viewer> viewers = List.of(Viewer.builder(helper), Viewer.builder(helper));
        List<Trail.Stop> places = new ArrayList<>(List.of(new Trail.Stop(Content.cell(helper.absolutePos(WALL)), 0)));
        for (int i = 0; i < 4; i++) {
            Viewer viewer = viewers.get(i % 2);
            viewer.box(WALL.east(i), WALL.above().east(i));
            viewer.edit(Edit.move(new BlockPos(1, 0, 0), false));
            int number = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().number();
            places.add(new Trail.Stop(Content.cell(helper.absolutePos(WALL.east(i + 1))), number));
        }
        assertKnown(helper, viewers.getFirst(), places, Trail.End.THERE);
        // Undone and done again, one of them while the block is elsewhere
        carryOut(viewers.get(1), Order.Kind.UNDO, places.get(4).number());
        carryOut(viewers.get(0), Order.Kind.UNDO, places.get(3).number());
        carryOut(viewers.get(0), Order.Kind.UNDO, places.get(1).number());
        helper.assertBlockPresent(Blocks.STONE, WALL.east(2));
        assertKnown(helper, viewers.getFirst(), places.subList(0, 3), Trail.End.THERE);
        carryOut(viewers.get(0), Order.Kind.REDO, places.get(1).number());
        carryOut(viewers.get(0), Order.Kind.REDO, places.get(3).number());
        carryOut(viewers.get(1), Order.Kind.REDO, places.get(4).number());
        assertKnown(helper, viewers.getFirst(), places, Trail.End.THERE);
        viewers.forEach(Viewer::leave);
        helper.succeed();
    }

    private static void assertKnown(GameTestHelper helper, Viewer viewer, List<Trail.Stop> places, Trail.End end) {
        for (History history : List.of(works(viewer).history(), readAgain(helper)))
            for (Trail.Stop stop : places) {
                Trail trail = Trail.of(stop.place(), events(viewer, history));
                helper.assertTrue(trail.places().equals(places) && trail.end() == end,
                        "From " + stop.place() + ": " + trail + " and not " + places);
            }
    }

    /** The first steps are forgotten, and nothing which is known is wrong. */
    @GameTest
    public void aChangeWhichGoesBackAndForthStaysSmall(GameTestHelper helper) throws IOException {
        Viewer viewer = prepare(helper);
        int number = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().number();
        for (int i = 1; i <= Entry.MOST_STEPS + 4; i++) {
            carryOut(viewer, i % 2 == 1 ? Order.Kind.UNDO : Order.Kind.REDO, number);
            Entry entry = works(viewer).history().get(number);
            helper.assertTrue(entry.steps().size() == (i < Entry.MOST_STEPS + 1 ? i + 1 : Entry.MOST_STEPS)
                    && entry.knowsItsStart() == i < Entry.MOST_STEPS + 1 && entry.steps().getLast() == entry.step(),
                    i + ": " + entry.steps());
        }
        List<Trail.Event> events = events(viewer, works(viewer).history()).stream()
                .filter(event -> event.number() == number).toList();
        Cell wall = Content.cell(helper.absolutePos(WALL));
        Cell moved = Content.cell(helper.absolutePos(WALL.east(BY)));
        for (int i = 2; i < events.size(); i++) {
            Hops hops = events.get(i).hops().get();
            helper.assertTrue(hops.equals(events.get(i % 2).hops().get()) && !hops.isNothing(), "Step " + i);
        }
        Trail trail = Trail.of(isUndone(viewer, number) ? wall : moved, events);
        helper.assertTrue(trail.start() == Trail.Start.UNKNOWN && trail.end() == Trail.End.THERE, "Is " + trail);
        helper.assertTrue(works(viewer).history().read(number, helper.getLevel().registryAccess()).extras().past()
                .size() <= Entry.MOST_STEPS + 1, "The file grows");
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** The first files tell less, and a broken one tells nothing: both are no error. */
    @GameTest
    public void whatAFileDoesNotTellIsNotKnown(GameTestHelper helper) throws IOException, Refusal {
        Viewer viewer = prepare(helper);
        int first = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().number();
        helper.setBlock(WALL.east(BY), Blocks.AIR);
        carryOut(viewer, Order.Kind.UNDO, first);
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        Saved saved = works(viewer).history().read(first, registries);
        Cell there = Content.cell(helper.absolutePos(WALL.above()));
        Cell before = Content.cell(helper.absolutePos(WALL.above().east(BY)));
        Path folder = Files.createTempDirectory("cromlech-history");
        Path file = folder.resolve(first + ".nbt");

        CompoundTag tag = saved.write();
        NbtIo.writeCompressed(tag, file);
        History now = new History(folder, KEPT, Long.MAX_VALUE);
        helper.assertTrue(now.get(first).equals(saved.entry()) && now.get(first).steps().size() == 2, "Steps are lost");
        helper.assertTrue(
                now.read(first, registries).changes().equals(saved.changes())
                        && now.read(first, registries).extras().past().equals(saved.extras().past()),
                "Not read as written");
        // The one which was missing did leave its place
        Trail missing = Trail.of(Content.cell(helper.absolutePos(WALL)), events(viewer, now));
        helper.assertTrue(missing.places().size() == 2, "Nothing is known of it: " + missing);

        tag.remove("same");
        tag.getCompoundOrEmpty("entry").remove("earlier");
        tag.getCompoundOrEmpty("extras").remove("past");
        NbtIo.writeCompressed(tag, file);
        History old = new History(folder, KEPT, Long.MAX_VALUE);
        helper.assertTrue(old.read(first, registries).changes().changes().equals(saved.changes().changes()),
                "An old file cannot be undone");
        Trail trail = Trail.of(there, events(viewer, old));
        helper.assertTrue(
                trail.places().stream().map(Trail.Stop::place).toList().equals(List.of(before, there))
                        && trail.start() == Trail.Start.UNKNOWN && trail.end() == Trail.End.THERE,
                "Known of an old file: " + trail);

        // Too much to read at once: a job does it
        List<Cell> places = List.of(before);
        Entry since = old.get(first).flipped(0, 0);
        Tracks slow = new Tracks(old, old.all(), viewer.level().dimension(), 0);
        try {
            slow.movedOn(since, places);
            helper.fail("All of it was read at once");
        } catch (TooLarge large) {
            helper.assertTrue(slow.events().size() == 1, "Not the same changes");
        }
        List<Report.MovedOn> movedOn = new Tracks(old, old.all(), viewer.level().dimension(), old.get(first).size())
                .movedOn(since, places);
        helper.assertTrue(movedOn.equals(List.of(new Report.MovedOn(old.get(first), 1))), "Moved on: " + movedOn);

        Files.writeString(file, "not an entry");
        trail = Trail.of(there, events(viewer, old));
        helper.assertTrue(trail.places().size() == 1 && trail.end() == Trail.End.UNKNOWN, "Of a broken file: " + trail);
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** As after a restart. */
    @GameTest
    public void theHistoryKnowsWhatGoesTogether(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        List<Integer> both = moveTwice(viewer);
        History again = new History(
                helper.getLevel().getServer().getWorldPath(LevelResource.ROOT).resolve("cromlech").resolve("history"),
                KEPT, Long.MAX_VALUE);
        for (int number : both) {
            Entry entry = works(viewer).history().get(number);
            helper.assertTrue(entry.equals(again.get(number)), again.get(number) + " and not " + entry);
        }
        helper.assertTrue(again.get(both.getLast()).over().contains(both.getFirst()), "Not one over the other");
        helper.assertTrue(again.get(both.getLast()).place().meets(again.get(both.getFirst()).place()), "Apart");
        Viewer.leave(viewer);
        helper.succeed();
    }

    // --- Windows

    @GameTest
    public void aReportCanBeApplied(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        helper.assertTrue(viewer.types("cromlech report").isEmpty(), "Told: " + viewer.told());
        assertMoved(helper, false, 3);
        viewer.clicks("cromlech.work.apply");
        assertMoved(helper, true, 3);
        helper.assertTrue(viewer.told().equals(List.of("cromlech.work.applied")) && viewer.chat().isEmpty(),
                "Told: " + viewer.told() + ", in the chat " + viewer.chat());
        // A second click does nothing more
        viewer.clicks("cromlech.work.apply");
        helper.assertTrue(viewer.chat().equals(List.of("cromlech.refusal.nothing_to_confirm")),
                "In the chat: " + viewer.chat());
        assertMoved(helper, true, 3);

        viewer.types("cromlech history");
        viewer.clicks("cromlech.history.undo");
        assertMoved(helper, false, 3);
        viewer.clicks("cromlech.history.undo");
        assertMoved(helper, false, 3);
        viewer.types("cromlech history");
        viewer.clicks("cromlech.history.redo");
        assertMoved(helper, true, 3);
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void aQuestionIsAskedInAWindow(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        fill(helper, CHEST.east(BY), Blocks.BARREL, 9);
        for (String command : List.of("cromlech apply", "cromlech report")) {
            helper.assertTrue(viewer.types(command).isEmpty(), "Told: " + viewer.told());
            helper.assertTrue(viewer.reads().contains("cromlech.report.lost"), "Not warned: " + viewer.reads());
            viewer.clicks("gui.cancel");
            viewer.cannot("nothing_to_confirm", () -> works(viewer).confirm(viewer.player));
        }
        viewer.types("cromlech apply");
        viewer.deop();
        viewer.clicks("cromlech.work.yes");
        assertBarrel(helper);
        viewer.op();
        viewer.clicks("cromlech.work.yes");
        assertMoved(helper, true, 3);
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** The window shows the place as it is: what was seen in the world may be older. */
    @GameTest
    public void aReportDoesNotReplaceThePreview(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        viewer.can(() -> {
            viewer.workshop().look(viewer.player, PreviewMode.AFTER);
            return null;
        });
        helper.setBlock(WALL.above(), Blocks.GOLD_BLOCK);
        viewer.types("cromlech report");
        viewer.clicks("cromlech.work.apply");
        helper.assertTrue(viewer.told().contains("cromlech.refusal.changed_since_shown"), "Told: " + viewer.told());
        helper.assertBlockPresent(Blocks.GOLD_BLOCK, WALL.above());
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void whoCannotApplyOnlyReads(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        helper.setBlock(STAND, Blocks.LODESTONE);
        viewer.types("cromlech report");
        helper.assertTrue(viewer.reads().contains("cromlech.refusal.bound_to_place"), "Read: " + viewer.reads());
        viewer.cannot("bound_to_place", () -> works(viewer).confirm(viewer.player));
        assertMoved(helper, false, 3);
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** Told again and again, never in the chat. A window which closes does not stop what waits. */
    @GameTest(maxTicks = 200)
    public void waitingIsToldAsLongAsItLasts(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        Viewer visitor = Viewer.visitor(helper, GameType.SURVIVAL);
        visitor.standAt(Vec3.atBottomCenterOf(helper.absolutePos(CHEST.above())));
        viewer.types("cromlech apply");
        viewer.types("cromlech report");
        viewer.clicks("gui.cancel");
        visitor.forgetPackets();
        viewer.forgetPackets();
        // Twice the time between two reminders: exactly two of them, whenever it starts
        helper.runAfterDelay(80, () -> {
            helper.assertTrue(viewer.told().equals(List.of("cromlech.work.waiting", "cromlech.work.waiting")),
                    "Told: " + viewer.told());
            helper.assertTrue(visitor.told().equals(List.of("cromlech.work.step_out", "cromlech.work.step_out")),
                    "The visitor is told: " + visitor.told());
            helper.assertTrue(viewer.chat().isEmpty() && visitor.chat().isEmpty(), "In the chat");
            assertMoved(helper, false, 3);
            helper.assertTrue(viewer.types("cromlech cancel").equals(List.of("cromlech.work.cancelled")),
                    "Not stopped");
            Viewer.leave(viewer, visitor);
            helper.succeed();
        });
    }

    /** Whatever a changed game sends. */
    @GameTest
    public void anyAnswerIsRead(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        fill(helper, CHEST.east(BY), Blocks.BARREL, 9);
        viewer.types("cromlech apply");
        Random random = new Random(5);
        String[] words = {"what", "number", "UNDO", "REDO", "confirm", "", "\0", "what\uFFFF"};
        for (int i = 0; i < 2000; i++) {
            CompoundTag tag = new CompoundTag();
            for (int j = random.nextInt(4); j > 0; j--) {
                String key = words[random.nextInt(words.length)];
                switch (random.nextInt(4)) {
                    case 0 -> tag.putInt(key, random.nextInt());
                    case 1 -> tag.putString(key, words[random.nextInt(words.length)]);
                    case 2 -> tag.put(key, new CompoundTag());
                    default -> tag.putDouble(key, Double.NaN);
                }
            }
            viewer.answers(random.nextInt(9) == 0 ? Optional.empty() : Optional.of(tag));
        }
        viewer.answers(Optional.of(StringTag.valueOf("CONFIRM")));
        assertBarrel(helper);
        Viewer.leave(viewer);
        helper.succeed();
    }

    // --- The disk

    static Path file(GameTestHelper helper, int number, boolean isOpen) {
        MinecraftServer server = helper.getLevel().getServer();
        return server.getWorldPath(LevelResource.ROOT).resolve("cromlech").resolve("history")
                .resolve(number + (isOpen ? ".open.nbt" : ".nbt"));
    }

    // The ticks of the tests do not wait for the disk, nor for the ten seconds before another try
    @GameTest(maxTicks = 1000000)
    public void theDiskIsToldBeforeAndAfter(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        int number = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().number();
        helper.assertTrue(Files.exists(file(helper, number, true)), "Not written before");
        long start = System.nanoTime();
        helper.onEachTick(() -> {
            if (System.nanoTime() - start > 180_000_000_000L)
                helper.fail("Still open after three minutes");
        });
        helper.succeedWhen(() -> {
            // Closed, or already too old: the other tests do more than the history keeps
            helper.assertTrue(
                    !Files.exists(file(helper, number, true)) && (Files.exists(file(helper, number, false))
                            || Workshop.of(helper.getLevel().getServer()).works().history().get(number) == null),
                    "Still open");
            Cromlech.LOGGER.info("Closed after {} ms, {} ticks", (System.nanoTime() - start) / 1_000_000,
                    helper.getTick());
            Viewer.leave(viewer);
        });
    }

    /** Puts the world back as an older save had it, here or there, then starts again like the server does. */
    private static void crash(Viewer viewer, Works.Answer done, List<BlockPos> notSaved) {
        Map<Cell, Change<Content>> changes = done.order().changes().changes();
        for (BlockPos pos : notSaved) {
            BlockPos at = viewer.helper.absolutePos(pos);
            changes.get(Content.cell(at)).before().write(viewer.level(), at);
        }
        // Blocks are never saved one by one: only the first versions, which left no marks, had to guess
        Saved whole = read(viewer, done.order().number());
        try {
            works(viewer).history()
                    .write(new Saved(whole.entry(), whole.changes(), whole.decorations(), whole.space(), null));
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
        Works again = new Works(viewer.workshop(), viewer.level().getServer());
        // Those of the other tests are not cut
        again.cut.removeIf(saved -> saved.entry().number() != done.order().number());
        viewer.helper.assertTrue(again.cut.size() == 1, "Not seen as cut");
        again.tick();
        viewer.helper.assertTrue(again.cut.isEmpty(), "Not finished");
    }

    /** The blocks come in any order. */
    @GameTest
    public void aComparatorWaitsForItsFloor(GameTestHelper helper) {
        BlockPos chest = new BlockPos(1, 2, 1);
        ServerLevel level = helper.getLevel();
        new Content(Blocks.COMPARATOR.defaultBlockState(), null).write(level, helper.absolutePos(chest.east()));
        helper.setBlock(chest.south(3), Blocks.CHEST);
        Content.read(level, helper.absolutePos(chest.south(3))).write(level, helper.absolutePos(chest));
        helper.assertBlockPresent(Blocks.COMPARATOR, chest.east());
        helper.succeed();
    }

    /** The chest of a copy is empty: its comparator has to see it, after a crash too. */
    @GameTest
    public void aCrashTellsTheComparators(GameTestHelper helper) {
        BlockPos chest = new BlockPos(1, 2, 1);
        BlockPos comparator = chest.east();
        Viewer viewer = Viewer.builder(helper);
        ServerLevel level = helper.getLevel();
        for (BlockPos floor : List.of(chest.below(), comparator.below()))
            helper.setBlock(floor, Blocks.STONE);
        helper.setBlock(chest, Blocks.CHEST);
        helper.setBlock(comparator,
                Blocks.COMPARATOR.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST)
                        .setValue(BlockStateProperties.POWERED, true));
        ((ComparatorBlockEntity) level.getBlockEntity(helper.absolutePos(comparator))).setOutputSignal(5);
        viewer.box(chest.below(), comparator);
        viewer.edit(Edit.move(new BlockPos(0, 0, 3), true));
        Works.Answer done = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE);
        BlockPos copy = helper.absolutePos(comparator.south(3));
        helper.assertTrue(level.getBlockTicks().hasScheduledTick(copy, Blocks.COMPARATOR), "Not told by the copy");
        Pending.NONE.put(level, done.order().touched().chunks(), done.order().changes().changes().keySet());
        helper.assertFalse(level.getBlockTicks().hasScheduledTick(copy, Blocks.COMPARATOR), "Told already");
        crash(viewer, done, List.of(chest.south(3), comparator.south(3)));
        helper.assertTrue(level.getBlockState(copy).is(Blocks.COMPARATOR), "Fell down");
        helper.assertTrue(level.getBlockTicks().hasScheduledTick(copy, Blocks.COMPARATOR), "Not told");
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** A painting may be in the chunk next to its wall: the game has to read it before anything is finished. */
    @GameTest
    public void aCrashWaitsForTheDecorations(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        ArmorStand stand = helper.spawn(EntityTypes.ARMOR_STAND, STAND);
        Works.Answer done = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE);
        Saved saved = viewer.can(() -> read(viewer, done.order().number()));
        Saved alone = new Saved(saved.entry(), new ChangeSet<>(Map.of()), saved.decorations(), saved.space(),
                saved.extras());
        helper.assertTrue(
                alone.chunks()
                        .equals(new HashSet<>(List.of(ChunkPos.containing(helper.absolutePos(STAND)),
                                ChunkPos.containing(helper.absolutePos(STAND.east(BY)))))),
                "Chunks: " + alone.chunks());
        helper.assertTrue(saved.chunks().containsAll(alone.chunks()), "Chunks: " + saved.chunks());
        stand.discard();
        Viewer.leave(viewer);
        helper.succeed();
    }

    private static Saved read(Viewer viewer, int number) {
        try {
            return works(viewer).history().read(number, viewer.level().registryAccess());
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    @GameTest
    public void aCrashLeavesNoHalf(GameTestHelper helper) {
        List<BlockPos> here = List.of(WALL, WALL.above(), CHEST, TORCH);
        List<BlockPos> there = here.stream().map(pos -> pos.east(BY)).toList();
        for (List<BlockPos> notSaved : List.of(here, there, List.<BlockPos>of())) {
            Viewer viewer = prepare(helper);
            ItemFrame frame = new ItemFrame(helper.getLevel(), helper.absolutePos(WALL.above().north()),
                    Direction.NORTH);
            helper.getLevel().addFreshEntity(frame);
            Works.Answer done = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE);
            // The frame was saved in neither place, or in the old one
            Entity moved = helper.getLevel().getEntity(frame.getUUID());
            moved.discard();
            if (notSaved == here)
                done.order().decorations().getFirst().putBack(helper.getLevel());
            // Somebody took two diamonds, and the disk knows it
            int diamonds = notSaved.isEmpty() ? 1 : 3;
            if (notSaved.isEmpty())
                fill(helper, CHEST.east(BY), Blocks.CHEST, diamonds);
            crash(viewer, done, notSaved);
            assertMoved(helper, true, diamonds);
            List<ItemFrame> frames = around(helper, ItemFrame.class);
            helper.assertTrue(frames.size() == 1
                    && frames.getFirst().blockPosition().equals(helper.absolutePos(WALL.above().north().east(BY))),
                    "Frames: " + frames);
            frames.getFirst().discard();
            request(viewer, Order.Kind.UNDO, Works.Outcome.DONE);
            assertMoved(helper, false, diamonds);
            Viewer.leave(viewer);
        }
        helper.succeed();
    }

    /** Fails with half of the blocks written. */
    static Order failing(Order order) {
        Changes<Content> changes = new Changes<>(order.changes().changes()) {
            @Override
            public Set<Map.Entry<Cell, Change<Content>>> entrySet() {
                Iterator<Map.Entry<Cell, Change<Content>>> all = super.entrySet().iterator();
                int size = this.size();
                return new AbstractSet<>() {
                    @Override
                    public int size() {
                        return size;
                    }

                    @Override
                    public Iterator<Map.Entry<Cell, Change<Content>>> iterator() {
                        return new Iterator<>() {
                            private int count = 0;
                            private boolean isWritten = false;
                            private Map.Entry<Cell, Change<Content>> last = null;

                            @Override
                            public boolean hasNext() {
                                return all.hasNext();
                            }

                            @Override
                            public Map.Entry<Cell, Change<Content>> next() {
                                Map.Entry<Cell, Change<Content>> one = all.next();
                                // Not when it is only saved
                                isWritten |= count < size / 2 && last != null
                                        && order.level().getBlockState(Content.pos(last.getKey())) == last.getValue()
                                                .after().state()
                                        && last.getValue().after().state() != last.getValue().before().state();
                                if (count++ >= size / 2 && isWritten)
                                    throw new IllegalStateException("On purpose");
                                last = one;
                                return one;
                            }
                        };
                    }
                };
            }
        };
        return new Order(order.kind(), order.number(), order.before(), order.after(), order.level(),
                new ChangeSet<>(changes), order.decorations(), order.space(), order.extras(), order.report(),
                order.touched());
    }

    /** The disk does not have the first change yet: its file must outlive the failure of the second one. */
    @GameTest
    public void aFailedUndoKeepsTheEntry(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        int number = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().number();
        Order undo = viewer.can(() -> works(viewer).prepare(viewer.player, Order.Kind.UNDO, null));
        viewer.cannot("failed", () -> {
            works(viewer).carryOut(viewer.player, failing(undo));
            return null;
        });
        assertMoved(helper, true, 3);
        helper.assertTrue(Files.exists(file(helper, number, true)), "The file of the first change is gone");
        helper.assertFalse(works(viewer).history().get(number).isUndone(), "Told as undone");
        request(viewer, Order.Kind.UNDO, Works.Outcome.DONE);
        assertMoved(helper, false, 3);
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void aFailurePutsEverythingBack(GameTestHelper helper) {
        Viewer viewer = prepare(helper);
        ItemFrame frame = new ItemFrame(helper.getLevel(), helper.absolutePos(WALL.above().north()), Direction.NORTH);
        helper.getLevel().addFreshEntity(frame);
        Order order = viewer.can(() -> works(viewer).prepare(viewer.player, Order.Kind.APPLY, null));
        Order failing = failing(order);
        viewer.cannot("failed", () -> {
            works(viewer).carryOut(viewer.player, failing);
            return null;
        });
        assertMoved(helper, false, 3);
        List<ItemFrame> frames = around(helper, ItemFrame.class);
        helper.assertTrue(frames.size() == 1 && frames.getFirst().position().equals(frame.position()),
                "Frames: " + frames);
        frames.getFirst().discard();
        helper.assertTrue(works(viewer).history().get(order.number()) == null
                && !Files.exists(file(helper, order.number(), true)), "The history tells about it");
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** A large change takes many megabytes. */
    @GameTest
    public void theHistoryTakesOnlySomeRoom(GameTestHelper helper) throws IOException, Refusal {
        Viewer viewer = prepare(helper);
        Order order = viewer.can(() -> works(viewer).prepare(viewer.player, Order.Kind.APPLY, null));
        Path folder = Files.createTempDirectory("cromlech-history");
        long one = 0;
        for (long room : new long[]{Long.MAX_VALUE, 1, 3}) {
            History history = new History(folder.resolve("room" + room), KEPT, room == 3 ? one * 3 + one / 2 : room);
            for (int number = 1; number <= 6; number++) {
                Entry entry = new Entry(number, history.nextStep(), viewer.player.getUUID(), "Somebody", 7, false, 1,
                        order.before(), order.after(), 0);
                history.write(new Saved(entry, order.changes(), order.decorations(), order.space(), order.extras()));
                if (number > 1)
                    history.close(number);
            }
            one = Files.size(folder.resolve("room" + Long.MAX_VALUE).resolve("3.nbt"));
            List<Integer> kept = history.all().stream().map(Entry::number).toList();
            helper.assertTrue(
                    kept.equals(
                            room == 1 ? List.of(1, 6) : room == 3 ? List.of(1, 4, 5, 6) : List.of(1, 2, 3, 4, 5, 6)),
                    "Kept with room for " + room + ": " + kept);
            helper.assertTrue(Files.exists(folder.resolve("room" + room).resolve("3.nbt")) == (room > 3),
                    "The file is still there");
        }
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void theHistoryIsReadAsItWasWritten(GameTestHelper helper) throws IOException, Refusal {
        Viewer viewer = prepare(helper);
        Order order = viewer.can(() -> works(viewer).prepare(viewer.player, Order.Kind.APPLY, null));
        Path folder = Files.createTempDirectory("cromlech-history");
        History history = new History(folder.resolve("new"), KEPT, Long.MAX_VALUE);
        for (int number = 1; number <= KEPT + 5; number++) {
            Entry entry = new Entry(number, history.nextStep(), viewer.player.getUUID(), "Somebody", 7, false, 1,
                    order.before(), order.after(), 0);
            history.write(new Saved(entry, order.changes(), order.decorations(), order.space(), order.extras()));
            if (number > 2)
                history.close(number);
        }
        helper.assertTrue(history.open().equals(List.of(1, 2)), "Open: " + history.open());
        history.write(new Saved(history.get(50).flipped(history.nextStep(), 8), order.changes(), List.of(),
                order.space(), order.extras()));
        Files.writeString(folder.resolve("new").resolve("7000.nbt"), "not an entry");

        // As after a restart: the oldest are gone, but not those the disk may not have
        History again = new History(folder.resolve("new"), KEPT, Long.MAX_VALUE);
        helper.assertTrue(again.open().equals(List.of(1, 2, 50)), "Open again: " + again.open());
        helper.assertTrue(again.get(3) == null && again.get(5) == null && again.get(6) != null && again.get(1) != null,
                "Kept: " + again.all().stream().map(Entry::number).toList());
        helper.assertTrue(again.get(50).isUndone() && !again.get(51).isUndone(), "The newest file is not read");
        helper.assertTrue(again.nextNumber() == KEPT + 6 && again.nextStep() == history.nextStep(),
                "Numbers are used twice");
        Saved read = again.read(51, helper.getLevel().registryAccess());
        helper.assertTrue(read.changes().equals(order.changes()), "Other blocks: " + read.changes());
        helper.assertTrue(
                read.space().numbers().length > 0 && Arrays.equals(read.space().numbers(), order.space().numbers()),
                "Another space");
        CompoundTag old = read.write();
        old.remove("space");
        helper.assertTrue(Saved.read(old, helper.getLevel().registryAccess()).space().numbers().length > 0,
                "A file without its space watches nothing");
        helper.assertTrue(read.entry().equals(history.get(51)), "Another entry: " + read.entry());
        Viewer.leave(viewer);
        helper.succeed();
    }
}
