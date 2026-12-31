/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.core.ChangeSet;
import io.github.quentingimenez.cromlech.core.Space;
import io.github.quentingimenez.cromlech.operation.Refusal;
import io.github.quentingimenez.cromlech.project.Project;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.Decoration;
import io.github.quentingimenez.cromlech.world.Scene;
import io.github.quentingimenez.cromlech.world.WorldPalette;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/**
 * Everything a change of the world needs, worked out and not done yet.
 *
 * @param space
 *            where nobody may be: inside the outlines, also where nothing changes. A house without its floor would
 *            arrive around somebody and lock them in
 */
public record Order(Kind kind, int number, Project before, Project after, ServerLevel level, ChangeSet<Content> changes,
        List<Decoration> decorations, Space space, Extras extras, Report report, Touched touched) {
    public enum Kind {
        APPLY,
        UNDO,
        REDO
    }

    /** What a player agreed with is still what would be done. */
    boolean isLike(Order other) {
        WorldPalette palette = new WorldPalette(level);
        // A new change has no number of its own yet: somebody else may take it first
        return kind == other.kind && (kind == Kind.APPLY || number == other.number) && level == other.level
                && changes.isLike(other.changes, palette, kind != Kind.APPLY)
                && report.warnsLike(other.report, changes.reachOfMachines(palette));
    }

    /** Also with the same project, as it was when it was told. */
    boolean isAsTold(Order told) {
        return this.isLike(told) && before.equals(told.before);
    }

    /** Whether it can be done at all. */
    void check(Scene scene) throws Refusal {
        if (!report.bound().isEmpty()) {
            BlockPos pos = Content.pos(report.bound().getFirst());
            Content there = scene.read(report.bound().getFirst());
            throw new Refusal("bound_to_place", there.state().getBlock().getName(), pos.toShortString());
        }
        Contents.check(scene, this);
    }

    /** Somebody else may have taken its number while it was worked out. */
    Order numbered(int other) {
        return new Order(kind, other, before, after, level, changes, decorations, space, extras, report, touched);
    }

    /** Where something changes, or was: after a crash, the disk may still have it there. */
    Set<ChunkPos> chunks() {
        return Saved.chunks(touched.chunks(), decorations);
    }
}
