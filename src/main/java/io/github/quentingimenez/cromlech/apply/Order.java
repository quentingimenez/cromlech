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
import io.github.quentingimenez.cromlech.world.WorldPalette;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * Everything a change of the world needs, worked out and not done yet.
 *
 * @param space
 *            where nobody may be: inside the outlines, also where nothing changes. A house without its floor would
 *            arrive around somebody and lock them in
 */
public record Order(Kind kind, int number, Project before, Project after, ServerLevel level, ChangeSet<Content> changes,
        List<Decoration> decorations, Space space, Extras extras, Report report) {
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

    /** Whether it can be done at all. */
    public void check() throws Refusal {
        if (!report.bound().isEmpty()) {
            BlockPos pos = Content.pos(report.bound().getFirst());
            Content there = Content.read(level, pos);
            throw new Refusal("bound_to_place", there.state().getBlock().getName(), pos.toShortString());
        }
        Contents.check(this);
    }
}
