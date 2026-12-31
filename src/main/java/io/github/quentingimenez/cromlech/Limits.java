/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;

/**
 * What whoever runs the server allows, from {@code config/cromlech.properties}.
 *
 * @param largestSelection
 *            how many blocks a project may choose
 * @param historyChanges
 *            how many changes can be undone, those of all the players together
 * @param historyMegabytes
 *            how much room they may take on the disk. The last one is always kept
 */
public record Limits(int largestSelection, int historyChanges, int historyMegabytes) {
    public static final Limits DEFAULT = new Limits(1_000_000, 100, 500);
    /**
     * Above, a server would need too much memory. And what a crash cut is finished in one tick, while the game gives up
     * after a minute.
     */
    static final int MOST_BLOCKS = 2_000_000;
    static final int MOST_CHANGES = 1_000;
    static final int MOST_MEGABYTES = 1_000_000;
    private static final String SELECTION = "largest_selection";
    private static final String CHANGES = "history_changes";
    private static final String MEGABYTES = "history_megabytes";
    private static final String FILE = """
            # How many blocks a project may choose, air included. At most %d.
            # A million takes about 1 GB of memory for a moment.
            %s=%d

            # How many changes can be undone, those of all the players together, and how many megabytes
            # they may take on the disk. The oldest ones go away first, and the last one is always kept.
            %s=%d
            %s=%d
            """.formatted(MOST_BLOCKS, SELECTION, DEFAULT.largestSelection, CHANGES, DEFAULT.historyChanges, MEGABYTES,
            DEFAULT.historyMegabytes);

    private static Limits current = DEFAULT;

    public static Limits current() {
        return current;
    }

    /**
     * How large a project may be to be worked out in one tick.
     *
     * @param most
     *            whatever is allowed
     */
    public int atOnce(int most) {
        return Math.min(most, largestSelection);
    }

    static void initialize() {
        current = read(FabricLoader.getInstance().getConfigDir().resolve(Cromlech.MOD_ID + ".properties"));
    }

    /** What is missing or wrong is as it was at first: a mistake there must not stop the server. */
    static Limits read(Path file) {
        try {
            if (!Files.exists(file)) {
                Files.createDirectories(file.getParent());
                Files.writeString(file, FILE);
            }
            Properties values = new Properties();
            try (Reader reader = Files.newBufferedReader(file)) {
                values.load(reader);
            }
            return new Limits(number(values, SELECTION, DEFAULT.largestSelection, MOST_BLOCKS),
                    number(values, CHANGES, DEFAULT.historyChanges, MOST_CHANGES),
                    number(values, MEGABYTES, DEFAULT.historyMegabytes, MOST_MEGABYTES));
        } catch (IOException | IllegalArgumentException exception) {
            Cromlech.LOGGER.error("{} cannot be read: the usual limits are used", file, exception);
            return DEFAULT;
        }
    }

    private static int number(Properties values, String key, int usual, int most) {
        String value = values.getProperty(key, Integer.toString(usual)).strip();
        try {
            int number = Integer.parseInt(value);
            if (number >= 1 && number <= most)
                return number;
        } catch (NumberFormatException wrong) {
            // Told below
        }
        Cromlech.LOGGER.error("{}={} is not a number from 1 to {}: {} is used", key, value, most, usual);
        return usual;
    }
}
