// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;

import org.lumen.menu.MenuProfile;

/** What the packages of the projector app get for each model: its finished menu and its picture modes (the task `models`). */
public final class ModelTables {
    private static final Path MODELS = Path.of(System.getProperty("projector.models")), TREE = Path.of(System.getProperty("lumen.gsi"));
    private static final String APP = "LumenProjector", GMPF = "vendors/xgimi/hal/gmpf";

    private ModelTables() {}

    /** The file of the table by model, null for one whose recipe has the gmpf layer but ships no table. */
    public static Map<String, String> gmpfModels() {
        Map<String, String> out = new TreeMap<>();
        for (String line : read(MODELS.resolve("recipes.tsv")).split("\n")) {
            String[] w = line.split("\t");
            if (w.length < 3 || !APP.equals(w[1])) continue;
            String[] said = w[2].trim().split("\\s+");
            if ("base".equals(said[0]) && GMPF.equals(said[1])) out.putIfAbsent(w[0], null);
        }
        for (String line : read(MODELS.resolve("recipes.tsv")).split("\n")) {
            String[] w = line.split("\t");
            if (w.length < 3 || !APP.equals(w[1]) || !out.containsKey(w[0])) continue;
            String[] said = w[2].trim().split("\\s+");
            if ("file".equals(said[0]) && ("assets/" + PictureModes.ASSET).equals(said[2])) out.put(w[0], said[1]);
        }
        return out;
    }

    public static PictureModes modes(String file) { return PictureModes.parse(read(TREE.resolve(file))); }

    public static MenuProfile menu(String model) { return MenuProfile.parse(read(MODELS.resolve(model).resolve("menu.json"))); }

    /** Makes the table of {@code model} the one of the app, as its start does. */
    public static void use(String model) { PictureModes.load(() -> Files.newInputStream(TREE.resolve(gmpfModels().get(model)))); }

    private static String read(Path p) {
        try {
            return Files.readString(p);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
