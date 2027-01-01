/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.ChangeSet;
import io.github.quentingimenez.cromlech.core.Changes;
import io.github.quentingimenez.cromlech.world.Content;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.world.level.ChunkPos;

/**
 * What the last moment of a change needs to know of its blocks, without going through them all again.
 *
 * @param signals
 *            those which a comparator reads
 */
record Touched(Set<ChunkPos> chunks, List<Cell> signals) {
    static Touched of(ChangeSet<Content> changes) {
        return of(changes, changes);
    }

    /**
     * @param where
     *            what was done before: something else may be under way there, also where nothing changes any more
     */
    static Touched of(ChangeSet<Content> changes, ChangeSet<Content> where) {
        Set<ChunkPos> chunks = new HashSet<>();
        for (Changes<Content> all : List.of(changes.changes(), where.changes(), where.same()))
            all.visitBoxes((x, y, z) -> chunks.add(new ChunkPos(x >> 4, z >> 4)));
        List<Cell> signals = new ArrayList<>();
        changes.changes().visit((x, y, z, before, after) -> {
            if (before.state().hasAnalogOutputSignal() || after.state().hasAnalogOutputSignal())
                signals.add(new Cell(x, y, z));
        });
        return new Touched(chunks, signals);
    }

    static Set<ChunkPos> chunks(Set<Cell> cells) {
        Set<ChunkPos> chunks = new HashSet<>();
        cells.forEach(cell -> chunks.add(new ChunkPos(cell.x() >> 4, cell.z() >> 4)));
        return chunks;
    }
}
