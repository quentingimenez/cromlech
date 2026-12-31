/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.command;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import io.github.quentingimenez.cromlech.Cromlech;
import io.github.quentingimenez.cromlech.apply.Entry;
import io.github.quentingimenez.cromlech.apply.Order;
import io.github.quentingimenez.cromlech.apply.Report;
import io.github.quentingimenez.cromlech.apply.Works;
import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.operation.Actor;
import io.github.quentingimenez.cromlech.operation.Edit;
import io.github.quentingimenez.cromlech.operation.Refusal;
import io.github.quentingimenez.cromlech.operation.Workshop;
import io.github.quentingimenez.cromlech.preview.PreviewMode;
import io.github.quentingimenez.cromlech.project.Height;
import io.github.quentingimenez.cromlech.project.OutlineStyle;
import io.github.quentingimenez.cromlech.project.PlayerSettings;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.project.ShapeKind;
import io.github.quentingimenez.cromlech.tool.Wand;
import io.github.quentingimenez.cromlech.util.CromlechPermission;
import io.github.quentingimenez.cromlech.world.Content;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.item.DyeColor;

/** Everything under /cromlech. Looking needs no permission: a guest only finds the projects shown to them. */
public final class CromlechCommand {
    private static final int FURTHEST_MOVE = 30_000_000;
    private static final int LONGEST_HISTORY = 10;

    private CromlechCommand() {
    }

    /** What a command does for a player, and what it tells. */
    @FunctionalInterface
    private interface Action {
        Component run(Workshop workshop, ServerPlayer player, CommandContext<CommandSourceStack> context)
                throws Refusal, CommandSyntaxException;
    }

    /** How a command changes the project of the player. */
    @FunctionalInterface
    private interface EditOf {
        Edit get(ServerPlayer player, CommandContext<CommandSourceStack> context) throws CommandSyntaxException;
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> root = literal(Cromlech.MOD_ID);
        addProjects(root);
        addSelection(root);
        addMotion(root);
        addLooks(root);
        addWorks(root);
        dispatcher.register(root);
    }

    private static void addProjects(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(literal("wand").requires(CromlechPermission.USE.toRequirement())
                .executes(run((workshop, player, context) -> {
                    if (!player.getInventory().add(Wand.create()))
                        throw new Refusal("no_room");
                    return text("wand.given");
                })));
        root.then(literal("new").requires(CromlechPermission.USE.toRequirement())
                .executes(run((workshop, player, context) -> create(workshop, player, null)))
                .then(argument("name", StringArgument.word()).executes(run((workshop, player,
                        context) -> create(workshop, player, StringArgument.getString(context, "name"))))));
        root.then(literal("list").executes(run((workshop, player, context) -> list(workshop, player))));
        root.then(literal("open").then(projectName().executes(run((workshop, player, context) -> text("project.opened",
                workshop.open(Actor.of(player), StringArgument.getString(context, "name")).name())))));
        root.then(literal("delete").requires(CromlechPermission.USE.toRequirement())
                .then(projectName().executes(run((workshop, player, context) -> {
                    String name = StringArgument.getString(context, "name");
                    workshop.delete(Actor.of(player), name);
                    return text("project.deleted", name);
                }))));
        root.then(literal("share").requires(CromlechPermission.USE.toRequirement())
                .then(argument("player", EntityArgument.player()).executes(run((workshop, player, context) -> {
                    ServerPlayer guest = EntityArgument.getPlayer(context, "player");
                    Project project = edit(workshop, player, Edit.invite(guest.nameAndId()));
                    guest.level().getServer().getCommands().sendCommands(guest);
                    guest.sendSystemMessage(text("project.invited", player.getDisplayName(), project.name()));
                    return text("project.shared", project.name(), guest.getDisplayName());
                }))));
        root.then(literal("unshare").requires(CromlechPermission.USE.toRequirement())
                .then(argument("player", StringArgument.word())
                        .suggests(suggest(
                                (workshop, actor) -> workshop.current(actor).guests().stream().map(NameAndId::name)))
                        .executes(run((workshop, player, context) -> {
                            String guest = StringArgument.getString(context, "player");
                            return text("project.unshared", edit(workshop, player, Edit.uninvite(guest)).name(), guest);
                        }))));
    }

    private static Component create(Workshop workshop, ServerPlayer player, String name) throws Refusal {
        return text("project.created", workshop.create(Actor.of(player), name, player.level().dimension()).name());
    }

    private static Component list(Workshop workshop, ServerPlayer player) throws Refusal {
        List<Project> projects = workshop.visibleTo(Actor.of(player));
        if (projects.isEmpty())
            throw new Refusal("no_project");
        projects.forEach(project -> player
                .sendSystemMessage(text("project.line", project.name(), project.ownerName(), project.points().size())));
        return text("project.count", projects.size());
    }

    /** Words to propose while typing, which need a player and may be refused. */
    @FunctionalInterface
    private interface Words {
        Stream<String> get(Workshop workshop, Actor actor) throws Refusal;
    }

    private static SuggestionProvider<CommandSourceStack> suggest(Words words) {
        return SuggestionProviders.serverOnly((server, context, builder) -> {
            if (!(context.getSource().entity() instanceof ServerPlayer player))
                return builder.buildFuture();
            try {
                return SuggestionContext.suggest(words.get(Workshop.of(server), Actor.of(player)), builder);
            } catch (Refusal nothing) {
                return builder.buildFuture();
            }
        });
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> projectName() {
        return argument("name", StringArgument.word())
                .suggests(suggest((workshop, actor) -> workshop.visibleTo(actor).stream().map(Project::name)));
    }

    private static void addSelection(LiteralArgumentBuilder<CommandSourceStack> root) {
        for (ShapeKind kind : ShapeKind.values())
            root.then(edits(kind.getSerializedName(), "shape." + kind.getSerializedName(),
                    (player, context) -> Edit.shape(kind)));
        root.then(literal("point").requires(CromlechPermission.USE.toRequirement())
                .executes(run((workshop, player, context) -> addPoint(workshop, player, player.blockPosition())))
                .then(argument("pos", BlockPosArgument.blockPos()).executes(run((workshop, player, context) -> addPoint(
                        workshop, player, BlockPosArgument.getLoadedBlockPos(context, "pos")))))
                .then(edits("clear", "point.cleared", (player, context) -> Edit.clearPoints()))
                .then(literal("remove")
                        .executes(run((workshop, player, context) -> text("point.left",
                                edit(workshop, player, Edit.removeLastPoint()).points().size())))
                        .then(argument("number", IntegerArgument.integer(1))
                                .executes(run((workshop, player, context) -> text("point.left",
                                        edit(workshop, player,
                                                Edit.removePoint(IntegerArgument.getInteger(context, "number") - 1))
                                                .points().size()))))));
        root.then(literal("height").requires(CromlechPermission.USE.toRequirement())
                .then(edits("auto", "height.auto", (player, context) -> Edit.height(Optional.empty())))
                .then(argument("bottom", IntegerArgument.integer())
                        .then(argument("top", IntegerArgument.integer()).executes(run((workshop, player, context) -> {
                            Height height = new Height(IntegerArgument.getInteger(context, "bottom"),
                                    IntegerArgument.getInteger(context, "top"));
                            edit(workshop, player, Edit.height(Optional.of(height)));
                            return text("height.set", height.bottom(), height.top());
                        })))));
        root.then(
                literal("ignore")
                        .requires(CromlechPermission.USE.toRequirement()).then(
                                argument("block", StringArgument.greedyString())
                                        .suggests(suggest((workshop, actor) -> Stream.concat(
                                                BuiltInRegistries.BLOCK.getTags()
                                                        .map(tag -> "#" + tag.key().location()),
                                                BuiltInRegistries.BLOCK.keySet().stream().map(Object::toString))))
                                        .executes(run((workshop, player, context) -> {
                                            String block = StringArgument.getString(context, "block");
                                            edit(workshop, player, Edit.ignore(block));
                                            return text("ignored", block);
                                        }))));
        root.then(literal("unignore").requires(CromlechPermission.USE.toRequirement())
                .then(argument("block", StringArgument.greedyString())
                        .suggests(suggest((workshop, actor) -> workshop.current(actor).ignored().stream()))
                        .executes(run((workshop, player, context) -> {
                            String block = StringArgument.getString(context, "block");
                            edit(workshop, player, Edit.stopIgnoring(block));
                            return text("not_ignored_any_more", block);
                        }))));
    }

    private static Component addPoint(Workshop workshop, ServerPlayer player, BlockPos pos) throws Refusal {
        return text("point.added", workshop.addPoint(player, pos).points().size(), pos.toShortString());
    }

    private static void addMotion(LiteralArgumentBuilder<CommandSourceStack> root) {
        for (boolean isCopy : new boolean[]{false, true}) {
            LiteralArgumentBuilder<CommandSourceStack> move = literal(isCopy ? "copy" : "move")
                    .requires(CromlechPermission.USE.toRequirement());
            for (Direction direction : Direction.values())
                move.then(literal(direction.getSerializedName())
                        .executes(run((workshop, player, context) -> move(workshop, player, direction, 1, isCopy)))
                        .then(argument("blocks", IntegerArgument.integer(1, FURTHEST_MOVE))
                                .executes(run((workshop, player, context) -> move(workshop, player, direction,
                                        IntegerArgument.getInteger(context, "blocks"), isCopy)))));
            root.then(move.then(argument("x", IntegerArgument.integer(-FURTHEST_MOVE, FURTHEST_MOVE)).then(argument("y",
                    IntegerArgument.integer(-FURTHEST_MOVE, FURTHEST_MOVE))
                    .then(argument("z", IntegerArgument.integer(-FURTHEST_MOVE, FURTHEST_MOVE)).executes(run((workshop,
                            player,
                            context) -> move(workshop, player, new BlockPos(IntegerArgument.getInteger(context, "x"),
                                    IntegerArgument.getInteger(context, "y"), IntegerArgument.getInteger(context, "z")),
                                    isCopy)))))));
        }
        LiteralArgumentBuilder<CommandSourceStack> frame = literal("frame")
                .requires(CromlechPermission.USE.toRequirement());
        for (Direction direction : Direction.values())
            frame.then(literal(direction.getSerializedName())
                    .executes(run((workshop, player, context) -> moveFrame(workshop, player, direction, 1)))
                    .then(argument("blocks", IntegerArgument.integer(1, FURTHEST_MOVE))
                            .executes(run((workshop, player, context) -> moveFrame(workshop, player, direction,
                                    IntegerArgument.getInteger(context, "blocks"))))));
        root.then(frame);
        root.then(literal("rotate").requires(CromlechPermission.USE.toRequirement()).then(turn("90", 1))
                .then(turn("180", 2)).then(turn("270", 3)));
        root.then(literal("mirror").requires(CromlechPermission.USE.toRequirement())
                .then(edits("east_west", "motion.mirrored", (player, context) -> Edit.mirror(true)))
                .then(edits("north_south", "motion.mirrored", (player, context) -> Edit.mirror(false))));
        root.then(edits("reset", "motion.reset", (player, context) -> Edit.resetMotion()));
        root.then(literal("ground").requires(CromlechPermission.USE.toRequirement())
                .then(edits("heal", "ground.heal", (player, context) -> Edit.healGround(true)))
                .then(edits("leave", "ground.leave", (player, context) -> Edit.healGround(false))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> turn(String degrees, int quarters) {
        return literal(degrees).executes(run((workshop, player, context) -> {
            edit(workshop, player, Edit.turn(quarters));
            return text("motion.turned", degrees);
        }));
    }

    private static Component move(Workshop workshop, ServerPlayer player, Direction direction, int blocks,
            boolean isCopy) throws Refusal {
        return move(workshop, player, BlockPos.ZERO.relative(direction, blocks), isCopy);
    }

    private static Component moveFrame(Workshop workshop, ServerPlayer player, Direction direction, int blocks)
            throws Refusal {
        BlockPos by = BlockPos.ZERO.relative(direction, blocks);
        edit(workshop, player, Edit.moveFrame(by));
        return text("frame.moved", by.getX(), by.getY(), by.getZ());
    }

    private static Component move(Workshop workshop, ServerPlayer player, BlockPos by, boolean isCopy) throws Refusal {
        Project project = edit(workshop, player, Edit.move(by, isCopy));
        return text(isCopy ? "motion.copied" : "motion.moved", project.motion().shift().x(),
                project.motion().shift().y(), project.motion().shift().z());
    }

    private static void addLooks(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(look("before", PreviewMode.BEFORE)).then(look("after", PreviewMode.AFTER))
                .then(look("changes", PreviewMode.CHANGES));
        root.then(literal("hide").executes(run((workshop, player, context) -> {
            workshop.hide(player);
            return text("look.hidden");
        })));
        root.then(literal("outline").then(outline("before", false)).then(outline("after", true)));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> look(String name, PreviewMode mode) {
        return literal(name).executes(run((workshop, player, context) -> {
            workshop.look(player, mode);
            return Wand.modeText(mode);
        }));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> outline(String name, boolean isAfter) {
        LiteralArgumentBuilder<CommandSourceStack> outline = literal(name)
                .then(style("on", isAfter, old -> new OutlineStyle(true, old.color())))
                .then(style("off", isAfter, old -> new OutlineStyle(false, old.color())));
        for (DyeColor color : DyeColor.values())
            outline.then(style(color.getSerializedName(), isAfter, old -> new OutlineStyle(true, color)));
        return outline;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> style(String name, boolean isAfter,
            Function<OutlineStyle, OutlineStyle> change) {
        return literal(name).executes(run((workshop, player, context) -> {
            PlayerSettings settings = workshop.store().settings(player.getUUID());
            OutlineStyle style = change.apply(isAfter ? settings.after() : settings.before());
            workshop.setOutline(player, isAfter, style);
            String key = isAfter ? "outline.after" : "outline.before";
            return style.isShown()
                    ? text(key + ".on", Component.translatable("color.minecraft." + style.color().getSerializedName()))
                    : text(key + ".off");
        }));
    }

    private static void addWorks(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(literal("report").executes(run((workshop, player, context) -> {
            Order order = workshop.works().look(player);
            tell(player, order.report());
            order.check();
            return text("report.end");
        })));
        root.then(literal("apply").requires(CromlechPermission.APPLY.toRequirement()).executes(run((workshop, player,
                context) -> answer(player, workshop.works().request(player, Order.Kind.APPLY, null)))));
        root.then(numbered("undo", Order.Kind.UNDO)).then(numbered("redo", Order.Kind.REDO));
        root.then(literal("confirm").requires(CromlechPermission.APPLY.toRequirement())
                .executes(run((workshop, player, context) -> answer(player, workshop.works().confirm(player)))));
        root.then(literal("cancel").requires(CromlechPermission.APPLY.toRequirement())
                .executes(run((workshop, player, context) -> {
                    if (!workshop.works().cancel(player))
                        throw new Refusal("nothing_to_cancel");
                    return text("work.cancelled");
                })));
        root.then(literal("history").requires(CromlechPermission.APPLY.toRequirement())
                .executes(run((workshop, player, context) -> history(workshop, player))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> numbered(String name, Order.Kind kind) {
        return literal(name).requires(CromlechPermission.APPLY.toRequirement())
                .executes(run(
                        (workshop, player, context) -> answer(player, workshop.works().request(player, kind, null))))
                .then(argument("number", IntegerArgument.integer(1)).executes(run((workshop, player, context) -> answer(
                        player,
                        workshop.works().request(player, kind, IntegerArgument.getInteger(context, "number"))))));
    }

    private static Component answer(ServerPlayer player, Works.Answer answer) {
        String name = answer.order().before().name();
        return switch (answer.outcome()) {
            case ASKED -> {
                tell(player, answer.order().report());
                yield text("work.confirm").append(" ").append(button(text("work.yes"), "/cromlech confirm")).append(" ")
                        .append(button(text("work.no"), "/cromlech cancel"));
            }
            case WAITING -> text("work.waiting").append(" ").append(button(text("work.no"), "/cromlech cancel"));
            case DONE -> switch (answer.order().kind()) {
                case APPLY -> text("work.applied", name).append(" ")
                        .append(button(text("work.undo"), "/cromlech undo " + answer.order().number()));
                case UNDO -> text("work.undone", name).append(" ")
                        .append(button(text("work.redo"), "/cromlech redo " + answer.order().number()));
                case REDO -> text("work.redone", name).append(" ")
                        .append(button(text("work.undo"), "/cromlech undo " + answer.order().number()));
            };
        };
    }

    private static Component button(MutableComponent label, String command) {
        return Component.literal("[").append(label).append("]").withStyle(
                style -> style.withColor(ChatFormatting.AQUA).withClickEvent(new ClickEvent.RunCommand(command))
                        .withHoverEvent(new HoverEvent.ShowText(Component.literal(command))));
    }

    /** Only what there is: a short report is read. */
    private static void tell(ServerPlayer player, Report report) {
        player.sendSystemMessage(text("report.blocks", report.added(), report.removed(), report.replaced()));
        if (report.decorations() > 0)
            player.sendSystemMessage(text("report.decorations", report.decorations()));
        if (report.beds() > 0)
            player.sendSystemMessage(text("report.beds"));
        if (report.portals() > 0)
            player.sendSystemMessage(text("report.portals"));
        if (report.creatures() > 0)
            player.sendSystemMessage(text("report.creatures", report.creatures()));
        warn(player, report.lost(), where -> text("report.lost", report.lost().size(), where));
        warn(player, report.loose(), where -> text("report.loose", report.loose().size(), where));
        warn(player, report.changedSince(), where -> text("report.changed_since", report.changedSince().size(), where));
    }

    private static void warn(ServerPlayer player, List<Cell> cells, Function<String, MutableComponent> message) {
        if (!cells.isEmpty())
            player.sendSystemMessage(
                    message.apply(Content.pos(cells.getFirst()).toShortString()).withStyle(ChatFormatting.GOLD));
    }

    private static Component history(Workshop workshop, ServerPlayer player) throws Refusal {
        Actor actor = Actor.of(player);
        List<Entry> entries = workshop.works().history().all().stream()
                .filter(entry -> actor.canManage() || entry.owner().equals(player.getUUID()))
                .sorted(Comparator.comparingInt(Entry::step).reversed()).limit(LONGEST_HISTORY).toList();
        if (entries.isEmpty())
            throw new Refusal("nothing_to_undo");
        for (Entry entry : entries) {
            String when = LocalDateTime.ofInstant(Instant.ofEpochMilli(entry.time()), ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
            MutableComponent line = entry.isUndone()
                    ? text("history.undone", entry.number(), entry.before().name(), entry.ownerName(), when)
                    : text("history.applied", entry.number(), entry.before().name(), entry.ownerName(), when);
            player.sendSystemMessage(line.append(" ")
                    .append(entry.isUndone()
                            ? button(text("work.redo"), "/cromlech redo " + entry.number())
                            : button(text("work.undo"), "/cromlech undo " + entry.number())));
        }
        return text("history.count", entries.size());
    }

    // --- Shared by all

    private static LiteralArgumentBuilder<CommandSourceStack> edits(String name, String message, EditOf edit) {
        return literal(name).requires(CromlechPermission.USE.toRequirement())
                .executes(run((workshop, player, context) -> {
                    edit(workshop, player, edit.get(player, context));
                    return text(message);
                }));
    }

    private static Project edit(Workshop workshop, ServerPlayer player, Edit edit) throws Refusal {
        Actor actor = Actor.of(player);
        return workshop.edit(actor, workshop.current(actor).name(), edit);
    }

    static MutableComponent text(String key, Object... details) {
        return Component.translatable("cromlech." + key, details);
    }

    private static Command<CommandSourceStack> run(Action action) {
        return context -> {
            CommandSourceStack source = context.getSource();
            ServerPlayer player = source.getPlayerOrException();
            try {
                Component message = action.run(Workshop.of(source.getServer()), player, context);
                // Only for the player: the others did not ask, and nothing changed for them
                source.sendSuccess(() -> message, false);
                return 1;
            } catch (Refusal refusal) {
                source.sendFailure(refusal.getReason());
                return 0;
            }
        };
    }
}
