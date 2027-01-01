/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.Cromlech;
import io.github.quentingimenez.cromlech.Limits;
import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.CellSet;
import io.github.quentingimenez.cromlech.core.Chain;
import io.github.quentingimenez.cromlech.core.ChangeSet;
import io.github.quentingimenez.cromlech.gui.Windows;
import io.github.quentingimenez.cromlech.mixin.ChunkMapAccessor;
import io.github.quentingimenez.cromlech.mixin.EntityStorageAccessor;
import io.github.quentingimenez.cromlech.mixin.PersistentEntitySectionManagerAccessor;
import io.github.quentingimenez.cromlech.operation.Actor;
import io.github.quentingimenez.cromlech.operation.Refusal;
import io.github.quentingimenez.cromlech.operation.TooLarge;
import io.github.quentingimenez.cromlech.operation.Workshop;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.project.ProjectStore;
import io.github.quentingimenez.cromlech.world.Comparators;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.Decoration;
import io.github.quentingimenez.cromlech.world.Frozen;
import io.github.quentingimenez.cromlech.world.Mark;
import io.github.quentingimenez.cromlech.world.Scene;
import io.github.quentingimenez.cromlech.world.WorldPalette;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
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
 * Changes the world, and changes it back. A change is done at once, between two ticks, or by a {@link Job} which stops
 * its place meanwhile: nobody ever uses half of it. It is written on the disk before, so that a crash never leaves half
 * of it either.
 */
public final class Works {
    /** What happened to an order. */
    public enum Outcome {
        DONE,
        /** There is something to regret: the player has to confirm. */
        ASKED,
        /** Somebody is inside: done as soon as nobody is. */
        WAITING,
        /** It takes some time: the player is told how it goes on. There is no order yet. */
        STARTED
    }

    /**
     * @param chain
     *            when the player has to agree with several changes at once, all of them in order
     */
    public record Answer(Outcome outcome, @Nullable Order order, List<Step> chain) {
        Answer(Outcome outcome, @Nullable Order order) {
            this(outcome, order, List.of());
        }
    }

    /** One of several changes which go together. */
    public record Step(int number, Order.Kind kind) {
    }

    /**
     * @param steps
     *            what is left to do
     * @param done
     *            how many were done before
     */
    private record Together(List<Step> steps, int done) {
        Together next() {
            return new Together(steps.subList(1, steps.size()), done + 1);
        }

        /** Somebody else may have done the first ones meanwhile. */
        boolean endsWith(List<Step> fewer) {
            int more = steps.size() - fewer.size();
            return more >= 0 && steps.subList(more, steps.size()).equals(fewer);
        }
    }

    /** What the disk must have before an entry is closed. */
    record Done(Entry entry, ServerLevel level, Set<ChunkPos> chunks, Set<UUID> decorations) {
        static Done of(Saved saved, ServerLevel level, Set<ChunkPos> chunks) {
            Set<UUID> decorations = new HashSet<>();
            saved.decorations().forEach(decoration -> decorations.add(decoration.id()));
            if (saved.extras() != null)
                decorations.addAll(saved.extras().gone());
            return new Done(saved.entry(), level, chunks, decorations);
        }
    }

    record Saving(Done done, CompletableFuture<Missing> end) {
    }

    /** What the disk does not have: the chunks of the blocks and those of the entities are not in the same files. */
    record Missing(Set<ChunkPos> blocks, Set<ChunkPos> entities, AtomicBoolean project) {
        Missing() {
            this(ConcurrentHashMap.newKeySet(), ConcurrentHashMap.newKeySet(), new AtomicBoolean());
        }

        boolean isNothing() {
            return blocks.isEmpty() && entities.isEmpty() && !project.get();
        }
    }

    private static final int TICKS_PER_SECOND = 20;
    private static final long BYTES_PER_MEGABYTE = 1 << 20;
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
    /** Several changes which go together, when the player has to agree first. */
    private final Map<UUID, Together> askedTogether = new HashMap<>();
    /** What is left of them once the player agreed: the first one is under way. To stop between two breaks nothing. */
    private final Map<UUID, Together> chains = new HashMap<>();
    /** The large ones. Only the first one goes on. */
    final Deque<Job> jobs = new ArrayDeque<>();
    /** Done, but the disk does not have it yet. */
    final Map<Integer, Done> unsaved = new HashMap<>();
    final Map<Integer, Saving> saving = new HashMap<>();
    /** Those which the disk did not have and which were not there: the game may be about to write them. */
    final Map<Integer, Set<ChunkPos>> leaving = new HashMap<>();
    private long nextSave = 0;
    /** Cut by a crash, in the order they were done. */
    final List<Saved> cut = new ArrayList<>();
    /** Those of the first one. */
    private @Nullable Set<ChunkPos> cutChunks = null;

    public Works(Workshop workshop, MinecraftServer server) {
        this.workshop = workshop;
        this.server = server;
        this.history = new History(server.getWorldPath(LevelResource.ROOT).resolve("cromlech").resolve("history"),
                Limits.current().historyChanges(), Limits.current().historyMegabytes() * BYTES_PER_MEGABYTE);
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

    /** Who may ask for what, before anything is worked out. */
    private Request ask(ServerPlayer player, Order.Kind kind, @Nullable Integer number) throws Refusal {
        Actor actor = Actor.of(player);
        if (kind == Order.Kind.APPLY) {
            Project project = workshop.current(actor);
            this.checkMay(player, project, null);
            return new Request(kind, workshop.level(project), project, null);
        }
        Entry entry = this.find(player, number, kind == Order.Kind.REDO);
        this.checkMay(player, entry.before(), entry);
        if (entry.dataVersion() != version())
            throw new Refusal("other_game_version");
        return new Request(kind, workshop.level(entry.before()), entry.before(), entry);
    }

    /** Asked again before a large change starts: it was worked out for a while. */
    void checkMay(ServerPlayer player, Project project, @Nullable Entry entry) throws Refusal {
        Actor actor = Actor.of(player);
        if (entry == null)
            workshop.checkEdit(actor, project);
        else if (!entry.owner().equals(player.getUUID()) && !actor.canManage())
            throw new Refusal("not_yours", entry.ownerName());
    }

    /** The one with this number, or the last one of the player. */
    private Entry find(ServerPlayer player, @Nullable Integer number, boolean isUndone) throws Refusal {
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
        return entry;
    }

    /** Refuses what is too large for one tick: it has to be done by a job. */
    private Checked prepareAtOnce(Request request) throws Refusal {
        // A move changes twice what is chosen
        if (request.entry() != null && request.entry().size() > 2 * Workshop.LARGEST_AT_ONCE)
            throw new TooLarge("too_large", Workshop.LARGEST_AT_ONCE);
        try {
            Scene scene = new Scene(request.level());
            Order order = new Preparation(scene, history, server.registryAccess(), 2 * Workshop.LARGEST_AT_ONCE)
                    .prepare(request, Limits.current().atOnce(Workshop.LARGEST_AT_ONCE));
            if (order.chunks().stream().anyMatch(chunk -> Frozen.holds(order.level(), chunk.pack())))
                throw new Refusal("busy");
            return Checked.of(order, scene);
        } catch (RuntimeException defect) {
            Cromlech.LOGGER.error("What {} would change cannot be worked out", request.project().name(), defect);
            throw new Refusal("defect");
        }
    }

    private static int version() {
        return SharedConstants.getCurrentVersion().dataVersion().version();
    }

    void checkMayApply(ServerPlayer player) throws Refusal {
        if (!Actor.of(player).canApply())
            throw new Refusal("not_allowed");
        if (!cut.isEmpty())
            throw new Refusal("recovering");
    }

    /** Apart from the right to apply, which is enough to move. */
    static void checkMayCopy(ServerPlayer player, Request request) throws Refusal {
        String reason = request.reasonToCopy();
        if (reason != null && !Actor.of(player).canCopy())
            throw new Refusal(reason);
    }

    Order prepare(ServerPlayer player, Order.Kind kind, @Nullable Integer number) throws Refusal {
        this.checkMayApply(player);
        return this.prepareAtOnce(this.ask(player, kind, number)).order();
    }

    /** What applying would do, without doing it, or nothing when it is told later. The player only has to confirm. */
    public @Nullable Checked look(ServerPlayer player) throws Refusal {
        Request request = this.ask(player, Order.Kind.APPLY, null);
        try {
            return this.remember(player, this.prepareAtOnce(request));
        } catch (TooLarge large) {
            this.queue(player, request, Job.Goal.LOOK, null);
            return null;
        }
    }

    /** What is looked at can be confirmed, unless it would be refused then: the report tells it now. */
    private Checked remember(ServerPlayer player, Checked checked) {
        Actor actor = Actor.of(player);
        Order order = checked.order();
        askedTogether.remove(player.getUUID());
        if (!actor.canApply())
            return checked;
        try {
            checkMayCopy(player, new Request(order.kind(), order.level(), order.before(), null));
        } catch (Refusal refusal) {
            asked.remove(player.getUUID());
            return new Checked(order, refusal);
        }
        asked.put(player.getUUID(), order);
        return checked;
    }

    void tellReport(ServerPlayer player, Checked checked) {
        Windows.showReport(player, this.remember(player, checked));
    }

    public Answer request(ServerPlayer player, Order.Kind kind, @Nullable Integer number) throws Refusal {
        this.checkMayApply(player);
        Request request = this.ask(player, kind, number);
        List<Step> chain = request.entry() == null
                ? List.of()
                : this.chain(player, new Step(request.entry().number(), kind));
        this.forgetChain(player);
        return chain.size() > 1
                ? this.askTogether(player, new Together(chain, 0))
                : this.request(player, request, null);
    }

    // --- Several changes which go together

    /**
     * The change which is asked for is the last one. What the others did is not theirs to undo: it stays. The same
     * change may then go back and forth, to let an older one through.
     */
    private List<Step> chain(ServerPlayer player, Step asked) throws Refusal {
        Entry target = this.ask(player, asked.kind(), asked.number()).entry();
        boolean canManage = Actor.of(player).canManage();
        List<Chain.Link> links = history.all().stream()
                .filter(entry -> entry.before().dimension().equals(target.before().dimension())
                        && (canManage || entry.owner().equals(player.getUUID())))
                .map(Entry::link).toList();
        Set<Integer> undone = new HashSet<>();
        links.stream().filter(Chain.Link::isUndone).map(Chain.Link::number).forEach(undone::add);
        List<Step> steps = new ArrayList<>();
        for (int number : Chain.of(target.link(), links))
            if (undone.remove(number))
                steps.add(new Step(number, Order.Kind.REDO));
            else {
                undone.add(number);
                steps.add(new Step(number, Order.Kind.UNDO));
            }
        return steps;
    }

    /** What can be refused from the start is not refused in the middle. */
    private Answer askTogether(ServerPlayer player, Together together) throws Refusal {
        for (Step step : together.steps()) {
            Request now = this.ask(player, history.get(step.number()).back(), step.number());
            checkMayCopy(player, new Request(step.kind(), now.level(), now.project(), now.entry()));
        }
        this.giveUp(player);
        this.forgetChain(player);
        askedTogether.put(player.getUUID(), together);
        return new Answer(Outcome.ASKED, null, together.steps());
    }

    private void forgetChain(ServerPlayer player) {
        askedTogether.remove(player.getUUID());
        chains.remove(player.getUUID());
    }

    /** What the player agreed with, unless something else came at the same place since: they are asked again. */
    private Answer start(ServerPlayer player, Together agreed) throws Refusal {
        try {
            List<Step> steps = this.chain(player, agreed.steps().getLast());
            if (!agreed.endsWith(steps))
                return this.askTogether(player, new Together(steps, agreed.done()));
            chains.put(player.getUUID(), new Together(steps, agreed.done()));
            Step next = steps.getFirst();
            return this.request(player, this.ask(player, next.kind(), next.number()), null);
        } catch (Refusal refusal) {
            chains.remove(player.getUUID());
            tellStopped(player, agreed.done());
            throw refusal;
        }
    }

    /** Once the one before is over. When it was refused or given up, the rest is not done either. */
    private void goOn(UUID id) {
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        if (player == null) {
            chains.remove(id);
            return;
        }
        if (asked.containsKey(id) || waiting.containsKey(id) || this.isBusy(player))
            return;
        Together before = chains.remove(id);
        Entry now = history.get(before.steps().getFirst().number());
        if (now == null || now.back() == before.steps().getFirst().kind()) {
            tellStopped(player, before.done());
            return;
        }
        if (before.steps().size() == 1)
            return;
        try {
            Windows.showAnswer(player, this.start(player, before.next()));
        } catch (Refusal refusal) {
            player.sendSystemMessage(refusal.getReason().copy().withStyle(ChatFormatting.RED));
        }
    }

    private static Component stopped(int done) {
        return Component.translatable("cromlech.work.stopped", done);
    }

    private static void tellStopped(ServerPlayer player, int done) {
        if (done > 0)
            player.sendOverlayMessage(stopped(done));
    }

    // --- One change

    /**
     * @param told
     *            what the player agreed with
     */
    private Answer request(ServerPlayer player, Request request, @Nullable Order told) throws Refusal {
        checkMayCopy(player, request);
        Order order;
        try {
            order = this.prepareAtOnce(request).orRefuse();
        } catch (TooLarge large) {
            return this.queue(player, request, Job.Goal.CARRY_OUT, told);
        }
        boolean isAsTold = told != null && order.isAsTold(told);
        this.giveUp(player);
        if (request.kind() == Order.Kind.APPLY)
            workshop.checkShown(player, order.changes());
        if (this.mayStart(player, order, isAsTold)) {
            this.carryOut(player, order);
            return new Answer(Outcome.DONE, order);
        }
        return this.why(player, order);
    }

    /** It was not carried out. */
    private Answer why(ServerPlayer player, Order order) {
        return new Answer(asked.containsKey(player.getUUID()) ? Outcome.ASKED : Outcome.WAITING, order);
    }

    void tellWhy(ServerPlayer player, Order order) {
        Windows.showAnswer(player, this.why(player, order));
    }

    /** Whether nobody changed the project, or undid the same change, since a player asked for it. */
    boolean isStillAsked(Request request) {
        Entry entry = request.entry();
        return entry == null
                ? request.project().equals(ProjectStore.of(server).get(request.project().name()))
                : entry.equals(history.get(entry.number()));
    }

    /** One after the other: each of them stops a place for a while. */
    private Answer queue(ServerPlayer player, Request request, Job.Goal goal, @Nullable Order told) throws Refusal {
        ChangeSet<Content> shown = goal != Job.Goal.LOOK && request.kind() == Order.Kind.APPLY
                ? workshop.shown(player)
                : null;
        this.giveUp(player);
        if (jobs.stream().anyMatch(job -> job.isOf(player.getUUID())))
            throw new Refusal("still_working");
        jobs.add(new Job(this, server, player.getUUID(), request, goal, told, shown));
        return new Answer(Outcome.STARTED, null);
    }

    /** The player agrees with what they were told, and only with that. */
    public Answer confirm(ServerPlayer player) throws Refusal {
        Together together = askedTogether.remove(player.getUUID());
        if (together != null)
            return this.start(player, together);
        Order told = asked.get(player.getUUID());
        if (told == null)
            throw new Refusal("nothing_to_confirm");
        this.checkMayApply(player);
        if (told.kind() != Order.Kind.APPLY) {
            Together agreed = chains.getOrDefault(player.getUUID(),
                    new Together(List.of(new Step(told.number(), told.kind())), 0));
            List<Step> now = this.chain(player, agreed.steps().getLast());
            if (!agreed.endsWith(now))
                return this.askTogether(player, new Together(now, agreed.done()));
        }
        return this.request(player,
                this.ask(player, told.kind(), told.kind() == Order.Kind.APPLY ? null : (Integer) told.number()), told);
    }

    /**
     * Whether an order can be carried out now. Otherwise the player is asked, or it waits until nobody is inside.
     *
     * @param isAsTold
     *            whether the player knows what they may regret
     */
    boolean mayStart(ServerPlayer player, Order order, boolean isAsTold) throws Refusal {
        this.checkMayApply(player);
        if (!isAsTold && order.report().mustBeConfirmed()) {
            asked.put(player.getUUID(), order);
            return false;
        }
        List<ServerPlayer> inside = inside(order);
        if (inside.isEmpty())
            return true;
        waiting.put(player.getUUID(), order);
        tellWaiting(player, inside);
        return false;
    }

    void showAgain(ServerPlayer player, ChangeSet<Content> changes) throws Refusal {
        workshop.showAgain(player, changes);
    }

    void tellDone(ServerPlayer player, Order order) {
        Windows.showAnswer(player, new Answer(Outcome.DONE, order));
    }

    /** Whether the player has a question to answer. */
    public boolean isAsked(ServerPlayer player) {
        return asked.containsKey(player.getUUID()) || askedTogether.containsKey(player.getUUID());
    }

    /** Whether a large change of the player is under way, or waits for its turn. */
    public boolean isBusy(ServerPlayer player) {
        return jobs.stream().anyMatch(job -> job.isOf(player.getUUID()));
    }

    /** The answer to a question is no. What already waits still does. */
    public void decline(ServerPlayer player) {
        asked.remove(player.getUUID());
        Together together = askedTogether.remove(player.getUUID());
        if (together != null)
            tellStopped(player, together.done());
    }

    /** What became of it, or nothing when there was nothing to cancel. */
    public @Nullable Component cancel(ServerPlayer player) {
        Together question = askedTogether.get(player.getUUID());
        Together underWay = chains.get(player.getUUID());
        this.forgetChain(player);
        boolean wasGivenUp = this.giveUp(player);
        if (!wasGivenUp && question == null && underWay == null)
            return null;
        int done = question != null ? question.done() : underWay != null ? underWay.done() : 0;
        // What is being written goes to its end
        if (underWay != null && (!wasGivenUp || this.isBusy(player)))
            done++;
        return done > 0 ? stopped(done) : Component.translatable("cromlech.work.cancelled");
    }

    /** Only the change which is asked for, which waits or which is worked out. */
    private boolean giveUp(ServerPlayer player) {
        boolean wasAsked = asked.remove(player.getUUID()) != null;
        boolean wasWaiting = waiting.remove(player.getUUID()) != null;
        boolean wasStarted = jobs.removeIf(job -> job.isOf(player.getUUID()) && job.cancel());
        return wasAsked || wasWaiting || wasStarted;
    }

    public void leave(ServerPlayer player) {
        this.forgetChain(player);
        this.giveUp(player);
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

    /**
     * An order with its place in the history.
     *
     * @param old
     *            what the history knew before
     */
    record Numbered(Order order, Saved saved, @Nullable Entry old, Set<ChunkPos> chunks) {
        Writing writing() {
            return new Writing(order, saved.entry().step(), chunks);
        }
    }

    Numbered number(ServerPlayer player, Order prepared) {
        // A new one may have found its number long ago
        Order order = prepared.kind() == Order.Kind.APPLY ? prepared.numbered(history.nextNumber()) : prepared;
        Entry old = history.get(order.number());
        long now = System.currentTimeMillis();
        Set<ChunkPos> chunks = order.chunks();
        // The history may be older than the world: after a backup, or when somebody deleted it
        int step = Math.max(history.nextStep(),
                chunks.stream().mapToInt(chunk -> Mark.of(order.level().getChunk(chunk.x(), chunk.z()))).max().orElse(0)
                        + 1);
        Entry entry = old == null
                ? new Entry(order.number(), step, player.getUUID(), player.getPlainTextName(), now, false, version(),
                        order.before(), order.after(),
                        order.changes().changes().size() + order.changes().same().size()
                                + order.extras().rooms().size(),
                        order.space().footprint(), this.doneAt(order), List.of())
                : old.flipped(step, now);
        return new Numbered(order,
                new Saved(entry, order.changes(), order.decorations(), order.space(), order.extras()), old, chunks);
    }

    private List<Integer> doneAt(Order order) {
        return history.all().stream()
                .filter(entry -> !entry.isUndone() && entry.before().dimension().equals(order.before().dimension())
                        && entry.place().meets(order.space().footprint()))
                .map(Entry::number).toList();
    }

    /** All of it, now. */
    void carryOut(ServerPlayer player, Order order) throws Refusal {
        Numbered numbered = this.number(player, order);
        try {
            history.write(numbered.saved());
        } catch (IOException | RuntimeException exception) {
            throw this.cannotSave(numbered, exception);
        }
        Writing writing = numbered.writing();
        try {
            writing.advance(System.nanoTime() + Writing.FOREVER);
        } catch (RuntimeException failure) {
            throw this.putBack(numbered, writing, failure);
        }
        this.settle(numbered);
    }

    Refusal cannotSave(Numbered numbered, Exception exception) {
        Cromlech.LOGGER.error("The history cannot be written: nothing was changed", exception);
        history.drop(numbered.order().number(), numbered.old());
        return new Refusal("cannot_save");
    }

    Refusal putBack(Numbered numbered, Writing writing, RuntimeException failure) {
        Cromlech.LOGGER.error("The change failed: everything is put back", failure);
        writing.putBack();
        history.drop(numbered.order().number(), numbered.old());
        return new Refusal("failed");
    }

    /** The world is changed: the disk has to know it now. */
    void settle(Numbered numbered) {
        Order order = numbered.order();
        this.closeMenus(order.level());
        leaving.remove(order.number());
        history.settle(order.number());
        unsaved.put(order.number(), Done.of(numbered.saved(), order.level(), numbered.chunks()));
        this.follow(numbered.saved().entry());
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
        // It may be about the same place
        if (!cut.isEmpty() && jobs.isEmpty())
            this.finishCut();
        for (Map.Entry<UUID, Order> one : List.copyOf(waiting.entrySet()))
            this.tryAgain(one.getKey(), one.getValue());
        if (!jobs.isEmpty() && jobs.getFirst().tick())
            jobs.removeFirst();
        jobs.stream().skip(1).forEach(Job::tellItWaits);
        List.copyOf(chains.keySet()).forEach(this::goOn);
        // Its file may be about to change: it is closed later
        if (!jobs.isEmpty() && jobs.getFirst().isSavedOrWritten())
            return;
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
        // Its turn comes after the large ones
        if (order.chunks().stream().anyMatch(chunk -> Frozen.holds(order.level(), chunk.pack())))
            return;
        waiting.remove(id);
        try {
            this.checkMayApply(player);
            Request request = this.ask(player, order.kind(),
                    order.kind() == Order.Kind.APPLY ? null : (Integer) order.number());
            if (!request.project().equals(order.before()))
                throw new Refusal("changed_while_waiting");
            checkMayCopy(player, request);
            Order now;
            try {
                now = this.prepareAtOnce(request).orRefuse();
            } catch (TooLarge large) {
                this.queue(player, request, Job.Goal.CARRY_OUT_AFTER_WAITING, order);
                return;
            }
            if (!now.isAsTold(order))
                throw new Refusal("changed_while_waiting");
            this.carryOut(player, now);
            this.tellDone(player, now);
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
        LongSet toWrite = ((ChunkMapAccessor) done.level().getChunkSource().chunkMap).getPendingUnloads().keySet();
        for (ChunkPos chunk : missing.blocks()) {
            LevelChunk there = done.level().getChunkSource().getChunkNow(chunk.x(), chunk.z());
            if (there != null && Mark.of(there) >= done.entry().step())
                there.markUnsaved();
            // It is written after it goes away, much later when the server cannot keep up: every change would be
            // refused meanwhile, for nothing
            else if (!toWrite.contains(chunk.pack())
                    && (there != null || !leaving.computeIfAbsent(number, any -> new HashSet<>()).add(chunk)))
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
        for (Job job : jobs)
            try {
                job.finish();
            } catch (RuntimeException failure) {
                // The game saves the world after this
                Cromlech.LOGGER.error("A large change cannot be finished now: the next start does it", failure);
            }
        jobs.clear();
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
            cutChunks = null;
            return;
        }
        if (cutChunks == null)
            cutChunks = saved.chunks();
        Set<ChunkPos> chunks = cutChunks;
        boolean isLoaded = true;
        for (ChunkPos chunk : chunks) {
            level.getChunkSource().addTicketWithRadius(TicketType.PORTAL, chunk, RADIUS_WITH_ENTITIES);
            LevelChunk there = level.getChunkSource().getChunkNow(chunk.x(), chunk.z());
            isLoaded &= there != null && level.areEntitiesLoaded(chunk.pack());
        }
        if (!isLoaded)
            return;
        cutChunks = null;
        int written;
        try {
            written = finish(level, saved, chunks);
        } catch (RuntimeException failure) {
            // Thrown further, it would stop the server, and again at each start
            Cromlech.LOGGER.error("Entry {} of the history was cut by a crash and cannot be finished: the next start"
                    + " tries again", saved.entry().number(), failure);
            cut.removeFirst();
            return;
        }
        Cromlech.LOGGER.info("Entry {} of the history was cut by a crash: finished, {} blocks written",
                saved.entry().number(), written);
        cut.removeFirst();
        unsaved.put(saved.entry().number(), Done.of(saved, level, chunks));
        this.follow(saved.entry());
    }

    /** Writes what the disk did not have, and nothing else: somebody may have taken an item from the rest since. */
    private static int finish(ServerLevel level, Saved saved, Set<ChunkPos> chunks) {
        int step = saved.entry().step();
        boolean isMarked = saved.extras() != null;
        WorldPalette palette = new WorldPalette(level);
        CellSet written = new CellSet();
        Set<ChunkPos> known = new HashSet<>();
        for (ChunkPos chunk : chunks)
            if (Mark.of(level.getChunk(chunk.x(), chunk.z())) >= step)
                known.add(chunk);
        for (Map.Entry<Cell, ChangeSet.Change<Content>> one : saved.changes().changes().entrySet()) {
            Cell cell = one.getKey();
            ChangeSet.Change<Content> change = one.getValue();
            // The first versions left no mark. When both look the same, only what they hold could tell
            if (isMarked
                    ? known.contains(new ChunkPos(cell.x() >> 4, cell.z() >> 4))
                    : palette.matches(Content.read(level, Content.pos(cell)), change.after())
                            && !palette.matches(change.before(), change.after()))
                continue;
            change.after().write(level, Content.pos(cell));
            written.add(cell);
        }
        if (isMarked) {
            saved.extras().after().to(cell -> written.contains(cell) ? cell : null).put(level, chunks, written);
            for (UUID id : saved.extras().gone()) {
                Entity entity = level.getEntity(id);
                if (entity != null && Mark.of(entity) < step)
                    Decoration.takeAway(entity);
            }
        }
        Comparators.tell(level, Touched.of(saved.changes()).signals());
        saved.decorations().forEach(decoration -> decoration.recover(level, step, isMarked));
        for (ChunkPos chunk : chunks) {
            LevelChunk there = level.getChunk(chunk.x(), chunk.z());
            Mark.set(there, Math.max(step, Mark.of(there)));
        }
        return written.size();
    }
}
