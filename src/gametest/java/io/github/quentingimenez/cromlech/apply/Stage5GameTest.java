/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.gametest.Viewer;
import io.github.quentingimenez.cromlech.operation.Edit;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.world.Content;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.ShelfBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

/** What an audit of the changes of the world and of their journal found. */
public class Stage5GameTest {
    private static final BlockPos ONE = new BlockPos(1, 1, 1);
    private static final int BY = 4;
    /** Always from one chunk to the next one, and above the other tests. */
    private static final BlockPos FAR = new BlockPos(16, 0, 0);
    private static final int ABOVE = 40;

    private static Viewer move(GameTestHelper helper, BlockPos from, BlockPos to, BlockPos by) {
        Viewer viewer = Viewer.builder(helper);
        viewer.standAt(Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(1, 1, 7))));
        viewer.box(from, to);
        viewer.edit(Edit.move(by, false));
        return viewer;
    }

    private static Works works(Viewer viewer) {
        return viewer.workshop().works();
    }

    private static Works.Answer request(Viewer viewer, Order.Kind kind, Works.Outcome wanted) {
        Works.Answer answer = viewer.can(() -> works(viewer).request(viewer.player, kind, null));
        viewer.helper.assertTrue(answer.outcome() == wanted,
                kind + " is " + answer.outcome() + " " + answer.order().report());
        return answer;
    }

    private static BaseContainerBlockEntity chest(GameTestHelper helper, BlockPos pos, int diamonds) {
        helper.setBlock(pos, Blocks.CHEST);
        BaseContainerBlockEntity chest = helper.getBlockEntity(pos, BaseContainerBlockEntity.class);
        chest.setItem(0, new ItemStack(Items.DIAMOND, diamonds));
        return chest;
    }

    private static int diamonds(ServerLevel level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof BaseContainerBlockEntity chest ? chest.getItem(0).getCount() : -1;
    }

    private static ItemFrame frame(GameTestHelper helper, BlockPos wall, ItemStack shown) {
        ItemFrame frame = new ItemFrame(helper.getLevel(), helper.absolutePos(wall).north(), Direction.NORTH);
        frame.setItem(shown, false);
        helper.getLevel().addFreshEntity(frame);
        return frame;
    }

    /** Runs once both places are there, with their entities. */
    private static void whenLoaded(GameTestHelper helper, Runnable test) {
        ServerLevel level = helper.getLevel();
        BlockPos from = helper.absolutePos(ONE);
        List<ChunkPos> chunks = new java.util.ArrayList<>();
        for (int x = -1; x <= 2; x++)
            for (int z = -1; z <= 1; z++)
                chunks.add(new ChunkPos((from.getX() >> 4) + x, (from.getZ() >> 4) + z));
        chunks.forEach(chunk -> level.setChunkForced(chunk.x(), chunk.z(), true));
        boolean[] isDone = {false};
        helper.onEachTick(() -> {
            if (isDone[0] || !chunks.stream().allMatch(chunk -> level.areEntitiesLoaded(chunk.pack())))
                return;
            isDone[0] = true;
            test.run();
        });
    }

    private static Path file(GameTestHelper helper, String name) {
        return helper.getLevel().getServer().getWorldPath(LevelResource.ROOT).resolve("cromlech").resolve("history")
                .resolve(name);
    }

    private static Path file(GameTestHelper helper, int number, boolean isOpen) {
        return file(helper, number + (isOpen ? ".open.nbt" : ".nbt"));
    }

    private static boolean isClosed(GameTestHelper helper, int number) {
        return Files.exists(file(helper, number, false)) && !Files.exists(file(helper, number, true));
    }

    // --- What to know before

    /** A house with a room of air: what is put in the room later is at no place which changes. */
    private static Viewer house(GameTestHelper helper) {
        for (BlockPos pos : BlockPos.betweenClosed(new BlockPos(0, 1, 0), new BlockPos(2, 4, 2)))
            helper.setBlock(pos, Blocks.STONE);
        helper.setBlock(new BlockPos(1, 2, 1), Blocks.AIR);
        helper.setBlock(new BlockPos(1, 3, 1), Blocks.AIR);
        return move(helper, new BlockPos(0, 1, 0), new BlockPos(2, 4, 2), new BlockPos(BY, 0, 0));
    }

    @GameTest
    public void whatWasPutInARoomSinceIsTold(GameTestHelper helper) {
        Viewer viewer = house(helper);
        request(viewer, Order.Kind.APPLY, Works.Outcome.DONE);
        BlockPos room = new BlockPos(1 + BY, 2, 1);
        // Grass grows and snow falls: nobody put them there
        helper.setBlock(room.above(), Blocks.SNOW);
        request(viewer, Order.Kind.UNDO, Works.Outcome.DONE);
        request(viewer, Order.Kind.REDO, Works.Outcome.DONE);
        chest(helper, room, 5);
        request(viewer, Order.Kind.UNDO, Works.Outcome.ASKED);
        viewer.can(() -> works(viewer).confirm(viewer.player));
        helper.assertTrue(diamonds(helper.getLevel(), helper.absolutePos(room)) == 5, "The chest went away");
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void whatHangsOnAWallWhichGoesIsTold(GameTestHelper helper) {
        helper.setBlock(ONE, Blocks.STONE);
        helper.setBlock(ONE.above(), Blocks.OAK_FENCE);
        Viewer viewer = move(helper, ONE, ONE.above(), new BlockPos(BY, 0, 0));
        request(viewer, Order.Kind.APPLY, Works.Outcome.DONE);
        // Put there since: it does not go back with the wall
        ItemFrame frame = frame(helper, ONE.east(BY), new ItemStack(Items.DIAMOND));
        List<Cell> loose = request(viewer, Order.Kind.UNDO, Works.Outcome.ASKED).order().report().loose();
        helper.assertTrue(loose.equals(List.of(Content.cell(frame.blockPosition()))), "Loose: " + loose);
        frame.discard();
        // An animal would run away
        LeashFenceKnotEntity knot = LeashFenceKnotEntity.createKnot(helper.getLevel(),
                helper.absolutePos(ONE.east(BY).above()));
        loose = request(viewer, Order.Kind.UNDO, Works.Outcome.ASKED).order().report().loose();
        helper.assertTrue(loose.equals(List.of(Content.cell(knot.getPos()))), "Loose: " + loose);
        knot.discard();
        request(viewer, Order.Kind.UNDO, Works.Outcome.DONE);
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void creaturesInTheHouseAreTold(GameTestHelper helper) {
        Viewer viewer = house(helper);
        Cow cow = helper.spawn(EntityTypes.COW, new BlockPos(1, 2, 1));
        int creatures = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().report().creatures();
        helper.assertTrue(creatures == 1, "Creatures: " + creatures);
        cow.discard();
        creatures = request(viewer, Order.Kind.UNDO, Works.Outcome.DONE).order().report().creatures();
        helper.assertTrue(creatures == 0, "Creatures: " + creatures);
        Viewer.leave(viewer);
        helper.succeed();
    }

    // --- What waits for its time

    /** As somebody who walks out leaves them: they come back up by themselves a second later. */
    private static void press(GameTestHelper helper, BlockPos plate, BlockPos button) {
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(plate);
        level.setBlock(at, level.getBlockState(at).setValue(BlockStateProperties.POWERED, true), 2);
        level.scheduleTick(at, Blocks.STONE_PRESSURE_PLATE, 20);
        at = helper.absolutePos(button);
        ((ButtonBlock) Blocks.STONE_BUTTON).press(level.getBlockState(at), level, at, null);
    }

    private static void assertPressed(GameTestHelper helper, boolean isPressed, BlockPos... all) {
        for (BlockPos pos : all) {
            BlockState state = helper.getBlockState(pos);
            helper.assertTrue(state.getOptionalValue(BlockStateProperties.POWERED).equals(Optional.of(isPressed)),
                    pos + " is " + state);
        }
    }

    private static final BlockPos PLATE = new BlockPos(1, 2, 1);
    private static final BlockPos BUTTON = new BlockPos(1, 2, 3);

    private static Viewer preparePlates(GameTestHelper helper) {
        for (BlockPos pos : BlockPos.betweenClosed(new BlockPos(1, 1, 1), new BlockPos(1, 1, 3)))
            helper.setBlock(pos, Blocks.STONE);
        helper.setBlock(PLATE, Blocks.STONE_PRESSURE_PLATE);
        helper.setBlock(BUTTON,
                Blocks.STONE_BUTTON.defaultBlockState().setValue(BlockStateProperties.ATTACH_FACE, AttachFace.FLOOR));
        press(helper, PLATE, BUTTON);
        return move(helper, new BlockPos(1, 1, 1), new BlockPos(1, 2, 3), new BlockPos(BY, 0, 0));
    }

    @GameTest(maxTicks = 200)
    public void whatIsPressedComesBackUp(GameTestHelper helper) {
        Viewer viewer = preparePlates(helper);
        request(viewer, Order.Kind.APPLY, Works.Outcome.DONE);
        assertPressed(helper, true, PLATE.east(BY), BUTTON.east(BY));
        helper.runAfterDelay(60, () -> {
            assertPressed(helper, false, PLATE.east(BY), BUTTON.east(BY));
            // It was pressed when it left: it is again, for the time which was left
            request(viewer, Order.Kind.UNDO, Works.Outcome.DONE);
        });
        helper.runAfterDelay(120, () -> {
            assertPressed(helper, false, PLATE, BUTTON);
            Viewer.leave(viewer);
            helper.succeed();
        });
    }

    @GameTest(maxTicks = 200)
    public void whatACopyPressesComesBackUp(GameTestHelper helper) {
        Viewer viewer = preparePlates(helper);
        viewer.edit(Edit.resetMotion());
        viewer.edit(Edit.move(new BlockPos(BY, 0, 0), true));
        request(viewer, Order.Kind.APPLY, Works.Outcome.DONE);
        helper.runAfterDelay(60, () -> {
            assertPressed(helper, false, PLATE, BUTTON, PLATE.east(BY), BUTTON.east(BY));
            Viewer.leave(viewer);
            helper.succeed();
        });
    }

    // --- What a copy must not have twice

    @GameTest
    public void aCopiedFurnaceGivesNoExperience(GameTestHelper helper) {
        helper.setBlock(ONE, Blocks.FURNACE);
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(ONE);
        Content furnace = Content.read(level, at);
        CompoundTag used = new CompoundTag();
        used.putInt("minecraft:iron_ingot_from_smelting_raw_iron", 64);
        furnace.data().put("RecipesUsed", used);
        furnace.write(level, at);
        Viewer viewer = Viewer.builder(helper);
        viewer.box(ONE, ONE.above());
        viewer.edit(Edit.move(new BlockPos(BY, 0, 0), true));
        request(viewer, Order.Kind.APPLY, Works.Outcome.DONE);
        String first = String.valueOf(Content.read(level, at).data());
        String copy = String.valueOf(Content.read(level, at.east(BY)).data());
        helper.assertTrue(first.contains("raw_iron"), "The first one lost it: " + first);
        helper.assertFalse(copy.contains("raw_iron"), "Twice the experience: " + copy);
        Viewer.leave(viewer);
        helper.succeed();
    }

    // --- Contents which are broken, or made to harm

    /** More than the game accepts: such a stack is dropped without a word when it is saved. */
    @GameTest
    public void whatCannotBeSavedDoesNotMove(GameTestHelper helper) {
        BaseContainerBlockEntity chest = chest(helper, ONE, 3);
        chest.getItem(0).setCount(120);
        Viewer viewer = move(helper, ONE, ONE.above(), new BlockPos(BY, 0, 0));
        viewer.cannot("unreadable", () -> works(viewer).request(viewer.player, Order.Kind.APPLY, null));
        helper.assertTrue(diamonds(helper.getLevel(), helper.absolutePos(ONE)) == 120, "The chest changed");
        chest.getItem(0).setCount(64);
        request(viewer, Order.Kind.APPLY, Works.Outcome.DONE);
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void aFrameWhichCannotBeSavedDoesNotMove(GameTestHelper helper) {
        helper.setBlock(ONE, Blocks.STONE);
        ItemFrame frame = frame(helper, ONE, new ItemStack(Items.DIAMOND));
        frame.getItem().setCount(120);
        Viewer viewer = move(helper, ONE, ONE.above(), new BlockPos(BY, 0, 0));
        viewer.cannot("unreadable", () -> works(viewer).request(viewer.player, Order.Kind.APPLY, null));
        helper.assertTrue(!frame.isRemoved() && frame.getItem().getCount() == 120, "The frame changed");
        frame.discard();
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** What goes away has to come back with an undo: it is saved as well. */
    @GameTest
    public void whatIsInTheWayIsReadToo(GameTestHelper helper) {
        helper.setBlock(ONE, Blocks.STONE);
        chest(helper, ONE.east(BY), 3).getItem(0).setCount(120);
        Viewer viewer = move(helper, ONE, ONE.above(), new BlockPos(BY, 0, 0));
        viewer.cannot("unreadable", () -> works(viewer).request(viewer.player, Order.Kind.APPLY, null));
        helper.setBlock(ONE.east(BY), Blocks.AIR);
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** The mod an item came from is gone since. */
    @GameTest
    public void whatCannotBeReadBackIsNotUndone(GameTestHelper helper) throws IOException {
        chest(helper, ONE.east(BY), 9);
        helper.setBlock(ONE, Blocks.STONE);
        Viewer viewer = move(helper, ONE, ONE.above(), new BlockPos(BY, 0, 0));
        int number = request(viewer, Order.Kind.APPLY, Works.Outcome.ASKED).order().number();
        viewer.can(() -> works(viewer).confirm(viewer.player));
        Path file = file(helper, number, true);
        CompoundTag tag = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
        tag.put("contents", replaced(tag.get("contents"), "minecraft:diamond", "gone:ruby"));
        NbtIo.writeCompressed(tag, file);
        viewer.cannot("unreadable", () -> works(viewer).request(viewer.player, Order.Kind.UNDO, null));
        helper.assertBlockPresent(Blocks.STONE, ONE.east(BY));
        Viewer.leave(viewer);
        helper.succeed();
    }

    private static Tag replaced(Tag tag, String from, String to) {
        try {
            return net.minecraft.nbt.TagParser.create(NbtOps.INSTANCE).parseFully(tag.toString().replace(from, to));
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException broken) {
            throw new IllegalStateException(broken);
        }
    }

    /** It must neither stop the server nor keep it from starting. */
    @GameTest
    public void aBrokenHistoryDoesNotStopTheServer(GameTestHelper helper) throws IOException {
        helper.setBlock(ONE, Blocks.STONE);
        Viewer viewer = move(helper, ONE, ONE.above(), new BlockPos(BY, 0, 0));
        int number = request(viewer, Order.Kind.APPLY, Works.Outcome.DONE).order().number();
        CompoundTag tag = NbtIo.readCompressed(file(helper, number, true), NbtAccounter.unlimitedHeap());
        CompoundTag deep = new CompoundTag();
        for (int i = 0; i < 600; i++) {
            CompoundTag around = new CompoundTag();
            around.put("in", deep);
            deep = around;
        }
        tag.put("deep", deep);
        Path nested = file(helper, number, true);
        NbtIo.writeCompressed(tag, nested);
        byte[] whole = Files.readAllBytes(nested);
        Path cut = file(helper, (number + 1) + ".open.nbt");
        Files.write(cut, java.util.Arrays.copyOf(whole, whole.length / 2));
        try {
            Works again = new Works(viewer.workshop(), helper.getLevel().getServer());
            helper.assertTrue(again.cut.stream().noneMatch(saved -> saved.entry().number() == number), "It was read");
            int next = again.history().nextNumber();
            helper.assertTrue(next == number + 2, "It would be written over: " + next);
            viewer.cannot("cannot_read", () -> works(viewer).request(viewer.player, Order.Kind.UNDO, null));
            helper.assertTrue(Files.exists(nested) && Files.exists(cut), "The files are gone");
        } finally {
            Files.deleteIfExists(cut);
        }
        Viewer.leave(viewer);
        helper.succeed();
    }

    private static void heavy(ServerLevel level, BlockPos pos) {
        level.setBlockAndUpdate(pos, Blocks.OAK_SHELF.defaultBlockState());
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        book.set(DataComponents.WRITTEN_BOOK_CONTENT,
                new WrittenBookContent(Filterable.passThrough("Heavy"), "Somebody", 0,
                        Collections.nCopies(100, Filterable.passThrough(Component.literal("a".repeat(32_000)))), true));
        ((ShelfBlockEntity) level.getBlockEntity(pos)).setItem(0, book);
    }

    /** Each player who comes near receives all the shelves of a chunk at once, and is thrown out above 8 MiB. */
    @GameTest(maxTicks = 4000)
    public void aChunkDoesNotGetTooHeavy(GameTestHelper helper) {
        whenLoaded(helper, () -> {
            ServerLevel level = helper.getLevel();
            BlockPos from = ONE.above(ABOVE);
            BlockPos to = from.offset(FAR);
            heavy(level, helper.absolutePos(from));
            Viewer viewer = move(helper, from, from.above(), FAR);
            request(viewer, Order.Kind.APPLY, Works.Outcome.DONE);
            heavy(level, helper.absolutePos(from.above()));
            // There were none before, or two far away from each other
            viewer.cannot("too_heavy", () -> works(viewer).request(viewer.player, Order.Kind.UNDO, null));
            helper.assertTrue(level.getBlockState(helper.absolutePos(to)).is(Blocks.OAK_SHELF), "It was undone");
            level.setBlockAndUpdate(helper.absolutePos(from.above()), Blocks.AIR.defaultBlockState());
            request(viewer, Order.Kind.UNDO, Works.Outcome.DONE);
            // Out of a chunk which is too heavy already
            heavy(level, helper.absolutePos(from.above()));
            request(viewer, Order.Kind.REDO, Works.Outcome.ASKED);
            viewer.can(() -> works(viewer).confirm(viewer.player));
            for (BlockPos pos : List.of(from, from.above(), to))
                level.setBlockAndUpdate(helper.absolutePos(pos), Blocks.AIR.defaultBlockState());
            Viewer.leave(viewer);
            helper.succeed();
        });
    }

    // --- The disk

    private static Optional<CompoundTag> onDisk(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().chunkMap
                .read(ChunkPos.containing(pos)).join().flatMap(chunk -> chunk.getListOrEmpty("block_entities")
                        .compoundStream().filter(tag -> tag.getIntOr("x", 0) == pos.getX()
                                && tag.getIntOr("y", 0) == pos.getY() && tag.getIntOr("z", 0) == pos.getZ())
                        .findFirst());
    }

}
