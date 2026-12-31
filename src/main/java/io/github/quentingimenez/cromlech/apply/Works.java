/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.Cromlech;
import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.ChangeSet;
import io.github.quentingimenez.cromlech.core.Space;
import io.github.quentingimenez.cromlech.gui.Windows;
import io.github.quentingimenez.cromlech.mixin.EntityStorageAccessor;
import io.github.quentingimenez.cromlech.mixin.PersistentEntitySectionManagerAccessor;
import io.github.quentingimenez.cromlech.operation.Actor;
import io.github.quentingimenez.cromlech.operation.Plan;
import io.github.quentingimenez.cromlech.operation.Refusal;
import io.github.quentingimenez.cromlech.operation.Selection;
import io.github.quentingimenez.cromlech.operation.Workshop;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.Decoration;
import io.github.quentingimenez.cromlech.world.Pending;
import io.github.quentingimenez.cromlech.world.WorldPalette;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.storage.EntityStorage;
import net.minecraft.world.level.storage.LevelResource;
import org.jspecify.annotations.Nullable;

/**
 * Changes the world, and changes it back. A change is done at once, between two ticks: nobody ever sees or uses half of
 * it. It is written on the disk before, so that a crash never leaves half of it either.
 */
public final class Works {
    /** What happened to an order. */
    public enum Outcome {
        DONE,
        /** There is something to regret: the player has to confirm. */
        ASKED,
        /** Somebody is inside: done as soon as nobody is. */
        WAITING
    }

    public record Answer(Outcome outcome, Order order) {
    }

    private static final int TICKS_PER_SECOND = 20;
    /** The game shows such a message for three seconds. */
    private static final int TICKS_BETWEEN_REMINDERS = 40;
    private static final int RADIUS_WITH_ENTITIES = 2;

    private final Workshop workshop;
    private final MinecraftServer server;
    private final History history;
    private final Map<UUID, Order> asked = new HashMap<>();
    private final Map<UUID, Order> waiting = new HashMap<>();
    /** Done, but the disk does not have it yet. */
    private final Set<Integer> unsaved = new HashSet<>();
    private final Map<Integer, CompletableFuture<Void>> saving = new HashMap<>();
    /** Cut by a crash, in the order they were done. */
    final List<Saved> cut = new ArrayList<>();

    public Works(Workshop workshop, MinecraftServer server) {
        this.workshop = workshop;
        this.server = server;
        this.history = new History(server.getWorldPath(LevelResource.ROOT).resolve("cromlech").resolve("history"));
        for (int number : history.open()) {
            try {
                cut.add(history.read(number, server.registryAccess()));
            } catch (IOException exception) {
                Cromlech.LOGGER.error("Entry {} of the history was cut and cannot be finished", number, exception);
            }
        }
    }

    public History history() {
        return history;
    }

    // --- Orders

    private Order prepareApply(ServerPlayer player) throws Refusal {
        Actor actor = Actor.of(player);
        Project project = workshop.current(actor);
        workshop.checkEdit(actor, project);
        Plan plan = workshop.plan(project);
        if (plan.changes().changes().isEmpty())
            throw new Refusal("nothing_to_change");
        ServerLevel level = plan.level();
        List<Entity> entities = Decoration.find(level, plan.selection().cells());
        List<Decoration> decorations = project.isCopy()
                ? Decoration.copied(level, entities, plan.pivot(), project.motion())
                : Decoration.moved(level, entities, plan.pivot(), project.motion());
        Set<Entity> moved = project.isCopy() ? Set.of() : Set.copyOf(entities);
        Space space = space(plan, project);
        return new Order(Order.Kind.APPLY, history.nextNumber(), project, plan.projectAfter(), level, plan.changes(),
                decorations, space, extras(plan, project),
                Report.of(level, plan.changes(), decorations, moved, space, List.of(), List.of()));
    }

    private static Extras extras(Plan plan, Project project) {
        Set<Cell> changed = plan.changes().changes().keySet();
        Set<Cell> chosen = plan.selection().cells();
        Pending after = Pending.of(plan.level(), chosen).to(cell -> {
            Cell to = project.motion().apply(cell, plan.pivot());
            return changed.contains(to) ? to : null;
        });
        return new Extras(rooms(plan, project), Pending.of(plan.level(), changed), after);
    }

    /** Where nothing is, before and after, and where nobody expects to find something later. */
    private static Set<Cell> rooms(Plan plan, Project project) {
        WorldPalette palette = new WorldPalette(plan.level());
        Set<Cell> rooms = new LinkedHashSet<>();
        for (Cell cell : plan.selection().cells()) {
            if (!project.isCopy())
                rooms.add(cell);
            rooms.add(project.motion().apply(cell, plan.pivot()));
        }
        rooms.removeAll(plan.changes().changes().keySet());
        rooms.removeIf(cell -> !isOpen(palette, cell));
        return rooms;
    }

    private static boolean isOpen(WorldPalette palette, Cell cell) {
        return palette.isOpen(new Content(palette.level().getBlockState(Content.pos(cell)), null));
    }

    private static Space space(Plan plan, Project project) {
        Set<Cell> from = plan.selection().cells();
        List<Cell> to = from.stream().map(cell -> project.motion().apply(cell, plan.pivot())).toList();
        // Under the building, where the ground holds it up
        Set<Cell> ground = new HashSet<>(plan.changes().changes().keySet());
        ground.removeAll(from);
        to.forEach(ground::remove);
        // What is copied stays as it is
        return new Space(project.isCopy() ? List.of(to, ground) : List.of(from, to, ground));
    }

    /** The one with this number, or the last one of the player. */
    private Order prepareUndo(ServerPlayer player, @Nullable Integer number, boolean isUndone) throws Refusal {
        Entry entry = number == null
                ? history.all().stream()
                        .filter(one -> one.isUndone() == isUndone && one.owner().equals(player.getUUID()))
                        .max(Comparator.comparingInt(Entry::step)).orElse(null)
                : history.get(number);
        if (entry == null || entry.isUndone() != isUndone) {
            if (isUndone)
                throw new Refusal("nothing_to_redo");
            throw new Refusal("nothing_to_undo");
        }
        if (!entry.owner().equals(player.getUUID()) && !Actor.of(player).canManage())
            throw new Refusal("not_yours", entry.ownerName());
        if (entry.dataVersion() != version())
            throw new Refusal("other_game_version");
        ServerLevel level = workshop.level(entry.before());
        Saved saved;
        try {
            saved = history.read(entry.number(), server.registryAccess());
        } catch (IOException exception) {
            Cromlech.LOGGER.error("Entry {} of the history cannot be read", entry.number(), exception);
            throw new Refusal("cannot_read");
        }
        Selection.checkChunks(saved.chunks(), level);
        WorldPalette palette = new WorldPalette(level);
        ChangeSet<Content> back = saved.changes().undone(palette, cell -> Content.read(level, Content.pos(cell)));
        List<Decoration> decorations = saved.decorations().stream().map(Decoration::undone).toList();
        Set<Entity> moved = new HashSet<>();
        for (Decoration decoration : decorations) {
            Entity entity = level.getEntity(decoration.id());
            if (entity != null)
                moved.add(entity);
        }
        List<Cell> changedSince = saved.changes().changedSince(palette, cell -> Content.read(level, Content.pos(cell)));
        Extras old = saved.extras() == null ? Extras.NONE : saved.extras();
        Extras extras = new Extras(old.rooms(), Pending.of(level, back.changes().keySet()), old.before());
        List<Cell> left = extras.rooms().stream().filter(cell -> !isOpen(palette, cell)).toList();
        return new Order(isUndone ? Order.Kind.REDO : Order.Kind.UNDO, entry.number(), entry.before(), entry.after(),
                level, back, decorations, saved.space(), extras,
                Report.of(level, back, decorations, moved, saved.space(), changedSince, left));
    }

    private static int version() {
        return SharedConstants.getCurrentVersion().dataVersion().version();
    }

    Order prepare(ServerPlayer player, Order.Kind kind, @Nullable Integer number) throws Refusal {
        if (!Actor.of(player).canApply())
            throw new Refusal("not_allowed");
        if (!cut.isEmpty())
            throw new Refusal("recovering");
        return switch (kind) {
            case APPLY -> this.prepareApply(player);
            case UNDO -> this.prepareUndo(player, number, false);
            case REDO -> this.prepareUndo(player, number, true);
        };
    }

    /** What applying would do, without doing it. The player only has to confirm. */
    public Order look(ServerPlayer player) throws Refusal {
        Order order = this.prepareApply(player);
        if (Actor.of(player).canApply())
            asked.put(player.getUUID(), order);
        return order;
    }

    public Answer request(ServerPlayer player, Order.Kind kind, @Nullable Integer number) throws Refusal {
        Order order = this.prepare(player, kind, number);
        order.check();
        this.cancel(player);
        if (kind == Order.Kind.APPLY)
            workshop.checkShown(player, order.changes());
        if (order.report().mustBeConfirmed()) {
            asked.put(player.getUUID(), order);
            return new Answer(Outcome.ASKED, order);
        }
        return this.start(player, order);
    }

    /** The player agrees with what they were told, and only with that. */
    public Answer confirm(ServerPlayer player) throws Refusal {
        Order told = asked.get(player.getUUID());
        if (told == null)
            throw new Refusal("nothing_to_confirm");
        Order now = this.prepare(player, told.kind(), told.number());
        if (!now.isLike(told) || !now.before().equals(told.before()))
            return this.request(player, told.kind(), told.kind() == Order.Kind.APPLY ? null : told.number());
        now.check();
        if (now.kind() == Order.Kind.APPLY)
            workshop.checkShown(player, now.changes());
        asked.remove(player.getUUID());
        return this.start(player, now);
    }

    /** The answer to a question is no. What already waits still does. */
    public void decline(ServerPlayer player) {
        asked.remove(player.getUUID());
    }

    /** Whether there was something to cancel. */
    public boolean cancel(ServerPlayer player) {
        boolean wasAsked = asked.remove(player.getUUID()) != null;
        return waiting.remove(player.getUUID()) != null || wasAsked;
    }

    public void leave(ServerPlayer player) {
        this.cancel(player);
    }

    private Answer start(ServerPlayer player, Order order) throws Refusal {
        List<ServerPlayer> inside = inside(order);
        if (!inside.isEmpty()) {
            waiting.put(player.getUUID(), order);
            tellWaiting(player, inside);
            return new Answer(Outcome.WAITING, order);
        }
        this.carryOut(player, order);
        return new Answer(Outcome.DONE, order);
    }

    /** It goes away by itself: told again as long as it waits. */
    private static void tellWaiting(ServerPlayer player, List<ServerPlayer> inside) {
        if (!inside.contains(player))
            player.sendOverlayMessage(Component.translatable("cromlech.work.waiting"));
        inside.forEach(one -> one
                .sendOverlayMessage(Component.translatable("cromlech.work.step_out").withStyle(ChatFormatting.GOLD)));
    }

    private static List<ServerPlayer> inside(Order order) {
        return order.level().players().stream()
                .filter(player -> !player.isSpectator() && Report.isIn(player, order.space())).toList();
    }

    // --- The world

    void carryOut(ServerPlayer player, Order order) throws Refusal {
        Entry old = history.get(order.number());
        long now = System.currentTimeMillis();
        Entry entry = old == null
                ? new Entry(order.number(), history.nextStep(), player.getUUID(), player.getPlainTextName(), now, false,
                        version(), order.before(), order.after())
                : old.flipped(history.nextStep(), now);
        // The disk may still need what this file tells: it comes back if the change fails
        Saved unfinished = null;
        try {
            if (history.open().contains(order.number()))
                unfinished = history.read(order.number(), server.registryAccess());
            history.write(new Saved(entry, order.changes(), order.decorations(), order.space(), order.extras()));
        } catch (IOException | RuntimeException exception) {
            Cromlech.LOGGER.error("The history cannot be written: nothing was changed", exception);
            throw new Refusal("cannot_save");
        }
        List<Decoration> taken = new ArrayList<>();
        try {
            for (Decoration decoration : order.decorations()) {
                Decoration there = decoration.take(order.level());
                if (there != null)
                    taken.add(there);
            }
            order.changes().changes().forEach((cell, change) -> change.after().write(order.level(), Content.pos(cell)));
            order.extras().after().put(order.level(), order.changes().changes().keySet());
            taken.forEach(decoration -> decoration.put(order.level()));
        } catch (RuntimeException failure) {
            Cromlech.LOGGER.error("The change failed: everything is put back", failure);
            this.putBack(order, taken);
            this.forget(order.number(), old, unfinished);
            throw new Refusal("failed");
        }
        this.closeMenus(order.level());
        unsaved.add(order.number());
        this.follow(entry);
    }

    private void forget(int number, @Nullable Entry old, @Nullable Saved unfinished) {
        if (unfinished == null) {
            history.drop(number, old);
            return;
        }
        try {
            history.write(unfinished);
        } catch (IOException exception) {
            Cromlech.LOGGER.error("Entry {} of the history could not be put back", number, exception);
        }
    }

    private void putBack(Order order, List<Decoration> taken) {
        for (Decoration decoration : taken) {
            Entity moved = order.level().getEntity(decoration.id());
            if (moved != null)
                moved.discard();
        }
        order.changes().changes().forEach((cell, change) -> change.before().write(order.level(), Content.pos(cell)));
        order.extras().before().put(order.level(), order.changes().changes().keySet());
        taken.forEach(decoration -> decoration.putBack(order.level()));
    }

    /** A chest which is not there any more must not be emptied. */
    private void closeMenus(ServerLevel level) {
        for (ServerPlayer player : level.players())
            if (player.containerMenu != player.inventoryMenu && !player.containerMenu.stillValid(player))
                player.closeContainer();
    }

    /** The project goes with its building, unless somebody changed it since. */
    private void follow(Entry entry) {
        Project from = entry.isUndone() ? entry.after() : entry.before();
        Project to = entry.isUndone() ? entry.before() : entry.after();
        workshop.follow(from, to);
    }

    // --- The disk

    public void tick() {
        if (!cut.isEmpty())
            this.finishCut();
        for (Map.Entry<UUID, Order> one : List.copyOf(waiting.entrySet()))
            this.tryAgain(one.getKey(), one.getValue());
        if (!unsaved.isEmpty() && server.getTickCount() % TICKS_PER_SECOND == 0)
            this.save();
        for (Iterator<Map.Entry<Integer, CompletableFuture<Void>>> ends = saving.entrySet().iterator(); ends
                .hasNext();) {
            Map.Entry<Integer, CompletableFuture<Void>> end = ends.next();
            if (!end.getValue().isDone())
                continue;
            ends.remove();
            this.close(end.getKey(), end.getValue());
        }
    }

    private void tryAgain(UUID id, Order order) {
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        if (player == null) {
            waiting.remove(id);
            return;
        }
        List<ServerPlayer> inside = inside(order);
        if (!inside.isEmpty()) {
            if (server.getTickCount() % TICKS_BETWEEN_REMINDERS == 0)
                tellWaiting(player, inside);
            return;
        }
        waiting.remove(id);
        try {
            Order now = this.prepare(player, order.kind(),
                    order.kind() == Order.Kind.APPLY ? null : (Integer) order.number());
            if (!now.isLike(order) || !now.before().equals(order.before()))
                throw new Refusal("changed_while_waiting");
            now.check();
            this.carryOut(player, now);
            player.sendOverlayMessage(Windows.done(now));
        } catch (Refusal refusal) {
            player.sendSystemMessage(refusal.getReason().copy().withStyle(ChatFormatting.RED));
        }
    }

    /** Has the game write everything, then waits for the disk without stopping the server. */
    private void save() {
        // A backup may have stopped the saves for a while
        for (ServerLevel level : server.getAllLevels())
            if (level.noSave())
                return;
        List<CompletableFuture<Void>> writes = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            level.save(null, false, false);
            writes.add(level.getChunkSource().chunkMap.synchronize(true));
            if (((PersistentEntitySectionManagerAccessor) level.getEntityManager())
                    .getPermanentStorage() instanceof EntityStorage entities)
                writes.add(((EntityStorageAccessor) entities).getSimpleRegionStorage().synchronize(true));
        }
        CompletableFuture<Void> all = CompletableFuture.allOf(writes.toArray(CompletableFuture[]::new));
        unsaved.forEach(number -> saving.put(number, all));
        unsaved.clear();
    }

    private void close(int number, CompletableFuture<Void> end) {
        // Undone meanwhile: the file is about that now
        if (unsaved.contains(number))
            return;
        if (end.isCompletedExceptionally()) {
            Cromlech.LOGGER.warn("The world could not be saved: trying again");
            unsaved.add(number);
            return;
        }
        try {
            history.close(number);
        } catch (IOException exception) {
            Cromlech.LOGGER.error("Entry {} of the history cannot be closed", number, exception);
        }
    }

    /** The server stopped as it should: it saved everything. */
    public void close() {
        Set<Integer> done = new HashSet<>(unsaved);
        done.addAll(saving.keySet());
        for (int number : done) {
            try {
                history.close(number);
            } catch (IOException exception) {
                Cromlech.LOGGER.error("Entry {} of the history cannot be closed", number, exception);
            }
        }
    }

    /** Finishes what a crash cut, once the game has read these places. */
    private void finishCut() {
        Saved saved = cut.getFirst();
        ServerLevel level = server.getLevel(saved.entry().before().dimension());
        if (level == null) {
            Cromlech.LOGGER.error("Entry {} of the history was cut in a dimension which is gone",
                    saved.entry().number());
            cut.removeFirst();
            return;
        }
        boolean isLoaded = true;
        for (ChunkPos chunk : saved.chunks()) {
            level.getChunkSource().addTicketWithRadius(TicketType.PORTAL, chunk, RADIUS_WITH_ENTITIES);
            LevelChunk there = level.getChunkSource().getChunkNow(chunk.x(), chunk.z());
            isLoaded &= there != null && level.areEntitiesLoaded(chunk.pack());
        }
        if (!isLoaded)
            return;
        WorldPalette palette = new WorldPalette(level);
        int written = 0;
        for (Map.Entry<Cell, ChangeSet.Change<Content>> one : saved.changes().changes().entrySet()) {
            ChangeSet.Change<Content> change = one.getValue();
            Content now = Content.read(level, Content.pos(one.getKey()));
            // The disk had this one. When both look the same, only what they hold could tell
            if (palette.matches(now, change.after()) && !palette.matches(change.before(), change.after()))
                continue;
            change.after().write(level, Content.pos(one.getKey()));
            written++;
        }
        saved.decorations().forEach(decoration -> decoration.recover(level));
        Cromlech.LOGGER.info("Entry {} of the history was cut by a crash: finished, {} blocks written",
                saved.entry().number(), written);
        cut.removeFirst();
        unsaved.add(saved.entry().number());
        this.follow(saved.entry());
    }
}
