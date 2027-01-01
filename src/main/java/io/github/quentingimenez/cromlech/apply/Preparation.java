/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.Cromlech;
import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.CellSet;
import io.github.quentingimenez.cromlech.core.ChangeSet;
import io.github.quentingimenez.cromlech.core.Changes;
import io.github.quentingimenez.cromlech.core.Hops;
import io.github.quentingimenez.cromlech.core.Motion;
import io.github.quentingimenez.cromlech.core.Space;
import io.github.quentingimenez.cromlech.core.WayBack;
import io.github.quentingimenez.cromlech.operation.Plan;
import io.github.quentingimenez.cromlech.operation.Refusal;
import io.github.quentingimenez.cromlech.operation.Selection;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.Decoration;
import io.github.quentingimenez.cromlech.world.Pending;
import io.github.quentingimenez.cromlech.world.Scene;
import io.github.quentingimenez.cromlech.world.WorldPalette;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;

/** Works out everything a change needs. The world is only read through the scene, or by the server when it is asked. */
final class Preparation {
    /** Whether a block next to those which change would hold depends on it. */
    private static final int NEXT = 1;

    private final Scene scene;
    private final History history;
    private final HolderLookup.Provider registries;
    private final ServerLevel level;
    private final WorldPalette palette;
    private final long mostToRead;

    /**
     * @param mostToRead
     *            how many blocks of other changes: it is refused as too large when it needs more
     */
    Preparation(Scene scene, History history, HolderLookup.Provider registries, long mostToRead) {
        this.scene = scene;
        this.history = history;
        this.registries = registries;
        this.mostToRead = mostToRead;
        this.level = scene.level();
        this.palette = new WorldPalette(level);
    }

    Order prepare(Request request, int largestVolume) throws Refusal {
        Entry entry = request.entry();
        if (entry == null)
            return this.apply(request.project(), largestVolume);
        return this.back(request.kind(), entry);
    }

    // --- To apply

    private Order apply(Project project, int largestVolume) throws Refusal {
        Plan plan = Plan.of(project, scene, largestVolume);
        ChangeSet<Content> changes = plan.changes();
        if (changes.changes().isEmpty())
            throw new Refusal("nothing_to_change");
        Set<Cell> chosen = plan.selection().cells();
        Set<Cell> changed = changes.changes().keySet();
        Motion motion = project.motion();
        AABB around = Content.box(chosen);
        Set<ChunkPos> chosenChunks = Touched.chunks(chosen);
        Touched touched = Touched.of(changes);
        Set<Cell> rooms = this.rooms(plan);
        Space space = space(plan);
        Project after = plan.projectAfter();
        Report.Blocks blocks = Report.blocks(scene, changes, space);
        return scene.ask(() -> {
            List<Entity> entities = Decoration.find(level, around, chosen);
            List<Decoration> decorations = project.isCopy()
                    ? Decoration.copied(level, entities, plan.pivot(), motion)
                    : Decoration.moved(level, entities, plan.pivot(), motion);
            Set<Entity> moved = project.isCopy() ? Set.of() : Set.copyOf(entities);
            this.checkEntities(touched, decorations);
            Pending pending = Pending.of(level, chosenChunks, chosen).to(cell -> {
                Cell to = motion.apply(cell, plan.pivot());
                return changed.contains(to) ? to : null;
            }).turned(motion);
            return new Order(Order.Kind.APPLY, history.nextNumber(), project, after, level, changes, decorations, space,
                    new Extras(rooms, Pending.of(level, touched.chunks(), changed), pending, List.of(), List.of()),
                    Report.of(level, blocks, decorations, moved, space, Report.Since.NOTHING), touched);
        });
    }

    /** Where nothing is, before and after, and where nobody expects to find something later. */
    private Set<Cell> rooms(Plan plan) {
        Changes<Content> changes = plan.changes().changes();
        Project project = plan.project();
        CellSet rooms = new CellSet();
        for (Cell cell : plan.selection().cells()) {
            Cell to = project.motion().apply(cell, plan.pivot());
            for (Cell place : project.isCopy() ? List.of(to) : List.of(cell, to))
                if (!changes.containsKey(place) && this.isOpen(place))
                    rooms.add(place);
        }
        return rooms;
    }

    private boolean isOpen(Cell cell) {
        return palette.isOpen(scene.read(cell));
    }

    private static Space space(Plan plan) {
        Project project = plan.project();
        Set<Cell> from = plan.selection().cells();
        CellSet to = new CellSet();
        from.forEach(cell -> to.add(project.motion().apply(cell, plan.pivot())));
        // Under the building, where the ground holds it up
        CellSet ground = new CellSet();
        for (Cell cell : plan.changes().changes().keySet())
            if (!from.contains(cell) && !to.contains(cell))
                ground.add(cell);
        // What is copied stays as it is
        Space space = new Space(project.isCopy() ? List.of(to, ground) : List.of(from, to, ground));
        // Not on the thread of the server, which needs it later
        space.footprint();
        return space;
    }

    // --- To go back

    private Order back(Order.Kind kind, Entry entry) throws Refusal {
        Saved saved;
        try {
            saved = history.read(entry.number(), registries);
        } catch (IOException exception) {
            Cromlech.LOGGER.error("Entry {} of the history cannot be read", entry.number(), exception);
            throw new Refusal("cannot_read");
        }
        Extras old = saved.extras() == null ? Extras.NONE : saved.extras();
        this.prepare(saved.changes().changes().keySet());
        this.prepare(saved.changes().same().keySet());
        this.prepare(old.rooms());
        WayBack<Content> wayBack = new WayBack<>(saved.changes(), palette, scene::read, old.rooms());
        ChangeSet<Content> back = wayBack.changes();
        List<Cell> missing = wayBack.missing();
        List<Report.MovedOn> movedOn = missing.isEmpty() ? List.of() : this.movedOn(entry, missing);
        List<Hops.Difference> past = new ArrayList<>();
        past.add(Hops.Difference.between(Hops.of(saved.changes(), palette), Hops.of(back, palette)));
        past.addAll(old.past().subList(0, Math.min(old.past().size(), Entry.MOST_STEPS)));
        // What is only missing is told apart, and what stays where it is needs no warning
        Set<Cell> gone = new CellSet();
        gone.addAll(missing);
        List<Cell> changedSince = saved.changes().changedSince(palette, scene::read).stream().filter(
                cell -> back.changes().containsKey(cell) && !(gone.contains(cell) && palette.isAir(scene.read(cell))))
                .toList();
        List<Cell> filled = old.rooms().stream().filter(cell -> !back.changes().containsKey(cell) && !this.isOpen(cell))
                .toList();
        Map<Cell, Cell> containers = new HashMap<>();
        back.changes().forEach((cell, change) -> {
            if (change.from() != null && palette.isContainer(change.after()))
                containers.put(change.from(), cell);
        });
        Touched touched = Touched.of(back, saved.changes());
        Report.Blocks blocks = Report.blocks(scene, back, saved.space());
        return scene.ask(() -> {
            this.checkEntities(touched, saved.decorations());
            // As they are now, and not as they were: the file is what a crash leaves
            List<Decoration> decorations = new ArrayList<>();
            List<UUID> goneDecorations = new ArrayList<>();
            List<Cell> staying = new ArrayList<>();
            for (Decoration decoration : saved.decorations()) {
                Entity entity = level.getEntity(decoration.id());
                Decoration undone = decoration.undone();
                // Not taken away under whoever climbed in since: it stays, as it does when a building moves
                if (entity != null && (entity.isVehicle() || entity.isPassenger() || undone.hangsElsewhere(entity))) {
                    staying.add(Content.cell(entity.blockPosition()));
                    continue;
                }
                // It may have rolled far away since
                if (entity != null)
                    scene.hold(entity.chunkPosition());
                Decoration there = undone.now(level);
                if (there == null)
                    goneDecorations.add(decoration.id());
                else
                    decorations.add(there);
            }
            Set<Entity> moved = new HashSet<>();
            for (Decoration decoration : decorations) {
                Entity entity = level.getEntity(decoration.id());
                if (entity != null)
                    moved.add(entity);
            }
            Extras extras = new Extras(old.rooms(), Pending.of(level, touched.chunks(), back.changes().keySet()),
                    this.pendingBack(containers, old.before(), back.changes().keySet()), goneDecorations, past);
            List<Cell> left = Stream.concat(filled.stream(), staying.stream()).toList();
            return new Order(kind, entry.number(), entry.before(), entry.after(), level, back, decorations,
                    saved.space(), extras, Report.of(level, blocks, decorations, moved, saved.space(),
                            new Report.Since(changedSince, missing, movedOn, left)),
                    touched);
        });
    }

    /** Somebody else may have moved the building further: it is there, and the player wants to know. */
    private List<Report.MovedOn> movedOn(Entry entry, List<Cell> missing) throws Refusal {
        List<Entry> entries = scene.ask(() -> List.copyOf(history.all()));
        return new Tracks(history, entries, entry.before().dimension(), mostToRead).movedOn(entry, missing);
    }

    /** Asked for once for all of them. */
    private void prepare(Set<Cell> cells) throws Refusal {
        if (cells.isEmpty())
            return;
        AABB around = Content.box(cells);
        Selection.prepare(scene, cells.stream().map(Cell::column).distinct().toList(), NEXT, (int) around.minY - NEXT,
                (int) around.maxY + NEXT);
    }

    /**
     * Things go on as they were, but for those which come back with what they hold now: a dropper which dropped its
     * item meanwhile would drop another one.
     *
     * @param containers
     *            from where they are to where they come back
     */
    private Pending pendingBack(Map<Cell, Cell> containers, Pending before, Set<Cell> changed) {
        Set<Cell> comeBack = Set.copyOf(containers.values());
        return before.to(cell -> comeBack.contains(cell) || !changed.contains(cell) ? null : cell)
                .and(Pending.of(level, Touched.chunks(containers.keySet()), containers.keySet()).to(containers::get));
    }

    /** The game reads them a little after the blocks: until then a frame seems to be gone. */
    private void checkEntities(Touched touched, List<Decoration> decorations) throws Refusal {
        Set<ChunkPos> chunks = Saved.places(touched.chunks(), decorations);
        Selection.checkChunks(chunks, level);
        for (ChunkPos chunk : chunks)
            if (!level.areEntitiesLoaded(chunk.pack()))
                throw new Refusal("not_loaded");
    }
}
