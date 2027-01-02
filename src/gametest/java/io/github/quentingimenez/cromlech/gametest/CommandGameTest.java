/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.gametest;

import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.Motion;
import io.github.quentingimenez.cromlech.project.Height;
import io.github.quentingimenez.cromlech.project.OutlineStyle;
import io.github.quentingimenez.cromlech.project.PlayerSettings;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.project.ShapeKind;
import io.github.quentingimenez.cromlech.tool.Wand;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

public class CommandGameTest {
    private static void types(Viewer viewer, String command, String answer) {
        List<String> told = viewer.types("cromlech " + command);
        viewer.helper.assertTrue(told.equals(List.of("cromlech." + answer)), command + " answers " + told);
        // A result is only worth reading at once: a refusal explains what to do
        viewer.helper.assertTrue(viewer.chat().isEmpty() != answer.startsWith("refusal."),
                command + " leaves in the chat " + viewer.chat());
    }

    private static void opens(Viewer viewer, String command, String... lines) {
        List<String> told = viewer.types("cromlech " + command);
        viewer.helper.assertTrue(told.isEmpty(), command + " tells " + told);
        List<String> wanted = Stream.of(lines).map(line -> "cromlech." + line).toList();
        viewer.helper.assertTrue(viewer.reads().equals(wanted), command + " shows " + viewer.reads());
    }

    private static Project project(Viewer viewer) {
        return viewer.can(() -> viewer.workshop().current(viewer.actor()));
    }

    private static String at(GameTestHelper helper, int x, int y, int z) {
        BlockPos pos = helper.absolutePos(new BlockPos(x, y, z));
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    @GameTest
    public void everythingCanBeTyped(GameTestHelper helper) {
        BlockPos stone = new BlockPos(1, 1, 1);
        helper.setBlock(stone, Blocks.STONE);
        Viewer viewer = Viewer.builder(helper);
        types(viewer, "after", "refusal.no_project");
        types(viewer, "wand", "wand.given");
        helper.assertTrue(viewer.player.getInventory().contains(Wand::isWand), "No wand");
        String name = "typed-" + Math.abs(viewer.player.getUUID().hashCode());
        types(viewer, "new " + name, "project.created");
        helper.assertTrue(project(viewer).name().equals(name), "Another project is open");

        types(viewer, "point " + at(helper, 1, 1, 1), "point.added");
        types(viewer, "point " + at(helper, 2, 1, 1), "point.added");
        types(viewer, "point", "point.added.straight");
        helper.assertTrue(project(viewer).points().getLast().equals(viewer.player.blockPosition()),
                "Not the point of the player");
        types(viewer, "point remove", "point.left");
        types(viewer, "polygon", "shape.polygon");
        helper.assertTrue(project(viewer).kind() == ShapeKind.POLYGON, "Not a polygon");
        types(viewer, "point", "point.added.polygon");
        types(viewer, "point remove", "point.left");
        types(viewer, "straight", "shape.straight");
        helper.assertTrue(project(viewer).kind() == ShapeKind.STRAIGHT, "The sides are not straight");
        types(viewer, "box", "shape.box");
        helper.assertTrue(project(viewer).kind() == ShapeKind.BOX, "Not a box");
        types(viewer, "point", "point.added.box");
        types(viewer, "auto", "shape.auto");
        helper.assertTrue(project(viewer).chosenShape().isEmpty(), "Still what was typed");
        types(viewer, "point remove", "point.left");
        types(viewer, "height 7 -2", "height.set");
        helper.assertTrue(project(viewer).height().equals(Optional.of(new Height(-2, 7))), "Wrong height");
        types(viewer, "height auto", "height.auto");
        types(viewer, "ignore #minecraft:leaves", "ignored");
        types(viewer, "ignore nothing_like_that", "refusal.unknown_block");
        types(viewer, "unignore #minecraft:leaves", "not_ignored_any_more");
        types(viewer, "move east 4", "motion.moved");
        types(viewer, "move up", "motion.moved");
        types(viewer, "move 1 -1 3", "motion.moved");
        helper.assertTrue(project(viewer).motion().equals(new Motion(0, false, new Cell(5, 0, 3))),
                "Wrong motion: " + project(viewer).motion());
        helper.assertFalse(project(viewer).isCopy(), "It is a copy");

        types(viewer, "frame up 2", "frame.moved");
        helper.assertTrue(project(viewer).points().getFirst().equals(helper.absolutePos(stone.above(2))),
                "The frame did not move");
        types(viewer, "frame down 2", "frame.moved");

        types(viewer, "after", "look.after");
        helper.assertTrue(viewer.sees(stone).isAir(), "Not after");
        types(viewer, "changes", "look.changes");
        types(viewer, "before", "look.before");
        helper.assertTrue(viewer.sees(stone).is(Blocks.STONE), "Not before");
        types(viewer, "copy north 2", "motion.copied");
        helper.assertTrue(project(viewer).isCopy(), "It is not a copy");
        types(viewer, "rotate 90", "motion.turned");
        types(viewer, "mirror east_west", "motion.mirrored");
        helper.assertTrue(project(viewer).motion().isMirrored(), "Not mirrored");
        types(viewer, "reset", "motion.reset");
        helper.assertTrue(project(viewer).motion().equals(Motion.NONE), "Still moved");
        types(viewer, "ground heal", "ground.heal");
        helper.assertTrue(project(viewer).healsGround(), "The ground is not mended");
        types(viewer, "ground leave", "ground.leave");
        types(viewer, "hide", "look.hidden");

        types(viewer, "report", "refusal.nothing_to_change");
        types(viewer, "move up 2", "motion.moved");
        opens(viewer, "report", "report.title", "report.blocks");
        viewer.clicks("gui.cancel");
        types(viewer, "confirm", "refusal.nothing_to_confirm");
        types(viewer, "cancel", "refusal.nothing_to_cancel");
        types(viewer, "history", "refusal.nothing_to_undo");
        types(viewer, "apply", "work.applied");
        helper.assertBlockPresent(Blocks.STONE, stone.above(2));
        types(viewer, "undo", "work.undone");
        helper.assertBlockPresent(Blocks.STONE, stone);
        types(viewer, "redo", "work.redone");
        opens(viewer, "history", "history.title");
        opens(viewer, "list", "project.count", "project.line");
        types(viewer, "undo", "work.undone");
        types(viewer, "point clear", "point.cleared");
        types(viewer, "delete " + name, "project.deleted");
        helper.assertTrue(viewer.workshop().store().get(name) == null, "Not deleted");
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void outlinesAreKeptForEachPlayer(GameTestHelper helper) {
        Viewer viewer = Viewer.builder(helper);
        types(viewer, "outline before purple", "outline.before.on");
        types(viewer, "outline after off", "outline.after.off");
        PlayerSettings settings = viewer.workshop().store().settings(viewer.player.getUUID());
        helper.assertTrue(settings.before().equals(new OutlineStyle(true, DyeColor.PURPLE)), "Wrong style before");
        helper.assertTrue(settings.after().equals(new OutlineStyle(false, DyeColor.LIME)), "Wrong style after");
        types(viewer, "outline after on", "outline.after.on");
        settings = viewer.workshop().store().settings(viewer.player.getUUID());
        helper.assertTrue(settings.after().equals(new OutlineStyle(true, DyeColor.LIME)), "Color lost while hidden");
        Viewer.leave(viewer);
        helper.succeed();
    }

    @GameTest
    public void strangersHaveNoCommand(GameTestHelper helper) {
        Viewer stranger = Viewer.visitor(helper, GameType.SURVIVAL);
        List<String> told = stranger.types("cromlech wand");
        helper.assertTrue(told.stream().noneMatch(key -> key.startsWith("cromlech")), "Answers " + told);
        helper.assertFalse(stranger.player.getInventory().contains(Wand::isWand), "Got a wand");

        Viewer owner = Viewer.builder(helper);
        types(owner, "new", "project.created");
        stranger.forgetPackets();
        types(owner, "share " + stranger.player.getPlainTextName(), "project.shared");
        helper.assertTrue(stranger.told().equals(List.of("cromlech.project.invited")), "The guest was not told");
        types(stranger, "open " + project(owner).name(), "project.opened");
        helper.assertTrue(stranger.types("cromlech wand").stream().noneMatch(key -> key.startsWith("cromlech")),
                "A guest gets a wand");
        types(owner, "unshare " + stranger.player.getPlainTextName(), "project.unshared");
        Viewer.leave(owner, stranger);
        helper.succeed();
    }
}
