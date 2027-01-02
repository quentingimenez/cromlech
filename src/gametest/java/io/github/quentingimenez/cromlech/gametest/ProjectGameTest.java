/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.gametest;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import io.github.quentingimenez.cromlech.Limits;
import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.Motion;
import io.github.quentingimenez.cromlech.core.Runs;
import io.github.quentingimenez.cromlech.operation.Edit;
import io.github.quentingimenez.cromlech.operation.Selection;
import io.github.quentingimenez.cromlech.preview.PreviewMode;
import io.github.quentingimenez.cromlech.preview.Previews;
import io.github.quentingimenez.cromlech.project.Height;
import io.github.quentingimenez.cromlech.project.OutlineStyle;
import io.github.quentingimenez.cromlech.project.PlayerSettings;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.project.ShapeKind;
import io.github.quentingimenez.cromlech.tool.Wand;
import io.github.quentingimenez.cromlech.world.Content;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

public class ProjectGameTest {
    private static Selection selection(Viewer viewer) {
        return viewer.can(() -> viewer.workshop().plan(viewer.workshop().current(viewer.actor())).selection());
    }

    private static Cell cell(GameTestHelper helper, int x, int y, int z) {
        return Content.cell(helper.absolutePos(new BlockPos(x, y, z)));
    }

    @GameTest
    public void heightStopsAtTheFirstEmptyLayer(GameTestHelper helper) {
        for (int y = 1; y <= 4; y++)
            helper.setBlock(new BlockPos(2, y, 2), Blocks.STONE);
        helper.setBlock(new BlockPos(2, 6, 2), Blocks.STONE);
        Viewer viewer = Viewer.builder(helper);
        viewer.box(new BlockPos(1, 1, 1), new BlockPos(3, 1, 3));
        Selection guessed = selection(viewer);
        helper.assertTrue(guessed.bottom() == cell(helper, 0, 1, 0).y(), "Wrong bottom");
        helper.assertTrue(guessed.top() == cell(helper, 0, 4, 0).y(), "Wrong top: " + guessed.top());
        helper.assertTrue(guessed.cells().size() == 3 * 3 * 4, "Wrong size: " + guessed.cells().size());

        int bottom = guessed.bottom();
        viewer.edit(Edit.height(Optional.of(new Height(bottom + 5, bottom))));
        helper.assertTrue(selection(viewer).top() == bottom + 5, "The chosen height is not used");
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void someBlocksAreLeftAlone(GameTestHelper helper) {
        helper.setBlock(new BlockPos(1, 1, 1), Blocks.OAK_LEAVES);
        helper.setBlock(new BlockPos(2, 1, 1), Blocks.STONE);
        helper.setBlock(new BlockPos(3, 1, 1), Blocks.DIRT);
        Viewer viewer = Viewer.builder(helper);
        viewer.box(new BlockPos(1, 1, 1), new BlockPos(3, 1, 1));
        viewer.edit(Edit.ignore("#leaves"));
        viewer.edit(Edit.ignore("minecraft:dirt"));
        viewer.cannot("unknown_block",
                () -> Edit.ignore("no_such_block").apply(viewer.workshop().current(viewer.actor())));
        viewer.cannot("unknown_block",
                () -> Edit.ignore("#no_such_tag").apply(viewer.workshop().current(viewer.actor())));
        helper.assertTrue(selection(viewer).cells().equals(Set.of(cell(helper, 2, 1, 1))), "Leaves or dirt are chosen");
        viewer.edit(Edit.stopIgnoring("dirt"));
        helper.assertTrue(selection(viewer).cells().contains(cell(helper, 3, 1, 1)), "Dirt is still left alone");

        BlockPos stone = helper.absolutePos(new BlockPos(2, 1, 1));
        BlockPos outside = helper.absolutePos(new BlockPos(5, 3, 5));
        helper.assertFalse(viewer.can(() -> viewer.workshop().toggleBlock(viewer.player, stone)), "Taken in");
        helper.assertTrue(viewer.can(() -> viewer.workshop().toggleBlock(viewer.player, outside)), "Left out");
        helper.assertFalse(selection(viewer).cells().contains(Content.cell(stone)), "Block not left out");
        helper.assertTrue(selection(viewer).cells().contains(Content.cell(outside)), "Block not taken in");
        helper.assertTrue(viewer.can(() -> viewer.workshop().toggleBlock(viewer.player, stone)), "Not taken back");
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void polygonFollowsItsCorners(GameTestHelper helper) {
        helper.setBlock(new BlockPos(1, 1, 1), Blocks.STONE);
        Viewer viewer = Viewer.builder(helper);
        viewer.box(new BlockPos(1, 1, 1), new BlockPos(6, 1, 1));
        viewer.edit(Edit.shape(Optional.of(ShapeKind.POLYGON)));
        viewer.cannot("polygon.too_few", () -> viewer.workshop().plan(viewer.workshop().current(viewer.actor())));
        viewer.edit(Edit.addPoint(helper.absolutePos(new BlockPos(1, 1, 6)), helper.getLevel().dimension()));
        Selection triangle = selection(viewer);
        helper.assertTrue(triangle.cells().contains(cell(helper, 1, 1, 6)), "A corner is out");
        helper.assertTrue(triangle.cells().contains(cell(helper, 2, 1, 2)), "The middle is out");
        helper.assertFalse(triangle.cells().contains(cell(helper, 6, 1, 6)), "The far corner of the box is in");
        Viewer.leave(viewer);
        helper.succeed();
    }

    private static BlockPos place(GameTestHelper helper, int x, int y, int z) {
        return helper.absolutePos(new BlockPos(x, y, z));
    }

    private static void checkShape(Viewer viewer, ShapeKind kind, boolean isChosen) {
        viewer.withProject(project -> {
            viewer.helper.assertTrue(project.kind() == kind, "Not a " + kind + ": " + project.points());
            viewer.helper.assertTrue(project.chosenShape().equals(isChosen ? Optional.of(kind) : Optional.empty()),
                    "Chosen: " + project.chosenShape());
        });
    }

    private static void addPoint(Viewer viewer, int x, int y, int z) {
        viewer.can(() -> viewer.workshop().addPoint(viewer.player, place(viewer.helper, x, y, z)));
    }

    private static void checkColumns(Viewer viewer, int count) {
        int found = selection(viewer).columns().size();
        viewer.helper.assertTrue(found == count, found + " columns and not " + count);
    }

    /** Nobody has to say what the points draw. */
    @GameTest
    public void thePointsTellTheShape(GameTestHelper helper) {
        helper.setBlock(new BlockPos(1, 1, 1), Blocks.STONE);
        Viewer viewer = Viewer.builder(helper);
        viewer.box(new BlockPos(1, 1, 1), new BlockPos(6, 1, 3));
        checkShape(viewer, ShapeKind.BOX, false);

        // An L, with sides along the blocks
        addPoint(viewer, 3, 1, 6);
        checkShape(viewer, ShapeKind.STRAIGHT, false);
        checkColumns(viewer, 6 * 3 + 3 * 3);
        helper.assertTrue(selection(viewer).cells().contains(cell(helper, 6, 1, 1)), "The end of the L is out");
        helper.assertFalse(selection(viewer).cells().contains(cell(helper, 4, 1, 4)), "The hollow of the L is in");

        // Over a corner: it only tells how high
        addPoint(viewer, 1, 3, 1);
        checkShape(viewer, ShapeKind.STRAIGHT, false);
        helper.assertTrue(selection(viewer).top() == cell(helper, 0, 3, 0).y(), "Not as high as its points");
        checkColumns(viewer, 6 * 3 + 3 * 3);

        // Around them, but in no order: no outline can be told from them
        addPoint(viewer, 6, 1, 6);
        addPoint(viewer, 4, 1, 3);
        checkShape(viewer, ShapeKind.BOX, false);
        checkColumns(viewer, 6 * 6);
        viewer.withProject(project -> viewer.cannot("polygon.crossed", () -> Edit.nextShape().apply(project)));

        // Only diagonals can follow these
        viewer.edit(Edit.clearPoints());
        for (int[] point : new int[][]{{4, 5}, {1, 5}, {6, 8}, {3, 2}})
            addPoint(viewer, point[0], 1, point[1]);
        checkShape(viewer, ShapeKind.BOX, false);
        viewer.withProject(project -> viewer.cannot("straight.unclear",
                () -> viewer.workshop().plan(project.withChosenShape(Optional.of(ShapeKind.STRAIGHT)))));
        viewer.edit(Edit.nextShape());
        checkShape(viewer, ShapeKind.POLYGON, true);

        viewer.edit(Edit.clearPoints());
        checkShape(viewer, ShapeKind.BOX, false);
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** With the wand in hand, without typing anything. */
    @GameTest
    public void theShapeChangesWithAKey(GameTestHelper helper) {
        helper.setBlock(new BlockPos(1, 1, 1), Blocks.STONE);
        Viewer viewer = Viewer.builder(helper);
        viewer.box(new BlockPos(1, 1, 1), new BlockPos(6, 1, 3));
        viewer.player.setItemInHand(InteractionHand.MAIN_HAND, Wand.create());
        viewer.player.setShiftKeyDown(true);
        helper.assertTrue(
                Wand.create().getOrDefault(DataComponents.LORE, ItemLore.EMPTY).lines().stream()
                        .anyMatch(line -> line.getContents() instanceof TranslatableContents text
                                && text.getKey().equals("cromlech.wand.sneak_swap")),
                "The wand does not tell about it");

        viewer.forgetPackets();
        swap(viewer);
        helper.assertTrue(viewer.told().equals(List.of("cromlech.refusal.polygon.too_few")), "Told " + viewer.told());
        checkShape(viewer, ShapeKind.BOX, false);

        addPoint(viewer, 3, 1, 6);
        viewer.forgetPackets();
        swap(viewer);
        helper.assertTrue(viewer.told().equals(List.of("cromlech.shape.polygon")), "Told " + viewer.told());
        checkShape(viewer, ShapeKind.POLYGON, true);
        helper.assertFalse(selection(viewer).cells().contains(cell(helper, 6, 1, 1)), "No diagonal");
        viewer.forgetPackets();
        swap(viewer);
        helper.assertTrue(viewer.told().equals(List.of("cromlech.shape.box")), "Told " + viewer.told());
        helper.assertTrue(Wand.isHeldBy(viewer.player), "The wand changed hand");
        helper.assertTrue(viewer.workshop().mode(viewer.player.getUUID()) == PreviewMode.BEFORE, "It looks at after");
        checkShape(viewer, ShapeKind.BOX, true);
        checkColumns(viewer, 6 * 6);
        // The same points, but not the same blocks
        viewer.withProject(project -> helper.assertFalse(project.isWhere(project.withChosenShape(Optional.empty())),
                "The same as an outline"));
        // What the player said stays, whatever they add
        addPoint(viewer, 0, 1, 3);
        checkShape(viewer, ShapeKind.BOX, true);

        viewer.workshop().hide(viewer.player);
        helper.assertTrue(Previews.countDrawn(viewer.player) == 0, "Not hidden");
        viewer.forgetPackets();
        swap(viewer);
        helper.assertTrue(Previews.countDrawn(viewer.player) > 0, "The new shape is not drawn");
        helper.assertTrue(viewer.told().equals(List.of("cromlech.shape.straight")), "Told " + viewer.told());
        // As the points tell: they decide again
        checkShape(viewer, ShapeKind.STRAIGHT, false);

        // A new selection starts without what was said for the last one
        swap(viewer);
        checkShape(viewer, ShapeKind.POLYGON, true);
        viewer.edit(Edit.clearPoints());
        checkShape(viewer, ShapeKind.BOX, false);

        // After, sneaking is only flying down
        addPoint(viewer, 1, 1, 1);
        addPoint(viewer, 6, 1, 3);
        addPoint(viewer, 3, 1, 6);
        viewer.can(() -> {
            viewer.workshop().look(viewer.player, PreviewMode.AFTER);
            return null;
        });
        swap(viewer);
        helper.assertTrue(viewer.workshop().mode(viewer.player.getUUID()) == PreviewMode.BEFORE, "Still after");
        checkShape(viewer, ShapeKind.STRAIGHT, false);
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** In old files, the shape was a box even when nobody had chosen it. */
    @GameTest
    public void anOldProjectLetsItsPointsTell(GameTestHelper helper) {
        Viewer viewer = Viewer.builder(helper);
        viewer.box(new BlockPos(1, 1, 1), new BlockPos(6, 1, 1));
        Project project = viewer.edit(Edit.addPoint(place(helper, 1, 1, 6), helper.getLevel().dimension()));
        JsonObject saved = Project.CODEC.encodeStart(JsonOps.INSTANCE, project).getOrThrow().getAsJsonObject();
        saved.addProperty("shape", "box");
        Project read = Project.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
        helper.assertTrue(read.equals(project), "Read: " + read);
        helper.assertTrue(read.kind() == ShapeKind.STRAIGHT, "Still a box");
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void unreasonableProjectsAreRefused(GameTestHelper helper) {
        helper.setBlock(new BlockPos(1, 1, 1), Blocks.STONE);
        Viewer viewer = Viewer.builder(helper);
        viewer.box(new BlockPos(1, 1, 1), new BlockPos(3, 1, 3));
        viewer.cannot("point_exists",
                () -> viewer.workshop().addPoint(viewer.player, helper.absolutePos(new BlockPos(1, 1, 1))));
        int bottom = cell(helper, 0, 1, 0).y();
        Project project = viewer.can(() -> viewer.workshop().current(viewer.actor()));

        viewer.edit(Edit.move(new BlockPos(0, 5000, 0), false));
        viewer.cannot("out_of_world", () -> viewer.workshop().plan(viewer.workshop().current(viewer.actor())));
        viewer.edit(Edit.resetMotion());
        viewer.edit(Edit.move(new BlockPos(100_000, 0, 0), false));
        viewer.cannot("not_loaded", () -> viewer.workshop().plan(viewer.workshop().current(viewer.actor())));
        helper.assertTrue(Previews.countDrawn(viewer.player) > 0, "The points must stay drawn");
        viewer.edit(Edit.resetMotion());

        viewer.cannot("too_large", () -> viewer.workshop().plan(
                project.withHeight(Optional.of(new Height(bottom, bottom + Limits.current().largestSelection())))));
        viewer.cannot("too_large", () -> viewer.workshop().plan(project.withPoints(
                List.of(new BlockPos(-30_000_000, 60, -30_000_000), new BlockPos(30_000_000, 60, 30_000_000)))));
        viewer.cannot("too_few_points", () -> viewer.workshop().plan(project.withPoints(List.of())));
        viewer.cannot("other_dimension", () -> Edit.addPoint(BlockPos.ZERO, Level.NETHER).apply(project));
        viewer.cannot("no_such_point", () -> Edit.removePoint(2).apply(project));
        viewer.cannot("no_point_left", () -> Edit.removeLastPoint().apply(project.withPoints(List.of())));
        viewer.cannot("bad_name", () -> viewer.workshop().create(viewer.actor(), "../../x", Level.OVERWORLD));
        viewer.cannot("name_taken", () -> viewer.workshop().create(viewer.actor(), project.name(), Level.OVERWORLD));
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** Reading a far place would load it, and stop the server meanwhile. */
    @GameTest
    public void aFarBlockChosenAloneIsNotRead(GameTestHelper helper) {
        helper.setBlock(new BlockPos(1, 1, 1), Blocks.STONE);
        Viewer viewer = Viewer.builder(helper);
        viewer.box(new BlockPos(1, 1, 1), new BlockPos(2, 1, 2));
        Project project = viewer.can(() -> viewer.workshop().current(viewer.actor()));
        BlockPos far = helper.absolutePos(new BlockPos(1, 1, 1)).south(7000);
        Project chosen = project.withExceptions(List.of(far), List.of());
        viewer.cannot("not_loaded", () -> viewer.workshop().plan(chosen));
        // It would arrive here, and the rest in a place which is loaded too
        helper.getLevel().getChunk(helper.absolutePos(new BlockPos(1, 1, 1)).north(7000));
        Motion here = Motion.NONE.moved(new Cell(0, 0, -7000));
        viewer.cannot("not_loaded", () -> viewer.workshop().plan(chosen.withMotion(here, false)));
        helper.assertTrue(helper.getLevel().getChunkSource().getChunkNow(far.getX() >> 4, far.getZ() >> 4) == null,
                "It was loaded");
        Viewer.leave(viewer);
        helper.succeed();
    }

    /** A defect of the mod must neither stop the server nor keep a player out of it. */
    @GameTest
    public void aDefectIsOnlyARefusal(GameTestHelper helper) {
        helper.setBlock(new BlockPos(1, 1, 1), Blocks.STONE);
        Viewer viewer = Viewer.builder(helper);
        viewer.box(new BlockPos(1, 1, 1), new BlockPos(2, 1, 2));
        Project project = viewer.can(() -> viewer.workshop().current(viewer.actor()));
        viewer.cannot("defect", () -> viewer.workshop().plan(project.withMotion(null, false)));
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void farProjectIsDrawnOnceLoaded(GameTestHelper helper) {
        // It arrives at the edge of a chunk: the next one is needed too
        BlockPos start = helper.absolutePos(BlockPos.ZERO).east(5000);
        BlockPos stone = new BlockPos(15 - (start.getX() & 15), 30, 5 - (start.getZ() & 15));
        helper.setBlock(stone, Blocks.STONE);
        Viewer viewer = Viewer.builder(helper);
        viewer.box(stone, stone.above());
        viewer.edit(Edit.move(new BlockPos(5000, 0, 0), false));
        int points = Previews.countDrawn(viewer.player);
        BlockPos arrival = helper.absolutePos(stone).east(5000);
        helper.getLevel().getChunk(arrival);
        viewer.workshop().tick();
        helper.assertTrue(Previews.countDrawn(viewer.player) == points, "Drawn without the next chunk");
        helper.getLevel().getChunk(arrival.east());
        viewer.workshop().tick();
        helper.assertTrue(Previews.countDrawn(viewer.player) > points, "The outlines are not drawn");
        helper.setBlock(stone, Blocks.AIR);
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void firstPointTellsTheWorld(GameTestHelper helper) {
        Viewer viewer = Viewer.builder(helper);
        viewer.can(() -> viewer.workshop().create(viewer.actor(), null, Level.NETHER));
        BlockPos here = helper.absolutePos(new BlockPos(1, 1, 1));
        Project project = viewer.can(() -> viewer.workshop().addPoint(viewer.player, here));
        helper.assertTrue(project.dimension().equals(helper.getLevel().dimension()), "Still in another world");
        helper.assertTrue(Previews.countDrawn(viewer.player) > 0, "The point is not drawn");
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void projectOfAnotherWorldIsNotDrawnHere(GameTestHelper helper) {
        Viewer viewer = Viewer.builder(helper);
        viewer.can(() -> viewer.workshop().create(viewer.actor(), null, Level.NETHER));
        viewer.edit(Edit.addPoint(helper.absolutePos(new BlockPos(1, 1, 1)), Level.NETHER));
        helper.assertTrue(Previews.countDrawn(viewer.player) == 0, "Drawn in the wrong world");
        viewer.cannot("other_dimension", () -> {
            viewer.workshop().look(viewer.player, PreviewMode.AFTER);
            return null;
        });
        viewer.cannot("other_dimension",
                () -> viewer.workshop().addPoint(viewer.player, helper.absolutePos(new BlockPos(2, 1, 1))));
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void projectsAreForTheirOwnerAndGuests(GameTestHelper helper) {
        helper.setBlock(new BlockPos(1, 1, 1), Blocks.STONE);
        Viewer owner = Viewer.builder(helper);
        Viewer guest = Viewer.visitor(helper, GameType.SPECTATOR);
        String name = owner.box(new BlockPos(1, 1, 1), new BlockPos(2, 1, 1)).name();
        owner.edit(Edit.move(new BlockPos(0, 0, 3), false));

        guest.cannot("no_such_project", () -> guest.workshop().open(guest.actor(), name));
        guest.cannot("no_such_project", () -> guest.workshop().edit(guest.actor(), name, Edit.clearPoints()));
        guest.cannot("not_allowed", () -> guest.workshop().create(guest.actor(), null, Level.OVERWORLD));
        helper.assertTrue(guest.workshop().visibleTo(guest.actor()).isEmpty(), "A stranger sees the project");

        owner.edit(Edit.invite(guest.player.nameAndId()));
        guest.can(() -> guest.workshop().open(guest.actor(), name));
        guest.can(() -> {
            guest.workshop().look(guest.player, PreviewMode.AFTER);
            return null;
        });
        helper.assertTrue(guest.sees(new BlockPos(1, 1, 4)).is(Blocks.STONE), "The guest does not see after");
        guest.cannot("not_yours", () -> guest.workshop().edit(guest.actor(), name, Edit.clearPoints()));
        guest.op();
        guest.cannot("not_yours", () -> guest.workshop().edit(guest.actor(), name, Edit.clearPoints()));
        guest.deop();
        // The guest sees each step of the owner
        owner.edit(Edit.move(new BlockPos(0, 1, 0), false));
        helper.assertTrue(guest.sees(new BlockPos(1, 2, 4)).is(Blocks.STONE), "The guest sees an old step");

        owner.edit(Edit.uninvite(guest.player.getPlainTextName()));
        helper.assertTrue(guest.sees(new BlockPos(1, 2, 4)).isAir(), "Still seen by somebody not invited any more");
        helper.assertTrue(Previews.countDrawn(guest.player) == 0, "Outline still seen");
        Viewer.leave(owner, guest);
        helper.succeed();
    }

    @GameTest
    public void projectSurvivesTheSave(GameTestHelper helper) {
        Project project = new Project("full", UUID.randomUUID(), "Owner",
                List.of(new NameAndId(UUID.randomUUID(), "Guest")), Level.NETHER, Optional.of(ShapeKind.POLYGON),
                List.of(new BlockPos(1, 2, 3), new BlockPos(-4, 5, 6), new BlockPos(7, -8, 9)),
                Optional.of(new Height(-3, 12)), List.of("#minecraft:leaves", "minecraft:dirt"),
                List.of(new BlockPos(10, 11, 12)), List.of(new BlockPos(13, 14, 15)),
                new Motion(3, true, new Cell(16, -17, 18)), true, true,
                Map.of("minecraft:stone", new Runs(List.of(19, 20, -21, 22))));
        JsonElement saved = Project.CODEC.encodeStart(JsonOps.INSTANCE, project).getOrThrow();
        helper.assertTrue(Project.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().equals(project),
                "Not the same once read: " + saved);
        PlayerSettings settings = new PlayerSettings(Optional.of("full"), false, new OutlineStyle(false, DyeColor.PINK),
                new OutlineStyle(true, DyeColor.BLACK));
        JsonElement savedSettings = PlayerSettings.CODEC.encodeStart(JsonOps.INSTANCE, settings).getOrThrow();
        helper.assertTrue(PlayerSettings.CODEC.parse(JsonOps.INSTANCE, savedSettings).getOrThrow().equals(settings),
                "Settings not the same once read: " + savedSettings);
        helper.succeed();
    }

    private static void attack(Viewer viewer, BlockPos relative) {
        WandGameTest.attack(viewer, relative);
        viewer.player.connection.handlePunch(ServerboundPunchPacket.INSTANCE);
    }

    private static int points(Viewer viewer) {
        return viewer.can(() -> viewer.workshop().current(viewer.actor())).points().size();
    }

    @GameTest(maxTicks = 100)
    public void wandChoosesBlocks(GameTestHelper helper) {
        BlockPos one = new BlockPos(3, 3, 3);
        BlockPos two = new BlockPos(5, 3, 5);
        BlockPos three = new BlockPos(5, 3, 3);
        for (BlockPos pos : List.of(one, two, three))
            helper.setBlock(pos, Blocks.STONE);
        Viewer viewer = Viewer.builder(helper);
        viewer.player.setItemInHand(InteractionHand.MAIN_HAND, Wand.create());
        helper.startSequence().thenExecute(() -> {
            PreviewGameTest.use(viewer, one);
            // The button is held
            PreviewGameTest.use(viewer, two);
            helper.assertTrue(points(viewer) == 1, "A held button is one click");
        }).thenIdle(6).thenExecute(() -> {
            PreviewGameTest.use(viewer, two);
            helper.assertTrue(points(viewer) == 2, "No second point");
        }).thenIdle(6).thenExecute(() -> {
            viewer.player.setShiftKeyDown(true);
            PreviewGameTest.use(viewer, two);
        }).thenIdle(6).thenExecute(() -> {
            PreviewGameTest.use(viewer, three);
            viewer.withProject(project -> helper.assertTrue(
                    project.points().equals(List.of(helper.absolutePos(one), helper.absolutePos(three))),
                    "Point not moved: " + project.points()));
        }).thenIdle(6).thenExecute(() -> {
            attack(viewer, one);
            viewer.withProject(project -> helper.assertTrue(project.removed().equals(List.of(helper.absolutePos(one))),
                    "Block not left out"));
        }).thenIdle(6).thenExecute(() -> {
            viewer.player.setShiftKeyDown(false);
            attack(viewer, one);
            helper.assertTrue(points(viewer) == 1, "Point not removed");
            helper.assertBlockPresent(Blocks.STONE, one);
        }).thenIdle(6).thenExecute(() -> {
            viewer.deop();
            PreviewGameTest.use(viewer, two);
            helper.assertTrue(points(viewer) == 1, "The wand adds without the right to use it");
            attack(viewer, one);
            helper.assertTrue(points(viewer) == 1, "The wand removes without the right to use it");
            helper.assertBlockPresent(Blocks.STONE, one);
            Viewer.leave(viewer);
        }).thenSucceed();
    }

    @GameTest
    public void swapKeyGoesFromBeforeToAfter(GameTestHelper helper) {
        BlockPos stone = new BlockPos(1, 1, 1);
        helper.setBlock(stone, Blocks.STONE);
        Viewer viewer = Viewer.builder(helper);
        viewer.box(stone, stone.above());
        viewer.edit(Edit.move(new BlockPos(2, 0, 0), false));
        viewer.player.setItemInHand(InteractionHand.MAIN_HAND, Wand.create());

        swap(viewer);
        helper.assertTrue(viewer.sees(stone).isAir(), "Not after");
        helper.assertTrue(Wand.isHeldBy(viewer.player), "The wand changed hand");
        swap(viewer);
        helper.assertTrue(viewer.sees(stone).is(Blocks.STONE), "Not before");

        viewer.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BREEZE_ROD));
        swap(viewer);
        helper.assertTrue(viewer.sees(stone).is(Blocks.STONE), "Any rod is a wand");
        helper.assertTrue(viewer.player.getOffhandItem().is(Items.BREEZE_ROD), "The key does nothing any more");
        Viewer.leave(viewer);
        helper.succeed();
    }

    private static void swap(Viewer viewer) {
        viewer.player.connection.handlePlayerAction(new ServerboundPlayerActionPacket(
                ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ZERO, Direction.DOWN));
    }
}
