/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.ChangeSet;
import io.github.quentingimenez.cromlech.world.Comparators;
import io.github.quentingimenez.cromlech.world.Content;
import io.github.quentingimenez.cromlech.world.Decoration;
import io.github.quentingimenez.cromlech.world.Frozen;
import io.github.quentingimenez.cromlech.world.Mark;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;

/**
 * Puts the blocks of an order in the world, at once or little by little. The chunks are only marked with the last ones:
 * until then, a crash has all of them written again from the file of the history.
 */
final class Writing {
    /** To look at the clock costs as much as some blocks. */
    private static final int BLOCKS_BETWEEN_LOOKS = 32;
    /** Added to the time it is: later than anything. */
    static final long FOREVER = Long.MAX_VALUE / 2;

    private final Order order;
    private final ServerLevel level;
    private final int step;
    private final Set<ChunkPos> chunks;
    private final Iterator<Map.Entry<Cell, ChangeSet.Change<Content>>> left;
    private final List<Decoration> taken = new ArrayList<>();
    private boolean isStarted = false;
    private int count = 0;

    Writing(Order order, int step, Set<ChunkPos> chunks) {
        this.order = order;
        this.level = order.level();
        this.step = step;
        this.chunks = chunks;
        this.left = order.changes().changes().entrySet().iterator();
    }

    /** From 0 to 1. */
    double progress() {
        return count / (double) Math.max(1, order.changes().changes().size());
    }

    /** Writes until it is late. Whether everything is there. */
    boolean advance(long deadline) {
        Frozen.write(() -> {
            if (!isStarted)
                this.takeDecorations();
            isStarted = true;
            do {
                for (int i = 0; i < BLOCKS_BETWEEN_LOOKS && left.hasNext(); i++) {
                    Map.Entry<Cell, ChangeSet.Change<Content>> one = left.next();
                    one.getValue().after().write(level, Content.pos(one.getKey()));
                    count++;
                }
            } while (left.hasNext() && System.nanoTime() - deadline < 0);
            if (!left.hasNext())
                this.finish();
        });
        return !left.hasNext();
    }

    private void takeDecorations() {
        for (Decoration decoration : order.decorations()) {
            Decoration there = decoration.take(level);
            if (there != null)
                taken.add(there);
        }
    }

    private void finish() {
        order.extras().after().put(level, order.touched().chunks(), order.changes().changes().keySet());
        Comparators.tell(level, order.touched().signals());
        taken.forEach(decoration -> decoration.put(level, step));
        chunks.forEach(chunk -> Mark.set(level.getChunk(chunk.x(), chunk.z()), step));
    }

    /** Whatever was done already. */
    void putBack() {
        Frozen.write(() -> {
            for (Decoration decoration : taken) {
                Entity moved = level.getEntity(decoration.id());
                if (moved != null)
                    Decoration.takeAway(moved);
            }
            order.changes().changes().forEach((cell, change) -> change.before().write(level, Content.pos(cell)));
            order.extras().before().put(level, order.touched().chunks(), order.changes().changes().keySet());
            Comparators.tell(level, order.touched().signals());
            taken.forEach(decoration -> decoration.putBack(level));
        });
    }
}
