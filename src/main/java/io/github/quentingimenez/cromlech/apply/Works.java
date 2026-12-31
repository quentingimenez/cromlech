/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.Cromlech;
import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.CellSet;
import io.github.quentingimenez.cromlech.core.ChangeSet;
import io.github.quentingimenez.cromlech.core.Changes;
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
import io.github.quentingimenez.cromlech.project.ProjectStore;
import io.github.quentingimenez.cromlech.world.Comparators;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.Decoration;
import io.github.quentingimenez.cromlech.world.Mark;
import io.github.quentingimenez.cromlech.world.Pending;
import io.github.quentingimenez.cromlech.world.Scene;
import io.github.quentingimenez.cromlech.world.WorldPalette;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;
import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Util;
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

    /** What the disk must have before an entry is closed. */
    private record Done(Entry entry, ServerLevel level, Set<ChunkPos> chunks, Set<UUID> decorations) {
        static Done of(Saved saved, ServerLevel level) {
            Set<UUID> decorations = new HashSet<>();
            saved.decorations().forEach(decoration -> decorations.add(decoration.id()));
            if (saved.extras() != null)
                decorations.addAll(saved.extras().gone());
            return new Done(saved.entry(), level, saved.chunks(), decorations);
        }
    }

    private record Saving(Done done, CompletableFuture<Missing> end) {
    }

    /** What the disk does not have: the chunks of the blocks and those of the entities are not in the same files. */
    private record Missing(Set<ChunkPos> blocks, Set<ChunkPos> entities, AtomicBoolean project) {
        Missing() {
            this(ConcurrentHashMap.newKeySet(), ConcurrentHashMap.newKeySet(), new AtomicBoolean());
        }

        boolean isNothing() {
            return blocks.isEmpty() && entities.isEmpty() && !project.get();
        }
    }

    private static final int TICKS_PER_SECOND = 20;
    /** The game does not save a chunk twice in ten seconds. */
    private static final long MILLIS_BEFORE_ANOTHER_TRY = 10_000;
    private static final int MOST_TRIES_TO_STOP = 3;
    /** The game shows such a message for three seconds. */
    private static final int TICKS_BETWEEN_REMINDERS = 40;
    private static final int RADIUS_WITH_ENTITIES = 2;

    private final Workshop workshop;
    private final MinecraftServer server;
    private final History history;
    private final Map<UUID, Order> asked = new HashMap<>();
    private final Map<UUID, Order> waiting = new HashMap<>();
    /** Done, but the disk does not have it yet. */
    private final Map<Integer, Done> unsaved = new HashMap<>();
    private final Map<Integer, Saving> saving = new HashMap<>();
    /** Those which the disk did not have and which were not there: the game may be about to write them. */
    final Map<Integer, Set<ChunkPos>> leaving = new HashMap<>();
    private long nextSave = 0;
    /** Cut by a crash, in the order they were done. */
    final List<Saved> cut = new ArrayList<>();

    public Works(Workshop workshop, MinecraftServer server) {
        this.workshop = workshop;
        this.server = server;
        this.history = new History(server.getWorldPath(LevelResource.ROOT).resolve("cromlech").resolve("history"));
        for (int number : history.open()) {
            try {
                cut.add(history.readToFinish(number, server.registryAccess()));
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
        checkEntities(level, plan.changes(), decorations);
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
        }).turned(project.motion());
        return new Extras(rooms(plan, project), Pending.of(plan.level(), changed), after, List.of());
    }

    /** Where nothing is, before and after, and where nobody expects to find something later. */
    private static Set<Cell> rooms(Plan plan, Project project) {
        WorldPalette palette = new WorldPalette(plan.level());
        Changes<Content> changes = plan.changes().changes();
        CellSet rooms = new CellSet();
        for (Cell cell : plan.selection().cells())
            for (Cell place : project.isCopy()
                    ? List.of(project.motion().apply(cell, plan.pivot()))
                    : List.of(cell, project.motion().apply(cell, plan.pivot())))
                if (!changes.containsKey(place) && isOpen(palette, plan.scene(), place))
                    rooms.add(place);
        return rooms;
    }

    private static boolean isOpen(WorldPalette palette, Scene scene, Cell cell) {
        return palette.isOpen(scene.read(cell));
    }

    private static Space space(Plan plan, Project project) {
        Set<Cell> from = plan.selection().cells();
        CellSet to = new CellSet();
        from.forEach(cell -> to.add(project.motion().apply(cell, plan.pivot())));
        // Under the building, where the ground holds it up
        CellSet ground = new CellSet();
        for (Cell cell : plan.changes().changes().keySet())
            if (!from.contains(cell) && !to.contains(cell))
                ground.add(cell);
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
        checkEntities(level, saved.changes(), saved.decorations());
        WorldPalette palette = new WorldPalette(level);
        Scene scene = new Scene(level);
        ChangeSet<Content> back = saved.changes().undone(palette, scene::read);
        // As they are now, and not as they were: the file is what a crash leaves
        List<Decoration> decorations = new ArrayList<>();
        List<UUID> gone = new ArrayList<>();
        List<Cell> ridden = new ArrayList<>();
        for (Decoration decoration : saved.decorations()) {
            Entity entity = level.getEntity(decoration.id());
            // Not taken away under whoever climbed in since: it stays, as it does when a building moves
            if (entity != null && (entity.isVehicle() || entity.isPassenger())) {
                ridden.add(Content.cell(entity.blockPosition()));
                continue;
            }
            Decoration there = decoration.undone().now(level);
            if (there == null)
                gone.add(decoration.id());
            else
                decorations.add(there);
        }
        Set<Entity> moved = new HashSet<>();
        for (Decoration decoration : decorations) {
            Entity entity = level.getEntity(decoration.id());
            if (entity != null)
                moved.add(entity);
        }
        List<Cell> changedSince = saved.changes().changedSince(palette, scene::read);
        Extras old = saved.extras() == null ? Extras.NONE : saved.extras();
        Extras extras = new Extras(old.rooms(), Pending.of(level, back.changes().keySet()),
                pendingBack(palette, back, old.before()), gone);
        List<Cell> left = Stream
                .concat(extras.rooms().stream().filter(cell -> !isOpen(palette, scene, cell)), ridden.stream())
                .toList();
        return new Order(isUndone ? Order.Kind.REDO : Order.Kind.UNDO, entry.number(), entry.before(), entry.after(),
                level, back, decorations, saved.space(), extras,
                Report.of(level, back, decorations, moved, saved.space(), changedSince, left));
    }

    /**
     * Things go on as they were, but for those which come back with what they hold now: a dropper which dropped its
     * item meanwhile would drop another one.
     */
    private static Pending pendingBack(WorldPalette palette, ChangeSet<Content> back, Pending before) {
        Map<Cell, Cell> containers = new HashMap<>();
        back.changes().forEach((cell, change) -> {
            if (change.from() != null && palette.isContainer(change.after()))
                containers.put(change.from(), cell);
        });
        Set<Cell> comeBack = Set.copyOf(containers.values());
        return before.to(cell -> comeBack.contains(cell) ? null : cell)
                .and(Pending.of(palette.level(), containers.keySet()).to(containers::get));
    }

    /** The game reads them a little after the blocks: until then a frame seems to be gone. */
    private static void checkEntities(ServerLevel level, ChangeSet<Content> changes, List<Decoration> decorations)
            throws Refusal {
        Set<ChunkPos> chunks = Saved.places(changes, decorations);
        Selection.checkChunks(chunks, level);
        for (ChunkPos chunk : chunks)
            if (!level.areEntitiesLoaded(chunk.pack()))
                throw new Refusal("not_loaded");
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
        Set<ChunkPos> chunks = Saved.chunks(order.changes(), order.decorations());
        // The history may be older than the world: after a backup, or when somebody deleted it
        int step = Math.max(history.nextStep(),
                chunks.stream().mapToInt(chunk -> Mark.of(order.level().getChunk(chunk.x(), chunk.z()))).max().orElse(0)
                        + 1);
        Entry entry = old == null
                ? new Entry(order.number(), step, player.getUUID(), player.getPlainTextName(), now, false, version(),
                        order.before(), order.after())
                : old.flipped(step, now);
        Saved saved = new Saved(entry, order.changes(), order.decorations(), order.space(), order.extras());
        // The disk may still need what this file tells: it comes back if the change fails
        Saved unfinished = null;
        try {
            if (history.open().contains(order.number()))
                unfinished = history.read(order.number(), server.registryAccess());
            history.write(saved);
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
            Comparators.tell(order.level(), order.changes());
            taken.forEach(decoration -> decoration.put(order.level(), step));
            chunks.forEach(chunk -> Mark.set(order.level().getChunk(chunk.x(), chunk.z()), step));
        } catch (RuntimeException failure) {
            Cromlech.LOGGER.error("The change failed: everything is put back", failure);
            this.putBack(order, taken);
            this.forget(order.number(), old, unfinished);
            throw new Refusal("failed");
        }
        this.closeMenus(order.level());
        leaving.remove(order.number());
        unsaved.put(order.number(), Done.of(saved, order.level()));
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
                Decoration.takeAway(moved);
        }
        order.changes().changes().forEach((cell, change) -> change.before().write(order.level(), Content.pos(cell)));
        order.extras().before().put(order.level(), order.changes().changes().keySet());
        Comparators.tell(order.level(), order.changes());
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
        if (!unsaved.isEmpty() && server.getTickCount() % TICKS_PER_SECOND == 0 && Util.getMillis() >= nextSave
                && !isSavingOff())
            this.save(false);
        for (Map.Entry<Integer, Saving> one : List.copyOf(saving.entrySet())) {
            if (!one.getValue().end().isDone())
                continue;
            saving.remove(one.getKey());
            this.close(one.getKey(), one.getValue());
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

    /** A backup may have stopped the saves for a while. */
    private boolean isSavingOff() {
        for (ServerLevel level : server.getAllLevels())
            if (level.noSave())
                return true;
        return false;
    }

    /** Has the game write everything, then reads it again, without stopping the server. */
    private void save(boolean isStopping) {
        List<CompletableFuture<?>> writes = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            level.save(null, isStopping, false);
            writes.add(level.getChunkSource().chunkMap.synchronize(true));
            EntityStorageAccessor entities = entities(level);
            if (entities != null)
                writes.add(entities.getSimpleRegionStorage().synchronize(true));
        }
        writes.add(server.getDataStorage().scheduleSave());
        CompletableFuture<Void> all = CompletableFuture.allOf(writes.toArray(CompletableFuture[]::new));
        unsaved.forEach((number, done) -> saving.put(number, new Saving(done, this.missing(done, all))));
        unsaved.clear();
    }

    private static @Nullable EntityStorageAccessor entities(ServerLevel level) {
        return ((PersistentEntitySectionManagerAccessor) level.getEntityManager())
                .getPermanentStorage() instanceof EntityStorage entities ? (EntityStorageAccessor) entities : null;
    }

    /** The game skips a chunk or fails to write it without telling: only the disk knows what it has. */
    private CompletableFuture<Missing> missing(Done done, CompletableFuture<Void> written) {
        int step = done.entry().step();
        String name = done.entry().before().name();
        Tag project = ProjectStore.of(server).written(name);
        Map<ChunkPos, Set<UUID>> there = new HashMap<>();
        if (!done.decorations().isEmpty())
            done.chunks().forEach(chunk -> there.put(chunk, new HashSet<>()));
        for (UUID id : done.decorations()) {
            Entity entity = done.level().getEntity(id);
            if (entity != null)
                there.computeIfAbsent(entity.chunkPosition(), any -> new HashSet<>()).add(id);
        }
        EntityStorageAccessor entities = entities(done.level());
        return written.thenCompose(any -> {
            Missing missing = new Missing();
            List<CompletableFuture<?>> reads = new ArrayList<>();
            for (ChunkPos chunk : done.chunks())
                reads.add(done.level().getChunkSource().chunkMap.read(chunk).thenAccept(saved -> {
                    if (saved.isEmpty() || Mark.in(saved.get()) < step)
                        missing.blocks().add(chunk);
                }));
            if (entities != null)
                there.forEach(
                        (chunk, wanted) -> reads.add(entities.getSimpleRegionStorage().read(chunk).thenAccept(saved -> {
                            if (!isSaved(saved, wanted, done.decorations(), step))
                                missing.entities().add(chunk);
                        })));
            reads.add(CompletableFuture.runAsync(
                    () -> missing.project().set(!ProjectStore.isOnDisk(server, name, project)), Util.ioPool()));
            return CompletableFuture.allOf(reads.toArray(CompletableFuture[]::new)).thenApply(end -> missing);
        });
    }

    /** Whether a chunk has the decorations which are there, and none as it was before. */
    private static boolean isSaved(Optional<CompoundTag> saved, Set<UUID> wanted, Set<UUID> all, int step) {
        Set<UUID> found = new HashSet<>();
        for (CompoundTag entity : saved.map(chunk -> chunk.getListOrEmpty("Entities").compoundStream().toList())
                .orElse(List.of())) {
            UUID id = entity.read(Entity.TAG_UUID, UUIDUtil.CODEC).orElse(null);
            if (!all.contains(id))
                continue;
            if (Mark.in(entity) < step)
                return false;
            found.add(id);
        }
        return found.containsAll(wanted);
    }

    private void close(int number, Saving saved) {
        // Undone meanwhile: the file is about that now
        if (unsaved.containsKey(number))
            return;
        try {
            Missing missing = saved.end().join();
            if (missing.isNothing()) {
                leaving.remove(number);
                history.close(number);
                return;
            }
            if (!this.repair(saved.done(), missing))
                return;
        } catch (CompletionException | IOException exception) {
            Cromlech.LOGGER.warn("Entry {} of the history cannot be closed: trying again", number, exception);
        }
        unsaved.put(number, saved.done());
        nextSave = Util.getMillis() + MILLIS_BEFORE_ANOTHER_TRY;
    }

    /** Has the game write these places again. Whether it still has them as they are: otherwise they are finished. */
    private boolean repair(Done done, Missing missing) throws IOException {
        if (missing.project().get())
            ProjectStore.of(server).setDirty();
        EntityStorageAccessor entities = entities(done.level());
        if (entities != null)
            missing.entities().forEach(chunk -> entities.getEmptyChunks().remove(chunk.pack()));
        int number = done.entry().number();
        boolean isThere = true;
        for (ChunkPos chunk : missing.blocks()) {
            LevelChunk there = done.level().getChunkSource().getChunkNow(chunk.x(), chunk.z());
            if (there != null && Mark.of(there) >= done.entry().step())
                there.markUnsaved();
            // It is written a little after it goes away: every change would be refused meanwhile, for nothing
            else if (there != null || !leaving.computeIfAbsent(number, any -> new HashSet<>()).add(chunk))
                isThere = false;
        }
        if (isThere)
            return true;
        // It went away without being written, and came back as it was. Decorations may have been taken since
        leaving.remove(number);
        Saved saved = history.read(number, server.registryAccess());
        cut.add(new Saved(saved.entry(), saved.changes(), List.of(), saved.space(), saved.extras()));
        return false;
    }

    /** The server stops: what the disk has is closed, and the rest is finished at the next start. */
    public void close() {
        saving.forEach((number, one) -> unsaved.putIfAbsent(number, one.done()));
        saving.clear();
        try {
            for (int i = 0; i < MOST_TRIES_TO_STOP && !unsaved.isEmpty(); i++) {
                this.save(true);
                Map<Integer, Saving> all = Map.copyOf(saving);
                saving.clear();
                all.forEach(this::close);
            }
        } catch (RuntimeException failure) {
            Cromlech.LOGGER.error("The history cannot be closed: it is finished at the next start", failure);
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
        int written = finish(level, saved);
        Cromlech.LOGGER.info("Entry {} of the history was cut by a crash: finished, {} blocks written",
                saved.entry().number(), written);
        cut.removeFirst();
        unsaved.put(saved.entry().number(), Done.of(saved, level));
        this.follow(saved.entry());
    }

    /** Writes what the disk did not have, and nothing else: somebody may have taken an item from the rest since. */
    private static int finish(ServerLevel level, Saved saved) {
        int step = saved.entry().step();
        boolean isMarked = saved.extras() != null;
        WorldPalette palette = new WorldPalette(level);
        Set<Cell> written = new HashSet<>();
        for (Map.Entry<Cell, ChangeSet.Change<Content>> one : saved.changes().changes().entrySet()) {
            Cell cell = one.getKey();
            ChangeSet.Change<Content> change = one.getValue();
            // The first versions left no mark. When both look the same, only what they hold could tell
            if (isMarked
                    ? Mark.of(level.getChunk(cell.x() >> 4, cell.z() >> 4)) >= step
                    : palette.matches(Content.read(level, Content.pos(cell)), change.after())
                            && !palette.matches(change.before(), change.after()))
                continue;
            change.after().write(level, Content.pos(cell));
            written.add(cell);
        }
        if (isMarked) {
            saved.extras().after().to(cell -> written.contains(cell) ? cell : null).put(level, written);
            for (UUID id : saved.extras().gone()) {
                Entity entity = level.getEntity(id);
                if (entity != null && Mark.of(entity) < step)
                    Decoration.takeAway(entity);
            }
        }
        Comparators.tell(level, saved.changes());
        saved.decorations().forEach(decoration -> decoration.recover(level, step, isMarked));
        for (ChunkPos chunk : saved.chunks()) {
            LevelChunk there = level.getChunk(chunk.x(), chunk.z());
            Mark.set(there, Math.max(step, Mark.of(there)));
        }
        return written.size();
    }
}
