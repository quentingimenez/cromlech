/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.operation;

import io.github.quentingimenez.cromlech.Cromlech;
import io.github.quentingimenez.cromlech.Limits;
import io.github.quentingimenez.cromlech.apply.Works;
import io.github.quentingimenez.cromlech.core.ChangeSet;
import io.github.quentingimenez.cromlech.preview.Cover;
import io.github.quentingimenez.cromlech.preview.PreviewMode;
import io.github.quentingimenez.cromlech.preview.Previews;
import io.github.quentingimenez.cromlech.project.OutlineStyle;
import io.github.quentingimenez.cromlech.project.PlayerSettings;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.project.ProjectStore;
import io.github.quentingimenez.cromlech.tool.Carrying;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.Scene;
import io.github.quentingimenez.cromlech.world.WorldPalette;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Everything the mod can do, in one place. The commands, the wand, the menus and the programs call it, and it checks
 * the rights each time. Only for the thread of the server.
 */
public final class Workshop {
    /**
     * The most blocks, air included, which are worked out and changed at once. Larger ones are worked out beside the
     * server.
     */
    public static final int LARGEST_AT_ONCE = 4096;
    /** How long the server copies what is read beside it, at each tick. */
    private static final long NANOS_TO_COPY = 5_000_000;
    /** While the wheel turns, only the outlines follow: the blocks come once it rests. */
    private static final int TICKS_OF_REST = 5;
    private static final int TICKS_BETWEEN_REMINDERS = 20;
    private static final int MOST_PROJECTS = 100;
    private static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,32}");
    private static @Nullable Workshop current = null;

    private final MinecraftServer server;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Works works;

    private Workshop(MinecraftServer server) {
        this.server = server;
        this.works = new Works(this, server);
    }

    public static Workshop of(MinecraftServer server) {
        if (current == null || current.server != server)
            current = new Workshop(server);
        return current;
    }

    /** Changes the world with the projects. */
    public Works works() {
        return works;
    }

    public ProjectStore store() {
        return ProjectStore.of(server);
    }

    private Session session(UUID player) {
        return sessions.computeIfAbsent(player, id -> new Session());
    }

    // --- Projects

    /** The projects somebody may look at. */
    public List<Project> visibleTo(Actor actor) {
        return this.store().all().stream().filter(actor::canSee).toList();
    }

    public Project get(Actor actor, String name) throws Refusal {
        Project project = this.store().get(name);
        // The same answer for both: the names of the others are not told
        if (project == null || !actor.canSee(project))
            throw new Refusal("no_such_project", name);
        return project;
    }

    /** The one the player works on. */
    public Project current(Actor actor) throws Refusal {
        Optional<String> name = this.store().settings(actor.who().id()).project();
        if (name.isEmpty() || this.store().get(name.get()) == null)
            throw new Refusal("no_project");
        return this.get(actor, name.get());
    }

    public Project create(Actor actor, @Nullable String name, ResourceKey<Level> dimension) throws Refusal {
        if (!actor.canUse())
            throw new Refusal("not_allowed");
        if (this.store().all().stream().filter(project -> project.owner().equals(actor.who().id()))
                .count() >= MOST_PROJECTS)
            throw new Refusal("too_many_projects", MOST_PROJECTS);
        String chosen = name == null ? this.freeName() : name;
        if (!NAME.matcher(chosen).matches())
            throw new Refusal("bad_name");
        if (this.store().get(chosen) != null)
            throw new Refusal("name_taken", chosen);
        Project project = Project.empty(chosen, actor.who(), dimension);
        this.store().put(project);
        this.open(actor, chosen);
        return project;
    }

    private String freeName() {
        int number = 1;
        while (this.store().get("project-" + number) != null)
            number++;
        return "project-" + number;
    }

    /** Makes it the one the player works on, and shows it. */
    public Project open(Actor actor, String name) throws Refusal {
        Project project = this.get(actor, name);
        UUID player = actor.who().id();
        this.store().setSettings(player, this.store().settings(player).withProject(Optional.of(name)));
        Session session = this.session(player);
        session.mode = PreviewMode.BEFORE;
        session.shown = null;
        session.heldPoint = Session.NOTHING_HELD;
        this.setShown(player, true);
        if (server.getPlayerList().getPlayer(player) instanceof ServerPlayer online)
            Carrying.letGo(online);
        this.redraw(player);
        return project;
    }

    public void delete(Actor actor, String name) throws Refusal {
        Project project = this.get(actor, name);
        this.checkEdit(actor, project);
        List<ServerPlayer> watching = this.watching(name);
        this.store().remove(name);
        watching.forEach(Carrying::letGo);
        watching.forEach(player -> this.redraw(player.getUUID()));
    }

    public void checkEdit(Actor actor, Project project) throws Refusal {
        if (!actor.canEdit(project))
            throw new Refusal("not_yours", project.ownerName());
    }

    public Project edit(Actor actor, String name, Edit edit) throws Refusal {
        Project project = this.get(actor, name);
        this.checkEdit(actor, project);
        return this.replace(project, edit.apply(project), null, null);
    }

    /**
     * @param pushing
     *            who does it with the wheel, and goes on
     */
    private Project replace(Project project, Project changed, @Nullable Plan known, @Nullable ServerPlayer pushing) {
        if (changed.equals(project))
            return project;
        this.store().put(changed);
        for (ServerPlayer player : this.watching(project.name())) {
            Session session = this.session(player.getUUID());
            session.shown = null;
            if (player != pushing)
                Carrying.letGo(player);
            // The numbers change when one is added or removed
            if (session.heldPoint != Session.NOTHING_HELD && changed.points().size() != project.points().size())
                session.heldPoint = changed.points().indexOf(project.points().get(session.heldPoint));
            this.redraw(player.getUUID(), known, pushing);
        }
        return changed;
    }

    /** After the world changed: the project is where its building is, and nobody looks at a preview any more. */
    public void follow(Project from, Project to) {
        for (ServerPlayer player : this.watching(from.name())) {
            Carrying.letGo(player);
            this.session(player.getUUID()).mode = PreviewMode.BEFORE;
        }
        Project now = this.store().get(from.name());
        if (now == null || !now.isWhere(from) || from.equals(to))
            this.watching(from.name()).forEach(player -> this.redraw(player.getUUID()));
        else
            this.replace(now, now.movedTo(to), null, null);
    }

    /** What the player saw of the project as it is, or nothing when they only saw it before. */
    public @Nullable ChangeSet<Content> shown(ServerPlayer player) throws Refusal {
        if (this.isStudying(player))
            throw new Refusal("still_working");
        return this.session(player.getUUID()).shown;
    }

    /** What the player saw is what will be done: otherwise they see it again first. */
    public void checkShown(ServerPlayer player, ChangeSet<Content> changes) throws Refusal {
        ChangeSet<Content> shown = this.shown(player);
        if (shown != null && !shown.isLike(changes, new WorldPalette(player.level()), false))
            this.showAgain(player, changes);
    }

    /** The place changed since the player looked at it. */
    public void showAgain(ServerPlayer player, ChangeSet<Content> changes) throws Refusal {
        this.redraw(player.getUUID());
        this.session(player.getUUID()).shown = changes;
        throw new Refusal("changed_since_shown");
    }

    /** What a project would change, when it is small enough to know it at once. */
    public Plan plan(Project project) throws Refusal {
        try {
            return Plan.of(project, new Scene(this.level(project)), Limits.current().atOnce(LARGEST_AT_ONCE));
        } catch (RuntimeException defect) {
            // Every step of the wheel and every arrival of a player goes through here: a defect must not stop the
            // server
            Cromlech.LOGGER.error("What {} would change cannot be worked out", project.name(), defect);
            throw new Refusal("defect");
        }
    }

    public ServerLevel level(Project project) throws Refusal {
        ServerLevel level = server.getLevel(project.dimension());
        if (level == null)
            throw new Refusal("no_such_dimension", project.dimension().identifier().toString());
        return level;
    }

    /** Whether the player waits to see what would change. */
    public boolean isStudying(ServerPlayer player) {
        Session session = this.session(player.getUUID());
        return session.study != null && session.mode != PreviewMode.BEFORE;
    }

    // --- The wand

    /** Adds a point to the project of the player, who gets one when they have none. */
    public Project addPoint(ServerPlayer player, BlockPos pos) throws Refusal {
        Actor actor = Actor.of(player);
        Project project = this.currentOrNew(actor, player);
        this.setShown(player.getUUID(), true);
        return this.edit(actor, project.name(), Edit.addPoint(pos, player.level().dimension()));
    }

    private Project currentOrNew(Actor actor, ServerPlayer player) throws Refusal {
        Optional<String> name = this.store().settings(player.getUUID()).project();
        if (name.isEmpty() || this.store().get(name.get()) == null || !actor.canSee(this.store().get(name.get())))
            return this.create(actor, null, player.level().dimension());
        return this.current(actor);
    }

    /** From the box to the polygon, and back. */
    public Project changeShape(ServerPlayer player) throws Refusal {
        Actor actor = Actor.of(player);
        Project project = this.current(actor);
        this.setShown(player.getUUID(), true);
        return this.edit(actor, project.name(), Edit.otherShape());
    }

    /** Takes the point which is there, or puts down the one which is held. Gives its number, or 0 when it is put. */
    public int holdOrPut(ServerPlayer player, BlockPos pos) throws Refusal {
        Actor actor = Actor.of(player);
        Project project = this.current(actor);
        this.checkEdit(actor, project);
        Session session = this.session(player.getUUID());
        this.setShown(player.getUUID(), true);
        if (session.heldPoint == Session.NOTHING_HELD) {
            int index = project.points().indexOf(pos);
            if (index < 0)
                throw new Refusal("no_point_here");
            session.heldPoint = index;
            this.redraw(player.getUUID());
            return index + 1;
        }
        int held = session.heldPoint;
        Edit put = Edit.movePoint(held, pos, player.level().dimension());
        put.apply(project);
        session.heldPoint = Session.NOTHING_HELD;
        if (this.edit(actor, project.name(), put).equals(project))
            this.redraw(player.getUUID());
        return 0;
    }

    /** The project of the player, when it can be pushed around: it is theirs, and whole. */
    public Project checkMovable(ServerPlayer player) throws Refusal {
        Actor actor = Actor.of(player);
        Project project = this.current(actor);
        this.checkEdit(actor, project);
        this.checkWhole(player, project);
        return project;
    }

    /** Moves what the player sees: the frame before, the building after. */
    public Project push(ServerPlayer player, BlockPos by) throws Refusal {
        Actor actor = Actor.of(player);
        Project project = this.current(actor);
        this.checkEdit(actor, project);
        Edit edit = this.mode(player.getUUID()) == PreviewMode.BEFORE
                ? Edit.moveFrame(by)
                : Edit.move(by, project.isCopy());
        Project changed = edit.apply(project);
        // A refusal comes before any change: the preview would otherwise go back to before
        return this.replace(project, changed, this.checkWhole(player, changed), player);
    }

    /** What it would change, or nothing when it is large: then only its outlines are looked at. */
    private @Nullable Plan checkWhole(ServerPlayer player, Project project) throws Refusal {
        try {
            return this.plan(project);
        } catch (TooLarge large) {
            Sketch known = this.session(player.getUUID()).sketch;
            Sketch sketch = known == null ? null : known.on(project);
            if (sketch == null)
                throw new Refusal("still_working");
            sketch.check(this.level(project));
            return null;
        }
    }

    /** Undoes what was pushed. */
    public void putBack(ServerPlayer player, Project before) throws Refusal {
        this.edit(Actor.of(player), before.name(), Edit.putBack(before));
    }

    /** Takes a block in the selection when it is out, and the other way round. */
    public boolean toggleBlock(ServerPlayer player, BlockPos pos) throws Refusal {
        Actor actor = Actor.of(player);
        Project project = this.current(actor);
        Selection.Shape shape = this.shape(player, project);
        Scene scene = new Scene(this.level(project));
        // Reading a far place would load it
        if (!scene.level().isLoaded(pos))
            throw new NotLoaded(ChunkPos.containing(pos));
        boolean isIn = Selection.isChosen(project, shape, scene, pos);
        // Back to what the shape says: nothing to remember, and nothing to draw
        Edit forget = Edit.forgetBlock(pos);
        boolean isEnough = Selection.isChosen(forget.apply(project), shape, scene, pos) != isIn;
        this.edit(actor, project.name(), isEnough ? forget : Edit.chooseBlock(pos, !isIn));
        return !isIn;
    }

    private Selection.Shape shape(ServerPlayer player, Project project) throws Refusal {
        try {
            return Selection.of(project, new Scene(this.level(project)), Limits.current().atOnce(LARGEST_AT_ONCE))
                    .shape();
        } catch (TooLarge large) {
            Sketch known = this.session(player.getUUID()).sketch;
            if (known == null || !known.isShapeOf(project))
                throw new Refusal("still_working");
            return known.shape();
        }
    }

    // --- What each player sees

    private List<ServerPlayer> watching(String name) {
        return server.getPlayerList().getPlayers().stream()
                .filter(player -> this.store().settings(player.getUUID()).project().filter(name::equals).isPresent())
                .toList();
    }

    public PreviewMode mode(UUID player) {
        return this.session(player).mode;
    }

    public void look(ServerPlayer player, PreviewMode mode) throws Refusal {
        Project project = this.current(Actor.of(player));
        Plan plan = null;
        if (mode != PreviewMode.BEFORE) {
            // On foot, the game and the server would not agree about the ground
            if (!player.getAbilities().mayfly)
                throw new Refusal("needs_flight");
            if (!player.level().dimension().equals(project.dimension()))
                throw new Refusal("other_dimension", project.dimension().identifier().toString());
            plan = this.planOrNothing(project);
        }
        Session session = this.session(player.getUUID());
        session.mode = mode;
        this.setShown(player.getUUID(), true);
        this.redraw(player.getUUID(), plan, null);
    }

    private @Nullable Plan planOrNothing(Project project) throws Refusal {
        try {
            return this.plan(project);
        } catch (TooLarge large) {
            return null;
        }
    }

    public void hide(ServerPlayer player) {
        Carrying.letGo(player);
        Session session = this.session(player.getUUID());
        session.mode = PreviewMode.BEFORE;
        this.setShown(player.getUUID(), false);
        this.redraw(player.getUUID());
    }

    public void setOutline(ServerPlayer player, boolean isAfter, OutlineStyle style) {
        PlayerSettings settings = this.store().settings(player.getUUID());
        this.store().setSettings(player.getUUID(), settings.withOutline(isAfter, style));
        this.redraw(player.getUUID());
    }

    /** Saved with the world: the player finds it like that when they come back. */
    private void setShown(UUID player, boolean isShown) {
        PlayerSettings settings = this.store().settings(player);
        if (settings.isShown() != isShown)
            this.store().setSettings(player, settings.withShown(isShown));
    }

    /** Draws again what an online player sees. */
    public void redraw(UUID id) {
        this.redraw(id, null, null);
    }

    private void redraw(UUID id, @Nullable Plan known, @Nullable ServerPlayer pushing) {
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        if (player == null)
            return;
        Session session = this.session(id);
        session.stopStudy();
        PlayerSettings settings = this.store().settings(id);
        Project project = settings.project().map(this.store()::get).orElse(null);
        if (!settings.isShown() || project == null || !Actor.of(player).canSee(project)
                || !project.dimension().equals(player.level().dimension())) {
            // Otherwise the clicks of the wand would still be for a building which is not seen
            session.mode = PreviewMode.BEFORE;
            session.heldPoint = Session.NOTHING_HELD;
            session.missing = null;
            session.sketch = null;
            Previews.clear(player);
            return;
        }
        session.missing = null;
        try {
            this.show(player, project, Picture.of(known == null ? this.plan(project) : known, session.mode));
        } catch (TooLarge large) {
            this.study(player, project, pushing == player ? TICKS_OF_REST : 0);
        } catch (Refusal unfinished) {
            this.showUnfinished(player, project, unfinished);
        }
    }

    private void show(ServerPlayer player, Project project, Picture picture) {
        Session session = this.session(player.getUUID());
        session.sketch = picture.sketch();
        if (session.mode != PreviewMode.BEFORE)
            session.shown = picture.changes();
        Previews.show(player, project, picture.sketch(), picture.cover(), session.mode,
                this.store().settings(player.getUUID()), session.heldPoint);
    }

    /** Not enough points yet, for instance: they are drawn alone. */
    private void showUnfinished(ServerPlayer player, Project project, Refusal unfinished) {
        Session session = this.session(player.getUUID());
        Carrying.letGo(player);
        session.mode = PreviewMode.BEFORE;
        session.sketch = null;
        session.missing = unfinished instanceof NotLoaded far ? far.getChunk() : null;
        Previews.show(player, project, null, Cover.none(player.level()), session.mode,
                this.store().settings(player.getUUID()), session.heldPoint);
    }

    /** Works it out beside the server. Meanwhile, the player sees what is known already. */
    private void study(ServerPlayer player, Project project, int rest) {
        Session session = this.session(player.getUUID());
        PreviewMode mode = session.mode;
        session.sketch = session.sketch == null ? null : session.sketch.on(project);
        // Without the outlines, the blocks seen until now have nothing to do with the project any more
        Previews.show(player, project, session.sketch, session.sketch == null ? Cover.none(player.level()) : null, mode,
                this.store().settings(player.getUUID()), session.heldPoint);
        session.study = new Study<>(Study.LOOKS, player.level(), server.getTickCount() + rest, chunk -> {
        }, scene -> Picture.of(Plan.of(project, scene, Limits.current().largestSelection()), mode),
                picture -> this.show(player, project, picture), refusal -> {
                    // Asked for since: otherwise the points alone tell enough
                    if (mode != PreviewMode.BEFORE)
                        player.sendOverlayMessage(refusal.getReason().copy().withStyle(ChatFormatting.RED));
                    this.showUnfinished(player, project, refusal);
                });
    }

    /** Goes on with what is worked out beside the server. */
    public void tickStudies() {
        long deadline = System.nanoTime() + NANOS_TO_COPY;
        int now = server.getTickCount();
        for (Map.Entry<UUID, Session> one : List.copyOf(sessions.entrySet())) {
            Session session = one.getValue();
            Study<?> study = session.study;
            if (study == null)
                continue;
            ServerPlayer player = server.getPlayerList().getPlayer(one.getKey());
            // Nobody waits for it any more: it would keep a thread for ever
            if (player == null) {
                session.stopStudy();
                continue;
            }
            if (study.tick(now, deadline)) {
                // What it ended with may have started another one
                if (session.study == study)
                    session.study = null;
            } else if (study.age(now) % TICKS_BETWEEN_REMINDERS == TICKS_BETWEEN_REMINDERS / 2
                    && !Carrying.isCarrying(player))
                player.sendOverlayMessage(Component.translatable("cromlech.work.looking"));
        }
    }

    /** Once a second. */
    public void tick() {
        for (ServerPlayer player : server.getPlayerList().getPlayers())
            if (Previews.isCovered(player) && !player.getAbilities().mayfly) {
                Carrying.letGo(player);
                this.session(player.getUUID()).mode = PreviewMode.BEFORE;
                this.redraw(player.getUUID());
            } else if (this.isNear(player, this.session(player.getUUID()).missing))
                this.redraw(player.getUUID());
    }

    /** Working out a large project takes long: not before the place which was missing is there. */
    private boolean isNear(ServerPlayer player, @Nullable ChunkPos missing) {
        return missing != null && player.level().getChunkSource().getChunkNow(missing.x(), missing.z()) != null;
    }

    /** The player has another world around them: nothing drawn before is left. */
    public void arrive(ServerPlayer player) {
        Previews.forget(player);
        // The hotbar was sent again too
        Carrying.letGo(player);
        this.session(player.getUUID()).mode = PreviewMode.BEFORE;
        this.redraw(player.getUUID());
    }

    public void leave(ServerPlayer player) {
        this.session(player.getUUID()).stopStudy();
        Previews.forget(player);
        works.leave(player);
        sessions.remove(player.getUUID());
    }
}
