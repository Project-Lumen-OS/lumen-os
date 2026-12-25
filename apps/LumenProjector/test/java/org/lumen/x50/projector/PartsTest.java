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
import java.util.regex.Matcher;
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

    /** The class of each part in the table of the features. */
    private static Map<String, String> classes() throws IOException {
        Map<String, String> of = new HashMap<>();
        Pattern part = Pattern.compile("/(\\w+Part)\\.java|/(PanTilt|Zoom)\\*\\.java");
        for (String line : Files.readAllLines(TREE.resolve("apps/LumenProjector/host/activity.features"))) {
            Matcher m = part.matcher(line);
            if (!line.startsWith("#") && m.find()) of.put(line.split("\\s+")[0], m.group(1) != null ? m.group(1) : m.group(2) + "Part");
        }
        return of;
    }

    @Test
    void theClassOfAFamilyNamesThePartsOfItsRecipe() throws IOException {
        Map<String, String> classes = classes();
        assertThat(classes).hasSize(11);
        List<Path> recipes = new ArrayList<>();
        for (String root : new String[] {"vendors/xgimi/lines", "devices"}) {
            try (Stream<Path> folders = Files.list(TREE.resolve(root))) {
                folders.map(f -> f.resolve("app/LumenProjector.parts")).filter(Files::isRegularFile).forEach(recipes::add);
            }
        }
        assertThat(recipes).isNotEmpty();
        for (Path recipe : recipes) {
            List<String> taken = Files.readAllLines(recipe).stream().filter(l -> l.startsWith("feature "))
                    .flatMap(l -> Arrays.stream(l.split("\\s+")).skip(1)).map(classes::get).filter(Objects::nonNull)      // a part of the core has no class here
                    .collect(Collectors.toList());
            String own = Files.readString(recipe.resolveSibling("parts/src/org/lumen/x50/projector/Parts.java"));
            List<String> named = Pattern.compile("new (\\w+)\\(\\)").matcher(own).results().map(r -> r.group(1)).collect(Collectors.toList());
            assertWithMessage(recipe.toString()).that(named).containsExactlyElementsIn(taken);
        }
    }
}
