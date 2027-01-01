/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.gui;

import io.github.quentingimenez.cromlech.Cromlech;
import io.github.quentingimenez.cromlech.apply.Checked;
import io.github.quentingimenez.cromlech.apply.Entry;
import io.github.quentingimenez.cromlech.apply.History;
import io.github.quentingimenez.cromlech.apply.Order;
import io.github.quentingimenez.cromlech.apply.Report;
import io.github.quentingimenez.cromlech.apply.Works;
import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.operation.Actor;
import io.github.quentingimenez.cromlech.operation.Refusal;
import io.github.quentingimenez.cromlech.operation.Workshop;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.world.Content;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.CommonButtonData;
import net.minecraft.server.dialog.CommonDialogData;
import net.minecraft.server.dialog.ConfirmationDialog;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.DialogAction;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.dialog.NoticeDialog;
import net.minecraft.server.dialog.action.StaticAction;
import net.minecraft.server.dialog.body.DialogBody;
import net.minecraft.server.dialog.body.PlainMessage;
import net.minecraft.server.level.ServerPlayer;

/**
 * Questions and lists, in windows of the game. In the chat they would stay after they were answered, with buttons
 * which can still be clicked, and a server cannot take them back.
 */
public final class Windows {
    public static final Identifier ACTION = Cromlech.id("choice");
    private static final int TEXT_WIDTH = 300;
    private static final int BUTTON_WIDTH = 120;
    private static final int LONGEST_HISTORY = 10;
    /** Those which took the most away. */
    private static final int MOST_MOVED_ON = 3;
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private Windows() {
    }

    private static MutableComponent text(String key, Object... details) {
        return Component.translatable("cromlech." + key, details);
    }

    // --- Changes of the world

    /** What would change, with a button to do exactly that. */
    public static void showReport(ServerPlayer player, Checked checked) {
        Order order = checked.order();
        List<Component> lines = lines(order.report());
        if (checked.refusal() != null) {
            lines.add(checked.refusal().getReason().copy().withStyle(ChatFormatting.RED));
            notice(player, title(order), lines);
            return;
        }
        if (Actor.of(player).canApply())
            ask(player, title(order), lines, text("work.apply"));
        else
            notice(player, title(order), lines);
    }

    /** Tells what became of an order. */
    public static void showAnswer(ServerPlayer player, Works.Answer answer) {
        Order order = answer.order();
        switch (answer.outcome()) {
            case ASKED -> {
                if (order == null) {
                    askTogether(player, answer.chain());
                    return;
                }
                List<Component> lines = lines(order.report());
                lines.add(text("work.confirm"));
                ask(player, title(order), lines, text("work.yes"));
            }
            // Told as long as it lasts
            case WAITING, STARTED -> {
            }
            case DONE -> player.sendOverlayMessage(done(order));
        }
    }

    public static Component done(Order order) {
        String name = order.before().name();
        return switch (order.kind()) {
            case APPLY -> text("work.applied", name);
            case UNDO -> text("work.undone", name);
            case REDO -> text("work.redone", name);
        };
    }

    private static Component title(Order order) {
        return title(order.before());
    }

    private static Component title(Project project) {
        return text("report.title", project.name());
    }

    /** The one which is asked for is the last one. */
    private static void askTogether(ServerPlayer player, List<Works.Step> chain) {
        History history = Workshop.of(player.level().getServer()).works().history();
        List<Component> lines = new ArrayList<>();
        lines.add(warning(text("work.together", chain.size() - 1)));
        // The last one is always told
        int shown = chain.size() <= LONGEST_HISTORY ? chain.size() : LONGEST_HISTORY - 1;
        chain.stream().limit(shown).map(step -> line(history.get(step.number()), step.kind())).forEach(lines::add);
        Works.Step last = chain.getLast();
        if (shown < chain.size()) {
            lines.add(text("work.together.more", chain.size() - shown - 1));
            lines.add(line(history.get(last.number()), last.kind()));
        }
        ask(player, title(history.get(last.number()).before()), lines, text("work.yes"));
    }

    private static void ask(ServerPlayer player, Component title, List<Component> lines, Component yes) {
        open(player,
                new ConfirmationDialog(window(title, lines),
                        button(yes, Optional.empty(), BUTTON_WIDTH, new Choice(Choice.What.CONFIRM, 0)),
                        button(CommonComponents.GUI_CANCEL, Optional.empty(), BUTTON_WIDTH,
                                new Choice(Choice.What.DECLINE, 0))));
    }

    /** Only what there is: a short report is read. */
    private static List<Component> lines(Report report) {
        List<Component> lines = new ArrayList<>();
        lines.add(text("report.blocks", report.added(), report.removed(), report.replaced()));
        if (report.decorations() > 0)
            lines.add(text("report.decorations", report.decorations()));
        if (report.beds() > 0)
            lines.add(text("report.beds"));
        if (report.portals() > 0)
            lines.add(text("report.portals"));
        if (report.creatures() > 0)
            lines.add(text("report.creatures", report.creatures()));
        if (!report.lost().isEmpty())
            lines.add(warning(text("report.lost", report.lost().size(), first(report.lost()))));
        if (!report.loose().isEmpty())
            lines.add(warning(text("report.loose", report.loose().size(), first(report.loose()))));
        if (!report.changedSince().isEmpty())
            lines.add(
                    warning(text("report.changed_since", report.changedSince().size(), first(report.changedSince()))));
        if (!report.missing().isEmpty())
            lines.add(warning(text("report.missing", report.missing().size(), first(report.missing()))));
        for (Report.MovedOn movedOn : report.movedOn().stream().limit(MOST_MOVED_ON).toList())
            lines.add(warning(text("report.moved_on", movedOn.count(), movedOn.entry().number(),
                    movedOn.entry().before().name(), movedOn.entry().ownerName())));
        if (!report.left().isEmpty())
            lines.add(warning(text("report.left", report.left().size(), first(report.left()))));
        return lines;
    }

    private static String first(List<Cell> cells) {
        return Content.pos(cells.getFirst()).toShortString();
    }

    private static Component warning(MutableComponent line) {
        return line.withStyle(ChatFormatting.GOLD);
    }

    // --- Lists

    /** The last changes, each one a button to undo it or to do it again. */
    public static void showHistory(ServerPlayer player, Works works) throws Refusal {
        Actor actor = Actor.of(player);
        List<ActionButton> buttons = works.history().all().stream()
                .filter(entry -> actor.canManage() || entry.owner().equals(player.getUUID()))
                .sorted(Comparator.comparingInt(Entry::step).reversed()).limit(LONGEST_HISTORY).map(Windows::button)
                .toList();
        if (buttons.isEmpty())
            throw new Refusal("nothing_to_undo");
        open(player, new MultiActionDialog(window(text("history.title"), List.of()), buttons, Optional.of(close()), 1));
    }

    private static Component line(Entry entry, Order.Kind kind) {
        String when = LocalDateTime.ofInstant(Instant.ofEpochMilli(entry.time()), ZoneId.systemDefault()).format(WHEN);
        String name = entry.before().name();
        return kind == Order.Kind.REDO ? text("history.redo", name, when) : text("history.undo", name, when);
    }

    private static ActionButton button(Entry entry) {
        return button(line(entry, entry.back()), Optional.of(text("history.by", entry.ownerName())), TEXT_WIDTH,
                new Choice(entry.isUndone() ? Choice.What.REDO : Choice.What.UNDO, entry.number()));
    }

    public static void showProjects(ServerPlayer player, List<Project> projects) {
        notice(player, text("project.count", projects.size()),
                projects.stream().<Component>map(
                        project -> text("project.line", project.name(), project.ownerName(), project.points().size()))
                        .toList());
    }

    // --- Windows

    private static void notice(ServerPlayer player, Component title, List<Component> lines) {
        open(player, new NoticeDialog(window(title, lines), close()));
    }

    private static CommonDialogData window(Component title, List<Component> lines) {
        List<DialogBody> body = lines.stream().<DialogBody>map(line -> new PlainMessage(line, TEXT_WIDTH)).toList();
        return new CommonDialogData(title, Optional.empty(), true, false, DialogAction.CLOSE, body, List.of());
    }

    private static ActionButton close() {
        return new ActionButton(new CommonButtonData(CommonComponents.GUI_DONE, BUTTON_WIDTH), Optional.empty());
    }

    // Not a command: the game asks once more before it runs one which needs a right
    private static ActionButton button(Component label, Optional<Component> tooltip, int width, Choice choice) {
        return new ActionButton(new CommonButtonData(label, tooltip, width),
                Optional.of(new StaticAction(new ClickEvent.Custom(ACTION, Optional.of(choice.write())))));
    }

    private static void open(ServerPlayer player, Dialog dialog) {
        player.openDialog(Holder.direct(dialog));
    }

    /** A button was clicked, or somebody pretends so: the same rights are asked for as in a command. */
    public static void choose(ServerPlayer player, Optional<Tag> payload) {
        Choice choice = Choice.read(payload).orElse(null);
        if (choice == null)
            return;
        Works works = Workshop.of(player.level().getServer()).works();
        try {
            switch (choice.what()) {
                case CONFIRM -> showAnswer(player, works.confirm(player));
                case DECLINE -> works.decline(player);
                case UNDO -> showAnswer(player, works.request(player, Order.Kind.UNDO, choice.number()));
                case REDO -> showAnswer(player, works.request(player, Order.Kind.REDO, choice.number()));
            }
        } catch (Refusal refusal) {
            player.sendSystemMessage(refusal.getReason().copy().withStyle(ChatFormatting.RED));
        }
    }
}
