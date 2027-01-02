/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.gametest;

import io.github.quentingimenez.cromlech.Cromlech;
import io.github.quentingimenez.cromlech.apply.Entry;
import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.Motion;
import io.github.quentingimenez.cromlech.operation.Actor;
import io.github.quentingimenez.cromlech.operation.Edit;
import io.github.quentingimenez.cromlech.operation.Refusal;
import io.github.quentingimenez.cromlech.operation.Workshop;
import io.github.quentingimenez.cromlech.preview.Previews;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.project.ShapeKind;
import io.github.quentingimenez.cromlech.world.Content;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

/** The owner moves a house and sees it moved. The guest, who is only there with two games, sees nothing of it. */
final class PreviewScenario {
    private static final BlockPos CHEST = new BlockPos(2, -60, 5);
    private static final BlockPos BY = new BlockPos(1, 0, -4);
    /** Outside, in front of the house. */
    private static final String PLACE = " 10.5 -60 20.5 158 -5";

    /** In ticks. The game repeats a click on a block while the button is held. */
    private static final int LONG_CLICK = 13;

    private final GameClient owner;
    private final @Nullable GameClient guest;
    private final List<String> failed = new ArrayList<>();

    PreviewScenario(GameClient owner, @Nullable GameClient guest) {
        this.owner = owner;
        this.guest = guest;
    }

    private void check(String when, GameClient who, BlockPos pos, String wanted) {
        String seen = who.sees(pos);
        if (!seen.contains(wanted))
            failed.add("%s: %s sees %s at %s and not %s".formatted(when, who == owner ? "owner" : "guest", seen,
                    pos.toShortString(), wanted));
    }

    private void checkAfter(String when) {
        check(when, owner, CHEST, "air");
        check(when, owner, CHEST.offset(BY), "chest");
        if (guest != null) {
            check(when, guest, CHEST, "chest");
            check(when, guest, new BlockPos(1, -60, -4), "air");
        }
    }

    private void checkBefore(String when) {
        check(when, owner, CHEST, "chest");
        check(when, owner, new BlockPos(1, -60, -4), "air");
    }

    private void pictures(String name) {
        owner.waitTicks(20);
        owner.savePicture(name);
        if (guest != null)
            guest.savePicture(name);
    }

    private Map<String, String> world() {
        return owner.askServer(server -> {
            Map<String, String> all = new TreeMap<>();
            for (BlockPos pos : BlockPos.betweenClosed(-3, -64, -8, 20, -50, 10)) {
                BlockEntity holder = server.overworld().getBlockEntity(pos);
                all.put(pos.toShortString(), server.overworld().getBlockState(pos)
                        + (holder == null ? "" : holder.saveWithFullMetadata(server.registryAccess()).toString()));
            }
            return all;
        });
    }

    /** Stands on a corner of the roof, looks at it and clicks. */
    private void choose(int x, int z) {
        owner.command("tp %s %s -55 %s 0 90".formatted(owner.name(), x + 0.5, z + 0.5));
        owner.waitTicks(20);
        owner.use();
        owner.waitTicks(10);
    }

    private Project project() {
        return owner.askServer(server -> Workshop.of(server).store().all().iterator().next());
    }

    private void checkSame(String when, Object seen, Object wanted) {
        if (!seen.equals(wanted))
            failed.add(when + ": " + seen + " and not " + wanted);
    }

    /** The key goes through the shapes, back to what the points tell. */
    private void changeTheShape() {
        checkSame("shape of three points", this.project().kind(), ShapeKind.STRAIGHT);
        owner.sneak(true);
        owner.waitTicks(5);
        for (ShapeKind kind : List.of(ShapeKind.POLYGON, ShapeKind.BOX, ShapeKind.STRAIGHT)) {
            owner.swapHands();
            owner.waitTicks(5);
            checkSame("shape after the key", this.project().kind(), kind);
        }
        owner.sneak(false);
        owner.waitTicks(5);
        checkSame("wands after the key", owner.countWands(), 1);
    }

    /** Clicks and wheel with nothing in front of the player, who looks north. */
    private void playInTheAir() {
        List<BlockPos> points = this.project().points();
        owner.attack(LONG_CLICK);
        owner.waitTicks(10);
        checkSame("left click in the air", this.project().points(), points.subList(0, 2));
        owner.type("cromlech point 6 -60 7");

        owner.use();
        owner.waitTicks(10);
        checkSame("wands while carrying", owner.countWands(), 9);
        this.turnWheel(true, 2);
        checkSame("frame pushed", this.project().points(), points.stream().map(pos -> pos.north(2)).toList());
        this.pictures("1_pushed");
        this.turnWheel(false, 1);
        checkSame("frame pulled", this.project().points(), points.stream().map(BlockPos::north).toList());
        owner.attack(LONG_CLICK);
        owner.waitTicks(10);
        checkSame("frame put back", this.project().points(), points);
        checkSame("wands after", owner.countWands(), 1);
        this.openTheInventory();
    }

    /** In creative mode, the game says what the hotbar holds: here wands, on real items. */
    private void openTheInventory() {
        owner.command("item replace entity " + owner.name() + " hotbar.4 with diamond 5");
        owner.waitTicks(10);
        List<String> before = this.hotbar();
        owner.use();
        owner.waitTicks(10);
        owner.toggleInventory();
        owner.waitTicks(10);
        this.pictures("1_inventory");
        checkSame("hotbar in the inventory", this.hotbar(), before);
        // The game of Mojang tells what it holds at once, and has the real items already. Horizon waits for a click
        if (owner.countWands() > 1) {
            // The fifth slot of the hotbar
            owner.clickFromMiddle(0, 52);
            owner.waitTicks(10);
            checkSame("hotbar after a click on a wand which is not there", this.hotbar(), before);
        }
        checkSame("wands in the inventory", owner.countWands(), 1);
        owner.toggleInventory();
        owner.waitTicks(10);
        checkSame("hotbar after the inventory", this.hotbar(), before);
        owner.command("item replace entity " + owner.name() + " hotbar.4 with air");
        owner.waitTicks(10);
    }

    private List<String> hotbar() {
        return owner.askServer(server -> IntStream.range(0, Inventory.getSelectionSize())
                .mapToObj(slot -> owner.player(server).getInventory().getItem(slot).toString()).toList());
    }

    /** The light around a corner of the roof, a block of its edge and one of a wall, from two places. */
    private void leaveTheEdgeOut() {
        List<BlockPos> blocks = List.of(new BlockPos(6, -56, 6), new BlockPos(3, -56, 6), new BlockPos(1, -58, 6));
        this.choose(blocks, false);
        owner.command("setblock 10 -54 12 barrier");
        owner.command("tp " + owner.name() + " 10.5 -53 12.5 140 25");
        this.pictures("1_edge_above");
        owner.command("setblock 10 -54 12 air");
        owner.command("tp " + owner.name() + " 8.5 -60 13.5 155 -15");
        this.pictures("1_edge_below");
        this.choose(blocks, true);
        this.goBack();
    }

    private void choose(List<BlockPos> blocks, boolean isIn) {
        owner.onServer(server -> {
            try {
                for (BlockPos block : blocks)
                    Workshop.of(server).edit(Actor.of(owner.player(server)), this.projectName(server),
                            isIn ? Edit.forgetBlock(block) : Edit.chooseBlock(block, false));
            } catch (Refusal refusal) {
                throw new AssertionError(refusal);
            }
        });
    }

    private String projectName(MinecraftServer server) {
        return Workshop.of(server).store().all().iterator().next().name();
    }

    private void turnWheel(boolean isUp, int steps) {
        for (int i = 0; i < steps; i++) {
            owner.turnWheel(isUp);
            owner.waitTicks(10);
        }
    }

    /** The house is right in front of the player: the click is on it. */
    private void pushTheHouse() {
        Motion before = this.project().motion();
        List<BlockPos> points = this.project().points();
        owner.command("tp " + owner.name() + " 5.5 -60 7.5 180 0");
        owner.waitTicks(20);
        owner.use();
        owner.waitTicks(10);
        this.turnWheel(true, 1);
        check("house pushed", owner, CHEST.offset(BY).north(), "chest");
        this.pictures("3_pushed");
        this.turnWheel(false, 1);
        owner.use();
        owner.waitTicks(10);
        checkSame("house put", this.project().motion(), before);
        checkSame("wands after the house", owner.countWands(), 1);
        checkSame("points after the house", this.project().points(), points);
        this.goBack();
    }

    /** A block of the roof, left out by hand, then taken again. */
    private void leaveABlockOut() {
        for (int out = 1; out >= 0; out--) {
            owner.command("tp " + owner.name() + " 3.5 -55 3.5 0 90");
            owner.waitTicks(20);
            owner.sneak(true);
            owner.waitTicks(5);
            owner.attack(LONG_CLICK);
            owner.waitTicks(5);
            owner.sneak(false);
            owner.waitTicks(5);
            checkSame("blocks left out", this.project().removed().size(), out);
            if (out == 1) {
                owner.command("tp " + owner.name() + " 3.5 -51 11.5 180 35");
                owner.command("setblock 3 -52 11 barrier");
                this.pictures("1_left_out");
                owner.command("setblock 3 -52 11 air");
            }
        }
        this.goBack();
    }

    private static String undoLabel(MinecraftServer server) {
        Entry entry = Workshop.of(server).works().history().all().iterator().next();
        String when = LocalDateTime.ofInstant(Instant.ofEpochMilli(entry.time()), ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
        return "Undo " + entry.before().name() + ", " + when;
    }

    /** This time for real: everybody sees it, then it comes back. */
    void applyAndUndo() {
        Map<String, String> before = this.world();
        BlockPos moved = CHEST.north(3);
        owner.type("cromlech after");
        owner.type("cromlech report");
        this.pictures("8_report");
        checkSame("a window", owner.hasWindow(), true);
        owner.press(0, "Apply");
        this.pictures("8_applied");
        check("applied", owner, moved, "chest");
        check("applied", owner, CHEST, "air");
        if (guest != null)
            check("applied", guest, moved, "chest");
        String holds = this.world().get(moved.toShortString());
        if (!holds.contains("diamond"))
            failed.add("The chest arrived without its items: " + holds);
        checkSame("a window after the click", owner.hasWindow(), false);
        owner.type("cromlech history");
        this.pictures("8_history");
        owner.press(0, owner.askServer(PreviewScenario::undoLabel));
        this.pictures("8_undone");
        checkBefore("undone");
        checkSame("the world undone", this.world(), before);
        if (!failed.isEmpty())
            throw new AssertionError(String.join("\n", failed));
        Cromlech.LOGGER.info("Preview: every check passed after apply and undo");
    }

    /** Turned, in a mirror, over a ditch: its ground goes with it, and the land closes behind. */
    void turnAndMend() {
        for (String command : List.of("setblock 2 -55 3 chest[facing=south,type=left]",
                "setblock 1 -55 3 chest[facing=south,type=right]", "setblock 5 -55 5 oak_stairs[facing=north]",
                "setblock 5 -55 4 oak_stairs[facing=east,shape=inner_right]", "fill 11 -62 -2 20 -61 2 air"))
            owner.command(command);
        Map<String, String> before = this.world();
        for (String command : List.of("reset", "height -61 -55", "move 13 0 0", "rotate 90", "mirror east_west",
                "ground heal", "after"))
            owner.type("cromlech " + command);
        owner.command("tp " + owner.name() + " 9.5 -50 14.5 180 35");
        owner.command("setblock 9 -51 14 barrier");
        this.pictures("9_turned");
        Motion motion = this.project().motion();
        // In half blocks: from 0 to 6, and from 0 to 7
        Cell pivot = new Cell(6, 0, 7);
        for (int step = 0; step < 2; step++) {
            String when = step == 0 ? "turned" : "turned for real";
            for (int x = 1; x <= 2; x++)
                check(when, owner, Content.pos(motion.apply(new Cell(x, -55, 3), pivot)), "chest");
            check(when, owner, Content.pos(motion.apply(new Cell(2, -60, 5), pivot)), "chest");
            check(when, owner, new BlockPos(3, -61, 3), "grass_block");
            check(when, owner, new BlockPos(16, -61, 1), "grass_block");
            check(when, owner, new BlockPos(16, -62, 1), "dirt");
            if (step == 0) {
                owner.type("cromlech report");
                owner.waitTicks(10);
                owner.press(0, "Apply");
                owner.waitTicks(20);
                owner.type("cromlech hide");
                this.pictures("9_applied");
            }
        }
        owner.type("cromlech undo");
        owner.waitTicks(20);
        owner.command("setblock 9 -51 14 air");
        checkSame("the world undone after a turn", this.world(), before);
        if (!failed.isEmpty())
            throw new AssertionError(String.join("\n", failed));
        this.goBack();
        Cromlech.LOGGER.info("Preview: every check passed after a turn");
    }

    /** The last thing before the player leaves: it is shown. */
    void prepareToLeave() {
        owner.type("cromlech before");
        owner.waitTicks(20);
    }

    /** The player is there again, and did nothing yet. */
    void comeBack() {
        owner.waitTicks(60);
        this.pictures("7_came_back");
        int drawn = owner.askServer(server -> Previews.countDrawn(owner.player(server)));
        if (drawn == 0)
            throw new AssertionError("Nothing is drawn after coming back");
        Cromlech.LOGGER.info("Preview: every check passed after coming back");
    }

    private void goBack() {
        owner.command("tp " + owner.name() + PLACE);
        if (guest != null)
            owner.command("tp " + guest.name() + " 15.5 -60 13.5 130 0");
        owner.waitTicks(60);
    }

    void play() {
        // The chat would hide the pictures
        for (String command : List.of("gamerule send_command_feedback false", "gamerule advance_time false",
                "gamerule spawn_mobs false", "time set 6000",
                // Grass under a block turns into dirt
                "gamerule random_tick_speed 0", "fill 0 -60 0 6 -56 6 oak_planks hollow",
                "fill 0 -60 0 0 -57 0 oak_log", "setblock 3 -60 6 oak_door[half=lower,facing=south]",
                "setblock 3 -59 6 oak_door[half=upper,facing=south]", "setblock 6 -58 3 glass",
                "setblock 2 -60 5 chest[facing=north]{Items:[{Slot:0b,id:\"diamond\",count:3}]}",
                "setblock 1 -58 7 oak_wall_sign[facing=south]{front_text:{messages:[\"House\",\"\",\"\",\"\"]}}",
                "setblock 4 -57 5 lantern", "gamemode creative @a"))
            owner.command(command);
        this.goBack();
        Map<String, String> before = this.world();

        owner.type("cromlech wand");
        this.choose(0, 0);
        this.choose(6, 6);
        owner.type("cromlech point 6 -60 7");
        this.goBack();
        int points = owner.askServer(server -> Workshop.of(server).store().all().iterator().next().points().size());
        if (points != 3)
            failed.add(points + " points and not 3: the wand does not work");
        this.changeTheShape();
        this.pictures("1_selection");
        this.playInTheAir();
        this.leaveABlockOut();
        this.leaveTheEdgeOut();
        owner.type("cromlech move 1 0 -4");
        this.pictures("2_before");
        checkBefore("moved");

        owner.swapHands();
        this.pictures("3_after");
        checkAfter("F key");
        this.pushTheHouse();
        checkAfter("house put");

        // Real changes, alone then many at once
        owner.command("setblock 2 -60 5 chest[facing=east]");
        owner.command("fill 1 -60 1 1 -60 5 stone");
        owner.waitTicks(20);
        checkAfter("blocks changed");
        owner.command("fill 1 -60 1 1 -60 5 oak_planks");
        owner.command("setblock 2 -60 5 chest[facing=north]{Items:[{Slot:0b,id:\"diamond\",count:3}]}");

        // The game forgets the place, and is told about it again
        owner.command("tp " + owner.name() + " 2000 -40 2000");
        owner.waitTicks(80);
        this.goBack();
        owner.waitTicks(40);
        checkAfter("came back");

        owner.type("cromlech changes");
        this.pictures("4_changes");
        check("changes", owner, CHEST, "stained_glass");
        owner.type("cromlech outline before off");
        owner.type("cromlech outline after magenta");
        owner.type("cromlech after");
        this.pictures("5_other_outline");

        owner.swapHands();
        owner.waitTicks(20);
        checkBefore("F key again");
        // The lines of both outlines are at the same places
        owner.type("cromlech outline before red");
        owner.type("cromlech outline after lime");
        owner.type("cromlech reset");
        owner.type("cromlech move north 3");
        this.pictures("6_same_lines");
        owner.type("cromlech hide");
        this.pictures("6_hidden");
        checkBefore("hidden");
        Map<String, String> now = this.world();
        now.forEach((pos, block) -> {
            if (!block.equals(before.get(pos)))
                failed.add("The world changed at " + pos + ": " + before.get(pos) + " is now " + block);
        });
        if (!failed.isEmpty())
            throw new AssertionError(String.join("\n", failed));
        Cromlech.LOGGER.info("Preview: every check passed");
    }
}
