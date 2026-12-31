/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech.project;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SafeFileTest {
    @TempDir
    Path folder;

    private List<String> files() throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files.map(file -> file.getFileName().toString()).toList();
        }
    }

    @Test
    void theFileIsAlone() throws IOException {
        SafeFile.write(new CompoundTag(), folder.resolve("1.nbt"));
        assertEquals(List.of("1.nbt"), this.files());
    }

    /** Half of a large file on a full disk would leave no room for the world. */
    @Test
    void nothingIsLeftOfAFileWhichCannotBeWritten() throws IOException {
        // Something which a file cannot take the place of
        Files.createDirectories(folder.resolve("1.nbt").resolve("inside"));
        assertThrows(IOException.class, () -> SafeFile.write(new CompoundTag(), folder.resolve("1.nbt")));
        assertEquals(List.of("1.nbt"), this.files());
    }
}
