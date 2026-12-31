/*
  Cromlech, under the MIT License: see the LICENSE file.
*/
package io.github.quentingimenez.cromlech;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class TextsTest {
    private static final Path LANGUAGES = Path.of("src/main/resources/data/cromlech/lang");
    private static final Map<Pattern, String> USES = Map.of(
            Pattern.compile("new\\s+(?:Refusal|TooLarge)\\(\\s*\"([a-z_.]+)\"\\s*[,)]"), "cromlech.refusal.",
            Pattern.compile("(?<![A-Za-z])text\\(\\s*\"([a-z_.]+)\"\\s*[,)]"), "cromlech.",
            Pattern.compile("\"cromlech\\.([a-z_.]+[a-z_])\""), "cromlech.",
            Pattern.compile("edits\\(\\s*\"[a-z_]+\",\\s*\"([a-z_.]+)\""), "cromlech.");

    private static Map<String, String> texts(String language) throws IOException {
        Map<String, String> texts = new TreeMap<>();
        JsonParser.parseString(Files.readString(LANGUAGES.resolve(language + ".json"))).getAsJsonObject().entrySet()
                .forEach(entry -> texts.put(entry.getKey(), entry.getValue().getAsString()));
        return texts;
    }

    private static Set<String> used() throws IOException {
        Set<String> keys = new TreeSet<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                String code = Files.readString(file);
                USES.forEach((use, start) -> use.matcher(code).results()
                        .forEach(result -> keys.add(start + result.group(1))));
            }
        }
        return keys;
    }

    @Test
    void everyTextOfTheCodeExists() throws IOException {
        Set<String> keys = used();
        assertTrue(keys.size() > 50, "Only " + keys.size() + " texts found in the code");
        keys.removeAll(texts("en_us").keySet());
        assertEquals(Set.of(), keys);
    }

    @Test
    void everyLanguageSaysTheSame() throws IOException {
        Map<String, String> english = texts("en_us");
        Map<String, String> french = texts("fr_fr");
        assertEquals(english.keySet(), french.keySet());
        List<String> different = english.keySet().stream()
                .filter(key -> count(english.get(key)) != count(french.get(key))).toList();
        assertEquals(List.of(), different, "Not the same number of details");
    }

    private static int count(String text) {
        return text.split("%s", -1).length;
    }
}
