/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.core;

import io.github.quentingimenez.cromlech.core.ChangeSet.Change;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * A world where each block has a number nobody sees: two stones are alike, but not the same one. What was done is kept
 * as the files of the history keep it.
 */
final class Village {
    /** Alike when they are of the same kind. */
    static final class Block {
        static final Block AIR = new Block("air", 0);
        final String kind;
        final int id;

        Block(String kind, int id) {
            this.kind = kind;
            this.id = id;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Block block && block.kind.equals(kind);
        }

        @Override
        public int hashCode() {
            return Objects.hash(kind);
        }

        @Override
        public String toString() {
            return kind + " " + id;
        }
    }

    /** One change, as its file tells it: the last step, and how each older one is different from the next. */
    private static final class Entry {
        private final int number;
        private final Footprint place;
        private final Set<Cell> rooms;
        private final List<Integer> steps = new ArrayList<>();
        private ChangeSet<Block> last;
        private List<Hops.Difference> older = List.of();

        private Entry(int number, int step, ChangeSet<Block> changes, Set<Cell> rooms) {
            this.number = number;
            this.rooms = rooms;
            this.place = footprint(changes, rooms);
            this.last = changes;
            steps.add(step);
        }

        private Hops hops(int which) {
            Hops hops = Hops.of(last, PALETTE);
            for (int i = steps.size() - 2; i >= which; i--)
                hops = older.get(steps.size() - 2 - i).before(hops);
            return hops;
        }
    }

    /** Each of the blocks which were copied is another one. */
    private static int ids = 0;

    static final Palette<Block> PALETTE = new Palette<>() {
        @Override
        public Block air() {
            return Block.AIR;
        }

        @Override
        public boolean isAir(Block block) {
            return block.equals(Block.AIR);
        }

        @Override
        public Block turned(Block block, Motion motion) {
            return block;
        }

        @Override
        public boolean matches(Block one, Block other) {
            return one.equals(other);
        }

        @Override
        public boolean holdsItems(Block block) {
            return false;
        }

        @Override
        public boolean canHold(Block block) {
            return block.kind.equals("chest");
        }

        @Override
        public Block emptied(Block block) {
            return this.isAir(block) ? block : new Block(block.kind, ++ids);
        }

        @Override
        public boolean isSameBlock(Block one, Block other) {
            return one.equals(other);
        }

        @Override
        public boolean canTakeFrom(Block block, Block other) {
            return block.equals(other);
        }

        @Override
        public boolean pushes(Block block) {
            return block.kind.equals("piston");
        }

        @Override
        public Block pushed(Block block) {
            return block;
        }

        @Override
        public Cell rest(Block block) {
            return null;
        }

        @Override
        public Block withDataOf(Block block, Block now) {
            return now;
        }
    };

    final Map<Cell, Block> blocks = new HashMap<>();
    /** Those which somebody mined and did not put again. */
    final List<Block> bag = new ArrayList<>();
    private final Map<Integer, Entry> entries = new TreeMap<>();
    private int steps = 0;
    /** The first files did not tell where a block took the place of one just like it. */
    boolean writesOldFiles = false;
    /** Where each block was, by its number, as somebody would write it down who watches it. */
    final Map<Integer, List<Trail.Stop>> watched = new HashMap<>();
    /** The last one which was at each place. */
    final Map<Cell, Block> lastAt = new HashMap<>();

    private static Footprint footprint(ChangeSet<Block> changes, Set<Cell> rooms) {
        List<Cell> cells = new ArrayList<>(changes.changes().keySet());
        cells.addAll(rooms);
        cells.addAll(changes.same().keySet());
        return new Space(List.of(cells)).footprint();
    }

    void build(Cell cell, String kind) {
        Block block = new Block(kind, ++ids);
        blocks.put(cell, block);
        this.watch(cell, block, 0);
    }

    Block get(Cell cell) {
        return blocks.getOrDefault(cell, Block.AIR);
    }

    void mine(Cell cell) {
        Block block = blocks.remove(cell);
        if (block != null)
            bag.add(block);
    }

    /** Puts one of those which were mined. */
    void place(Cell cell, int which) {
        if (!bag.isEmpty() && !blocks.containsKey(cell))
            blocks.put(cell, bag.remove(which % bag.size()));
    }

    private void watch(Cell cell, Block block, int number) {
        lastAt.put(cell, block);
        List<Trail.Stop> places = watched.computeIfAbsent(block.id, any -> new ArrayList<>());
        int size = places.size();
        if (size > 0 && places.getLast().place().equals(cell))
            return;
        if (size > 1 && places.getLast().number() == number && places.get(size - 2).place().equals(cell))
            places.removeLast();
        else
            places.add(new Trail.Stop(cell, number));
    }

    private void write(int number, ChangeSet<Block> changes) {
        for (Changes<Block> all : List.of(changes.changes(), changes.same()))
            for (Map.Entry<Cell, Change<Block>> one : all.entrySet()) {
                Block after = one.getValue().after();
                if (PALETTE.isAir(after))
                    blocks.remove(one.getKey());
                else
                    blocks.put(one.getKey(), after);
            }
        blocks.forEach((cell, block) -> this.watch(cell, block, number));
    }

    /** The number of the change, or 0 when nothing changes. */
    int apply(Set<Cell> chosen, Motion motion, boolean isCopy) {
        ChangeSet<Block> changes = Planner.plan(chosen, Cell.ZERO, motion, isCopy, PALETTE, this::get, null);
        if (changes.changes().isEmpty())
            return 0;
        Set<Cell> rooms = new HashSet<>(chosen);
        chosen.forEach(cell -> rooms.add(motion.apply(cell, Cell.ZERO)));
        rooms.removeIf(cell -> changes.changes().containsKey(cell) || blocks.containsKey(cell));
        Entry entry = new Entry(entries.size() + 1, ++steps,
                writesOldFiles ? new ChangeSet<>(changes.changes()) : changes, rooms);
        entries.put(entry.number, entry);
        this.write(entry.number, changes);
        return entry.number;
    }

    /** Undoes it, or does it again. Gives what does not come back. */
    List<Cell> flip(int number) {
        Entry entry = entries.get(number);
        WayBack<Block> back = new WayBack<>(entry.last, PALETTE, this::get, entry.rooms);
        List<Hops.Difference> older = new ArrayList<>();
        older.add(Hops.Difference.between(Hops.of(entry.last, PALETTE), Hops.of(back.changes(), PALETTE)));
        older.addAll(entry.older);
        entry.older = older;
        entry.last = back.changes();
        entry.steps.add(++steps);
        this.write(number, entry.last);
        return back.missing();
    }

    int count() {
        return entries.size();
    }

    int steps() {
        return steps;
    }

    List<Trail.Event> events() {
        Map<Integer, Trail.Event> events = new TreeMap<>();
        for (Entry entry : entries.values())
            for (int i = 0; i < entry.steps.size(); i++) {
                int which = i;
                events.put(entry.steps.get(i), new Trail.Event(entry.number, entry.steps.get(i), i == 0, entry.place,
                        () -> entry.hops(which)));
            }
        return new ArrayList<>(events.values());
    }

    /** Of each kind, those of the world and those of the bag. */
    Map<String, Integer> counts() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Iterable<Block> all : List.of(blocks.values(), bag))
            all.forEach(block -> counts.merge(block.kind, 1, Integer::sum));
        return counts;
    }

    /**
     * Whether one of them is in two places. An old file only tells this of what holds something: stones are all alike.
     */
    boolean isSomethingTwice() {
        Set<Integer> known = new HashSet<>();
        for (Iterable<Block> all : List.of(blocks.values(), bag))
            for (Block block : all)
                if ((!writesOldFiles || PALETTE.canHold(block)) && !known.add(block.id))
                    return true;
        return false;
    }
}
