/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LimitsTest {
    @TempDir
    private Path folder;

    private Limits read(String text) throws IOException {
        return Limits.read(Files.writeString(folder.resolve("cromlech.properties"), text));
    }

    @Test
    void theFileIsWrittenTheFirstTime() throws IOException {
        Path file = folder.resolve("config").resolve("cromlech.properties");
        assertEquals(Limits.DEFAULT, Limits.read(file));
        String written = Files.readString(file);
        assertTrue(written.contains("\nlargest_selection=1000000\n"), written);
        assertTrue(written.contains("\nhistory_changes=100\nhistory_megabytes=500\n"), written);
        Files.writeString(file, written.replace("1000000\n", "2000\n"));
        assertEquals(new Limits(2000, 100, 500), Limits.read(file));
    }

    @Test
    void whatItTellsIsUsed() throws IOException {
        assertEquals(new Limits(1, 2, 1),
                this.read("largest_selection=1\nhistory_changes=2\nhistory_megabytes = 1 \n"));
        assertEquals(new Limits(Limits.MOST_BLOCKS, Limits.MOST_CHANGES, Limits.MOST_MEGABYTES),
                this.read("largest_selection=10000000\nhistory_changes=1000\nhistory_megabytes=1000000"));
        assertEquals(new Limits(Limits.DEFAULT.largestSelection(), 100, 7), this.read("history_megabytes=7"));
    }

    @Test
    void aMistakeChangesNothingElse() throws IOException {
        for (String wrong : List.of("0", "-5", "10000001", "99999999999", "many", ""))
            assertEquals(new Limits(Limits.DEFAULT.largestSelection(), 100, 7),
                    this.read("largest_selection=" + wrong + "\nhistory_megabytes=7"), wrong);
    }

    @Test
    void aFileWhichCannotBeReadChangesNothing() throws IOException {
        assertEquals(Limits.DEFAULT, this.read("largest_selection=5\nhistory_megabytes=\\u00zz"));
        assertEquals(Limits.DEFAULT, Limits.read(folder));
    }

    /** A small limit counts for the small projects too, which are worked out in one tick. */
    @Test
    void aSmallLimitIsKeptAtOnceToo() {
        assertEquals(1000, new Limits(1000, 100, 500).atOnce(4096));
        assertEquals(4096, Limits.DEFAULT.atOnce(4096));
    }
}
