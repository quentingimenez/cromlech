/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.apply;

import io.github.quentingimenez.cromlech.Cromlech;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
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
    static final int MOST_ENTRIES = 100;
    private static final Pattern NAME = Pattern.compile("(\\d{1,9})(\\.open)?\\.nbt");

    private final Path folder;
    private final Map<Integer, Entry> entries = new TreeMap<>();

    History(Path folder) {
        this.folder = folder;
        if (!Files.isDirectory(folder))
            return;
        try (Stream<Path> files = Files.list(folder)) {
            for (Path file : files.toList()) {
                Matcher name = NAME.matcher(file.getFileName().toString());
                if (name.matches())
                    this.readHeader(file, name.group(2) != null);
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

    /** One which a crash cut: it has to be finished, also with a newer game. */
    Saved readToFinish(int number, HolderLookup.Provider registries) throws IOException {
        return Saved.readToFinish(this.readTag(number), registries);
    }

    private CompoundTag readTag(int number) throws IOException {
        Path open = this.file(number, true);
        try {
            return NbtIo.readCompressed(Files.exists(open) ? open : this.file(number, false),
                    NbtAccounter.unlimitedHeap());
        } catch (RuntimeException broken) {
            throw new IOException("Not a file of the game", broken);
        }
    }

    /** Once this returns, the change can be finished whatever happens. */
    void write(Saved saved) throws IOException {
        Files.createDirectories(folder);
        Path file = this.file(saved.entry().number(), true);
        Path unfinished = folder.resolve(saved.entry().number() + ".tmp");
        try (OutputStream out = Files.newOutputStream(unfinished)) {
            NbtIo.writeCompressed(saved.write(), out);
        }
        try (FileChannel channel = FileChannel.open(unfinished, StandardOpenOption.WRITE)) {
            channel.force(true);
        }
        Files.move(unfinished, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        entries.put(saved.entry().number(), saved.entry());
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
        List<Integer> open = this.open();
        for (Entry entry : entries.values().stream().sorted(Comparator.comparingInt(Entry::step))
                .limit(Math.max(0, entries.size() - MOST_ENTRIES)).toList()) {
            if (open.contains(entry.number()))
                continue;
            Files.deleteIfExists(this.file(entry.number(), false));
            entries.remove(entry.number());
        }
    }

    /** The change did not happen: back to what was known before. */
    void drop(int number, @Nullable Entry before) {
        try {
            Files.deleteIfExists(this.file(number, true));
        } catch (IOException exception) {
            Cromlech.LOGGER.error("Entry {} of the history cannot be deleted", number, exception);
        }
        if (before == null)
            entries.remove(number);
        else
            entries.put(number, before);
    }
}
