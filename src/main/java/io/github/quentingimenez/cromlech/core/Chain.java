/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which changes go with one which is undone or done again. To undo only the first move of a building which moved twice
 * would put it back where it was at first, and leave it where it is now too.
 */
public final class Chain {
    /**
     * One change which was done, and maybe undone since.
     *
     * @param number
     *            grows with each new one
     * @param over
     *            those which were done at the same place when this one was made
     */
    public record Link(int number, boolean isUndone, Footprint place, Collection<Integer> over) {
    }

    private final List<Link> links;
    private final Map<Integer, Boolean> isDone = new HashMap<>();
    private final List<Integer> flips = new ArrayList<>();

    private Chain(Collection<Link> all) {
        this.links = all.stream().sorted(Comparator.comparingInt(Link::number)).toList();
        links.forEach(link -> isDone.put(link.number(), !link.isUndone()));
    }

    /**
     * What to undo or to do again, in this order. The last one is the one which is asked for. When some are left out,
     * as those of somebody else, the others may not fit: one of them may come twice then, to let another one through.
     */
    public static List<Integer> of(Link target, Collection<Link> all) {
        Chain chain = new Chain(all);
        if (target.isUndone())
            chain.redo(target);
        else
            chain.undo(target);
        return List.copyOf(chain.flips);
    }

    private void flip(Link link) {
        isDone.merge(link.number(), true, Boolean::logicalXor);
        flips.add(link.number());
    }

    private void undo(Link link) {
        if (!isDone.get(link.number()))
            return;
        this.undoWhatCameAfter(link);
        this.flip(link);
    }

    private void undoWhatCameAfter(Link link) {
        for (Link other : links.reversed())
            if (other.number() > link.number() && isDone.get(other.number()) && other.place().meets(link.place()))
                this.undo(other);
    }

    /** The place has to be as it was when this one was made. */
    private void redo(Link link) {
        if (isDone.get(link.number()))
            return;
        this.undoWhatCameAfter(link);
        Set<Integer> under = Set.copyOf(link.over());
        for (Link other : links) {
            boolean wasDone = under.contains(other.number());
            if (other.number() >= link.number() || isDone.get(other.number()) == wasDone
                    || !other.place().meets(link.place()))
                continue;
            if (wasDone)
                this.redo(other);
            else
                this.undo(other);
        }
        this.flip(link);
    }
}
