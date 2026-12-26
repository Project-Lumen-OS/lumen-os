// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * A part that the recipe of a family takes and its class Parts forgets is in the app, and its row of the menu opens nothing. The other way round
 * the app does not compile. Which rows a part has is held to the menu when the app is put together (image-plan/README-apps.md). Every family has its class
 * under the same name, so a test can run only one of them, and the others are read here.
 */
public final class PartsTest {
    private static final Path TREE = Path.of(System.getProperty("lumen.root"));

    /** The adapters with optional parts, and what each calls one. */
    private static final Map<String, String> ADAPTERS = Map.of("mt9681-aidl", "Mt9681Part", "gmpf", "GmpfPart");

    /** The class of each part in the table of the features: the one *Part.java among its files. */
    private static Map<String, String> classes(String name) throws IOException {
        Path adapter = TREE.resolve("vendors/xgimi/hal/" + name);
        List<String> parts;
        try (Stream<Path> files = Files.walk(adapter.resolve("src"))) {
            parts = files.map(f -> adapter.relativize(f).toString()).filter(f -> f.endsWith("Part.java")).collect(Collectors.toList());
        }
        Map<String, String> of = new HashMap<>();
        for (String line : Files.readAllLines(adapter.resolveSibling(name + ".features"))) {
            if (line.startsWith("#")) continue;
            String[] words = line.split("\\s+");
            for (String file : parts) {
                if (Arrays.stream(words).skip(1).noneMatch(w -> file.matches(w.replace(".", "\\.").replace("*", ".*")))) continue;
                assertWithMessage(words[0]).that(of.put(words[0], file.replaceAll(".*/|\\.java", ""))).isNull();
            }
        }
        return of;
    }

    /** A part that one model alone has: the shared one of the core has the same name, LensMemoryPart that of lens-memory, and lies beside the class Parts. */
    private static Map<String, String> alone(Path recipe) throws IOException {
        Map<String, String> of = new HashMap<>();
        try (Stream<Path> files = Files.walk(recipe.resolveSibling("parts/src"))) {
            files.map(f -> f.getFileName().toString()).filter(f -> f.endsWith("Part.java")).map(f -> f.replace(".java", ""))
                    .forEach(name -> of.put(name.replaceAll("Part$", "").replaceAll("(?<=[a-z])(?=[A-Z])", "-").toLowerCase(java.util.Locale.ROOT), name));
        }
        return of;
    }

    @Test
    void theClassOfAFamilyNamesThePartsOfItsRecipe() throws IOException {
        Map<String, Map<String, String>> parts = new HashMap<>();
        for (String adapter : ADAPTERS.keySet()) parts.put(adapter, classes(adapter));
        parts.forEach((adapter, of) -> assertWithMessage(adapter).that(of).isNotEmpty());
        List<Path> recipes = new ArrayList<>();
        for (String root : new String[] {"vendors/xgimi/lines", "devices"}) {
            try (Stream<Path> folders = Files.list(TREE.resolve(root))) {
                folders.map(f -> f.resolve("app/LumenProjector.parts")).filter(Files::isRegularFile).forEach(recipes::add);
            }
        }
        assertThat(recipes).isNotEmpty();
        for (Path recipe : recipes) {
            String own = Files.readString(recipe.resolveSibling("parts/src/org/lumen/projector/Parts.java"));
            List<String> of = ADAPTERS.keySet().stream().filter(a -> own.contains(" " + ADAPTERS.get(a) + "[] ALL")).collect(Collectors.toList());
            assertWithMessage("the class Parts beside " + recipe).that(of).hasSize(1);
            Map<String, String> classes = new HashMap<>(parts.get(of.get(0)));
            classes.putAll(alone(recipe));
            List<String> taken = Files.readAllLines(recipe).stream().filter(l -> l.startsWith("feature "))
                    .flatMap(l -> Arrays.stream(l.split("\\s+")).skip(1)).map(classes::get).filter(Objects::nonNull)      // a part of the core has no class here
                    .collect(Collectors.toList());
            List<String> named = Pattern.compile("new (\\w+)\\(\\)").matcher(own).results().map(r -> r.group(1)).collect(Collectors.toList());
            assertWithMessage(recipe.toString()).that(named).containsExactlyElementsIn(taken);
        }
    }
}
