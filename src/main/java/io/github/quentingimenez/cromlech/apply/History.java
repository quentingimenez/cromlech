/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.Cromlech;
import io.github.quentingimenez.cromlech.core.Hops;
import io.github.quentingimenez.cromlech.project.SafeFile;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.visitors.CollectFields;
import net.minecraft.nbt.visitors.FieldSelector;
import org.jspecify.annotations.Nullable;

/**
 * What was applied, one file each. A file is written before the world changes, and stays open until the disk has the
 * whole change: one which is still open when the server starts was cut by a crash.
 */
public final class History {
    private static final String ASIDE = ".aside";
    private static final Pattern NAME = Pattern.compile("(\\d{1,9})(\\.open)?\\.nbt");

    private final Path folder;
    private final int mostEntries;
    private final long mostBytes;
    private final Map<Integer, Entry> entries = new TreeMap<>();

    /**
     * @param mostBytes
     *            how much room it may take
     */
    History(Path folder, int mostEntries, long mostBytes) {
        this.folder = folder;
        this.mostEntries = mostEntries;
        this.mostBytes = mostBytes;
        if (!Files.isDirectory(folder))
            return;
        try (Stream<Path> files = Files.list(folder)) {
            for (Path file : files.toList()) {
                Matcher name = NAME.matcher(file.getFileName().toString());
                if (name.matches())
                    this.readHeader(file, name.group(2) != null);
                // A crash cut the change it was kept for: the open file is enough to finish it
                else if (file.getFileName().toString().endsWith(ASIDE))
                    Files.delete(file);
            }
        } catch (IOException exception) {
            Cromlech.LOGGER.error("The history cannot be read", exception);
        }
    }

    private void readHeader(Path file, boolean isOpen) {
        try {
            CollectFields fields = new CollectFields(new FieldSelector(CompoundTag.TYPE, Saved.HEADER));
            NbtIo.parseCompressed(file, fields, NbtAccounter.unlimitedHeap());
            Entry entry = ((CompoundTag) fields.getResult()).read(Saved.HEADER, Entry.CODEC).orElseThrow();
            // The open one is the newest of the two
            if (isOpen || !entries.containsKey(entry.number()))
                entries.put(entry.number(), entry);
        } catch (IOException | RuntimeException broken) {
            Cromlech.LOGGER.error("{} is not an entry of the history: left alone", file, broken);
        }
    }

    public Collection<Entry> all() {
        return Collections.unmodifiableCollection(entries.values());
    }

    public @Nullable Entry get(int number) {
        return entries.get(number);
    }

    int nextNumber() {
        int number = entries.keySet().stream().mapToInt(one -> one).max().orElse(0) + 1;
        // Nothing is written over a file which cannot be read
        while (Files.exists(this.file(number, true)) || Files.exists(this.file(number, false)))
            number++;
        return number;
    }

    int nextStep() {
        return entries.values().stream().mapToInt(Entry::step).max().orElse(0) + 1;
    }

    private Path file(int number, boolean isOpen) {
        return folder.resolve(number + (isOpen ? ".open.nbt" : ".nbt"));
    }

    /** Those the disk may not have, the oldest first. */
    List<Integer> open() {
        List<Entry> open = new ArrayList<>(entries.values());
        open.removeIf(entry -> !Files.exists(this.file(entry.number(), true)));
        open.sort(Comparator.comparingInt(Entry::step));
        return open.stream().map(Entry::number).toList();
    }

    Saved read(int number, HolderLookup.Provider registries) throws IOException {
        return Saved.read(this.readTag(number), registries);
    }

    /**
     * What each step of this change did to the blocks, the first one first.
     *
     * @param known
     *            the change as it was when it was asked for: its file may be about a later step since
     */
    List<Hops> readHops(Entry known) throws IOException {
        CollectFields fields = new CollectFields(Saved.FOR_HOPS);
        CompoundTag tag;
        try {
            NbtIo.parseCompressed(this.current(known.number()), fields, NbtAccounter.unlimitedHeap());
            tag = (CompoundTag) fields.getResult();
        } catch (RuntimeException broken) {
            throw new IOException("Not a file of the game", broken);
        }
        if (tag == null || !tag.read(Saved.HEADER, Entry.CODEC).equals(Optional.of(known)))
            throw new IOException("It changed meanwhile");
        return Saved.readHops(tag);
    }

    /** One which a crash cut: it has to be finished, also with a newer game. */
    Saved readToFinish(int number, HolderLookup.Provider registries) throws IOException {
        return Saved.readToFinish(this.readTag(number), registries);
    }

    private CompoundTag readTag(int number) throws IOException {
        try {
            return NbtIo.readCompressed(this.current(number), NbtAccounter.unlimitedHeap());
        } catch (RuntimeException broken) {
            throw new IOException("Not a file of the game", broken);
        }
    }

    private Path current(int number) {
        Path open = this.file(number, true);
        return Files.exists(open) ? open : this.file(number, false);
    }

    private Path aside(int number) {
        return folder.resolve(number + ASIDE);
    }

    /** Once this returns, the change can be finished whatever happens. */
    void write(Saved saved) throws IOException {
        this.writeFile(saved);
        this.put(saved.entry());
    }

    /** The part which does not need the thread of the server. */
    void writeFile(Saved saved) throws IOException {
        Files.createDirectories(folder);
        int number = saved.entry().number();
        Path open = this.file(number, true);
        // The disk may still need what this file tells: it comes back if the change fails
        if (Files.exists(open))
            Files.copy(open, this.aside(number), StandardCopyOption.REPLACE_EXISTING);
        else
            Files.deleteIfExists(this.aside(number));
        SafeFile.write(saved.write(), open);
    }

    void put(Entry entry) {
        entries.put(entry.number(), entry);
    }

    /** The change happened: what was before it is not needed any more. */
    void settle(int number) {
        try {
            Files.deleteIfExists(this.aside(number));
        } catch (IOException exception) {
            Cromlech.LOGGER.warn("An old file of entry {} of the history cannot be deleted", number, exception);
        }
    }

    /** The disk has the whole change. */
    void close(int number) throws IOException {
        Path open = this.file(number, true);
        if (Files.exists(open))
            Files.move(open, this.file(number, false), StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        this.forgetOldest();
    }

    private void forgetOldest() throws IOException {
        int kept = 0;
        long bytes = 0;
        for (Entry entry : entries.values().stream().sorted(Comparator.comparingInt(Entry::step).reversed()).toList()) {
            Path file = this.file(entry.number(), false);
            bytes += Files.exists(file) ? Files.size(file) : 0;
            kept++;
            // The last one is always kept, and those the disk may not have too
            if (kept == 1 || kept <= mostEntries && bytes <= mostBytes || Files.exists(this.file(entry.number(), true)))
                continue;
            Files.deleteIfExists(file);
            entries.remove(entry.number());
        }
    }

    /** The change did not happen: back to what was known before. */
    void drop(int number, @Nullable Entry before) {
        try {
            if (Files.exists(this.aside(number)))
                Files.move(this.aside(number), this.file(number, true), StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            else
                Files.deleteIfExists(this.file(number, true));
        } catch (IOException exception) {
            Cromlech.LOGGER.error("Entry {} of the history cannot be put back", number, exception);
        }
        if (before == null)
            entries.remove(number);
        else
            entries.put(number, before);
    }
}
