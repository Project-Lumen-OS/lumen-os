// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.lumen.menu.MenuProfile;

/** What the packages of the projector app get for each model: its finished menu and its picture modes (the task `models`). */
public final class ModelTables {
    private static final Path MODELS = Path.of(System.getProperty("projector.models")), TREE = Path.of(System.getProperty("lumen.gsi"));
    private static final String APP = "LumenProjector", GMPF = "vendors/xgimi/hal/gmpf", MT9681 = "vendors/xgimi/hal/mt9681-aidl";

    private ModelTables() {}

    /** The files of the tree that the recipe of each model ships as {@code asset}, by model. */
    public static Map<String, String> shipped(String asset) {
        Map<String, String> out = new TreeMap<>();
        for (String[] line : recipes()) if ("file".equals(line[1]) && ("assets/" + asset).equals(line[3])) out.put(line[0], line[2]);
        return out;
    }

    /** The file of the table by model of the gmpf families, null for one whose recipe has the gmpf layer but ships no table. */
    public static Map<String, String> gmpfModels() {
        Map<String, String> tables = shipped(PictureModes.ASSET), out = new TreeMap<>();
        for (String[] line : recipes()) if ("base".equals(line[1]) && GMPF.equals(line[2])) out.put(line[0], tables.get(line[0]));
        for (String[] line : recipes()) if ("base".equals(line[1]) && MT9681.equals(line[2])) out.remove(line[0]);
        return out;
    }

    /** The lines of the projector app's recipes: model, word, its arguments. */
    private static List<String[]> recipes() {
        List<String[]> out = new ArrayList<>();
        for (String line : read(MODELS.resolve("recipes.tsv")).split("\n")) {
            String[] w = line.split("\t");
            if (w.length >= 3 && APP.equals(w[1])) out.add((w[0] + " " + w[2].trim()).split("\\s+"));
        }
        return out;
    }

    public static PictureModes modes(String file) { return PictureModes.parse(text(file)); }

    public static MenuProfile menu(String model) { return MenuProfile.parse(read(MODELS.resolve(model).resolve("menu.json"))); }

    /** Makes the table of {@code model} the one of the app, as its start does. */
    public static void use(String model) { PictureModes.load(() -> Files.newInputStream(TREE.resolve(gmpfModels().get(model)))); }

    /** A file of the tree. */
    public static String text(String file) { return read(TREE.resolve(file)); }

    private static String read(Path p) {
        try {
            return Files.readString(p);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
