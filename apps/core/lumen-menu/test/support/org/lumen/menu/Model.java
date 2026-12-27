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
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.lumen.json.Json;

/** A model of the tree with the finished menu that its packages get (the task `models`). */
public final class Model {
    private static final Path MODELS = Path.of(System.getProperty("lumen.models")), TREE = Path.of(System.getProperty("lumen.root"));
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

    /** Those with a page for the picture. A projector whose picture calls nobody has read has none, and no row of a module for the picture either. */
    public static Collection<Model> withPicture() { return ALL.values().stream().filter(m -> m.spec.hasSection(MenuSpec.PICTURE)).collect(Collectors.toList()); }

    /** Those of one maker, the name of its folder in vendors/. */
    public static Collection<Model> by(String maker) { return ALL.values().stream().filter(m -> maker.equals(m.said("vendor"))).collect(Collectors.toList()); }

    /** The models whose projector app has the sources of {@code folder} as a layer, as the parameters of a test. */
    public static List<Object[]> on(String folder) {
        List<Object[]> out = new ArrayList<>();
        for (Model m : ALL.values()) if (m.recipe().anyMatch(w -> w[0].equals("base") && w[1].equals(folder))) out.add(new Object[] {m.code});
        if (out.isEmpty()) throw new IllegalArgumentException("no model on " + folder);
        return out;
    }

    /** The file of the tree that is the asset {@code name} of its projector app. */
    public Path asset(String name) {
        return TREE.resolve(recipe().filter(w -> w.length > 2 && w[0].equals("file") && w[2].equals("assets/" + name)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(code + " has no " + name))[1]);
    }

    /** What the lines of its projector app's recipe name after {@code word}. */
    public List<String> recipe(String word) { return recipe().filter(w -> w[0].equals(word)).flatMap(w -> Stream.of(w).skip(1)).collect(Collectors.toList()); }

    /** The stock firmwares that its image takes, from its own file or from the family that it extends. */
    public List<String> firmwares() {
        String said = said("vendor_firmware");
        return said == null ? List.of() : List.of(said.split(" "));
    }

    /** The word of its model.toml, or of the nearest family that has it. */
    private String said(String key) {
        for (String file = "devices/" + code + "/model.toml"; file != null; ) {
            String all = file(file), own = value(all, key), above = value(all, "extends");
            if (own != null) return own;
            file = above == null ? null : above + above.substring(above.lastIndexOf('/')) + ".toml";
        }
        return null;
    }

    private static String value(String toml, String key) {
        Matcher m = Pattern.compile("(?m)^" + key + " = '([^']*)'").matcher(toml);
        return m.find() ? m.group(1) : null;
    }

    /** The recipe of its projector app: a word of the recipe and what it names. */
    private Stream<String[]> recipe() {
        return read(MODELS.resolve("recipes.tsv")).lines().map(l -> l.split("\t")).filter(w -> w.length > 2 && w[0].equals(code) && w[1].equals("LumenProjector"))
                .map(w -> w[2].trim().split("\\s+"));
    }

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

    /** The rows that its menu does not have, each with the reason that the nearest layer gives. */
    public Map<String, String> off() {
        Map<String, String> out = new TreeMap<>();
        reasons().forEach((row, why) -> out.put(row, String.valueOf(why instanceof Map<?, ?> more ? more.get("why") : why)));
        return out;
    }

    /** Those of them that the stock does not have, as their reason says: any other reason has a state beside its text. */
    public Set<String> denied() {
        Set<String> out = new TreeSet<>();
        reasons().forEach((row, why) -> { if (why instanceof String) out.add(row); });
        return out;
    }

    private Map<String, Object> reasons() {
        Map<String, Object> out = new TreeMap<>();
        List<Map<?, ?>> layers = new ArrayList<>();
        for (Object next = "devices/" + code + "/menu.json"; next != null; next = layers.get(0).get("include")) {
            layers.add(0, json(file((String) next)));
        }
        for (Map<?, ?> layer : layers) {
            if (layer.get("off") instanceof Map<?, ?> rows) {
                rows.forEach((names, why) -> {
                    for (String row : ((String) names).split(" ")) out.put(row, why);
                });
            }
        }
        out.keySet().removeIf(row -> FeatureId.known(row) != null && menu.has(FeatureId.known(row)));
        return out;
    }

    /** A file of the tree. */
    public static String file(String path) { return read(TREE.resolve(path)); }

    /** The object that {@code text} is. */
    static Map<?, ?> json(String text) {
        try {
            return (Map<?, ?>) Json.parse(text);
        } catch (Json.BadJson e) {
            throw new AssertionError(e);
        }
    }

    static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override public String toString() { return code; }
}
