// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/** A model of the tree with the finished menu that its packages get (the task `models`). */
public final class Model {
    private static final Path MODELS = Path.of(System.getProperty("lumen.models")), TREE = Path.of(System.getProperty("lumen.gsi"));
    private static final Map<String, Model> ALL = new TreeMap<>();

    static {
        try (Stream<Path> folders = Files.list(MODELS)) {
            folders.filter(Files::isDirectory).forEach(f -> ALL.put(f.getFileName().toString(), new Model(f)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The name of its folder in devices/. */
    public final String code;
    public final String json;
    public final MenuProfile menu;
    public final MenuSpec spec;

    private Model(Path folder) {
        code = folder.getFileName().toString();
        json = read(folder.resolve("menu.json"));
        menu = MenuProfile.parse(json);
        spec = MenuSpec.of(menu);
    }

    public static Collection<Model> all() { return ALL.values(); }

    public static Model of(String code) {
        Model m = ALL.get(code);
        if (m == null) throw new IllegalArgumentException("no menu of " + code);
        return m;
    }

    /** A made-up projector with {@code features}, the inside of that object. */
    public static MenuProfile made(String features) { return made(features, ""); }

    /** The same with {@code more} behind the last key of the profile, as a stock order of its sections. */
    public static MenuProfile made(String features, String more) {
        return MenuProfile.parse("{\"schema\": 1, \"device\": \"t\", \"model\": \"T\", \"features\": {" + features
                + "}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}" + more + "}");
    }

    /** The rows that a layer of its menu switches off and that stay off, each with the reason. */
    public Map<String, String> off() {
        Map<String, String> out = new TreeMap<>();
        List<Map<?, ?>> layers = new ArrayList<>();
        for (Object next = "devices/" + code + "/menu.json"; next != null; next = layers.get(0).get("include")) {
            layers.add(0, (Map<?, ?>) MenuJson.parse(file((String) next)));
        }
        for (Map<?, ?> layer : layers) {
            if (layer.get("off") instanceof Map<?, ?> rows) {
                rows.forEach((row, why) -> out.put((String) row, String.valueOf(why instanceof Map<?, ?> more ? more.get("why") : why)));
            }
        }
        out.keySet().removeIf(row -> FeatureId.known(row) != null && menu.has(FeatureId.known(row)));
        return out;
    }

    /** A file of the tree. */
    public static String file(String path) { return read(TREE.resolve(path)); }

    static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override public String toString() { return code; }
}
