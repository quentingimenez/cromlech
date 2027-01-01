/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.Cromlech;
import io.github.quentingimenez.cromlech.core.Cell;
import io.github.quentingimenez.cromlech.core.Footprint;
import io.github.quentingimenez.cromlech.core.Hops;
import io.github.quentingimenez.cromlech.core.Trail;
import io.github.quentingimenez.cromlech.operation.TooLarge;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.jspecify.annotations.Nullable;

/**
 * Follows the blocks from one change to the next, in the files of the history. Only those which matter are read, and
 * only the last one is kept: a large one takes much room.
 */
final class Tracks {
    private final History history;
    /** As they were when it started. */
    private final List<Entry> entries;
    private final ResourceKey<Level> dimension;
    private long left;
    private boolean isTooLong = false;
    private @Nullable Entry last = null;
    /** Nothing when they cannot be read. */
    private @Nullable List<Hops> lastHops = null;

    /**
     * @param most
     *            how many blocks may be read: a file which takes too long stops the server
     */
    Tracks(History history, Collection<Entry> entries, ResourceKey<Level> dimension, long most) {
        this.history = history;
        this.entries = List.copyOf(entries);
        this.dimension = dimension;
        this.left = most;
    }

    /** Each time something was done, in order. */
    List<Trail.Event> events() {
        List<Trail.Event> events = new ArrayList<>();
        for (Entry entry : entries) {
            List<Integer> steps = entry.steps();
            for (int i = 0; i < steps.size(); i++) {
                int fromTheEnd = steps.size() - i;
                events.add(new Trail.Event(entry.number(), steps.get(i), i == 0 && entry.knowsItsStart(),
                        this.place(entry), () -> this.hops(entry, fromTheEnd)));
            }
        }
        events.sort(Comparator.comparingInt(Trail.Event::step));
        return events;
    }

    /** The first files did not tell it: they have to be read. */
    private @Nullable Footprint place(Entry entry) {
        if (!entry.before().dimension().equals(dimension))
            return Footprint.NOWHERE;
        return entry.place().equals(Footprint.NOWHERE) ? null : entry.place();
    }

    private @Nullable Hops hops(Entry entry, int fromTheEnd) {
        if (!entry.equals(last)) {
            last = entry;
            lastHops = this.read(entry);
        }
        // The first files did not tell the steps before the last one
        return lastHops == null || lastHops.size() < fromTheEnd ? null : lastHops.get(lastHops.size() - fromTheEnd);
    }

    private @Nullable List<Hops> read(Entry entry) {
        left -= entry.size();
        isTooLong |= left < 0;
        if (isTooLong)
            return null;
        try {
            return history.readHops(entry);
        } catch (IOException exception) {
            // The player is told less, and that is all
            Cromlech.LOGGER.warn("What entry {} of the history moved is not known", entry.number(), exception);
            return null;
        }
    }

    /** Which changes took these blocks away since the last step of this one, the one which took the most first. */
    List<Report.MovedOn> movedOn(Entry since, Collection<Cell> places) throws TooLarge {
        Map<Integer, Integer> counts = Trail.movedOn(places, since.step(), this.events());
        if (isTooLong)
            throw new TooLarge("too_large", left);
        return entries.stream().filter(entry -> counts.containsKey(entry.number()))
                .map(entry -> new Report.MovedOn(entry, counts.get(entry.number())))
                .sorted(Comparator.comparingInt(Report.MovedOn::count).reversed()).toList();
    }
}
