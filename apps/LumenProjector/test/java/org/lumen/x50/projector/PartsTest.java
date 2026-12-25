// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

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
 * the app does not compile. Which rows a part has is held to the menu when the app is put together (image-plan/README-apps.md).
 */
public final class PartsTest {
    private static final Path TREE = Path.of(System.getProperty("lumen.gsi"));

    /** The adapters with optional parts, and where a family of each has its class Parts. */
    private static final Map<String, String> ADAPTERS = Map.of("mt9681-aidl", "parts/src/org/lumen/x50/projector/Parts.java", "gmpf", "parts/src/org/lumen/projector/Parts.java");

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

    @Test
    void theClassOfAFamilyNamesThePartsOfItsRecipe() throws IOException {
        Map<String, Map<String, String>> parts = new HashMap<>();
        for (String adapter : ADAPTERS.keySet()) parts.put(adapter, classes(adapter));
        assertThat(parts.get("mt9681-aidl")).hasSize(11);
        assertThat(parts.get("gmpf")).containsExactly("rotation", "RotationPart");
        List<Path> recipes = new ArrayList<>();
        for (String root : new String[] {"vendors/xgimi/lines", "devices"}) {
            try (Stream<Path> folders = Files.list(TREE.resolve(root))) {
                folders.map(f -> f.resolve("app/LumenProjector.parts")).filter(Files::isRegularFile).forEach(recipes::add);
            }
        }
        assertThat(recipes).isNotEmpty();
        for (Path recipe : recipes) {
            List<String> of = ADAPTERS.keySet().stream().filter(a -> Files.isRegularFile(recipe.resolveSibling(ADAPTERS.get(a)))).collect(Collectors.toList());
            assertWithMessage("the class Parts beside " + recipe).that(of).hasSize(1);
            Map<String, String> classes = parts.get(of.get(0));
            List<String> taken = Files.readAllLines(recipe).stream().filter(l -> l.startsWith("feature "))
                    .flatMap(l -> Arrays.stream(l.split("\\s+")).skip(1)).map(classes::get).filter(Objects::nonNull)      // a part of the core has no class here
                    .collect(Collectors.toList());
            String own = Files.readString(recipe.resolveSibling(ADAPTERS.get(of.get(0))));
            List<String> named = Pattern.compile("new (\\w+)\\(\\)").matcher(own).results().map(r -> r.group(1)).collect(Collectors.toList());
            assertWithMessage(recipe.toString()).that(named).containsExactlyElementsIn(taken);
        }
    }
}
