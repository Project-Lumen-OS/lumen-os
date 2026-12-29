// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The pages of a model in the order of its stock. {@code sections} of a menu.json names the tree of the stock settings that a page was taken
 * from. The nodes of that tree (stock/*.json) are turned into the rows that Lumen shows for them (fixtures/stock_nodes), the rows that only
 * Lumen has are put in their places, and the result is the page of the profile, group by group.
 */
final class StockPagesTest {
    private static final String TEST = "apps/core/lumen-menu/test/";
    private static final Pattern TREE = Pattern.compile("settings_tree_product_([a-z0-9]+)");

    /** A group of a page: its header or none, and its rows, each the id of a row or a {@link Page}. */
    private record Group(String header, List<Object> rows) {
        Group(String header) { this(header, new ArrayList<>()); }

        @Override public String toString() { return (header == null ? "" : header + " ") + rows; }
    }

    /** A page of its own behind a row. */
    private record Page(String id, List<Group> groups) { }

    /** What Lumen makes of a node of the stock. */
    private record Meaning(String kind, String what) {
        List<String> rows() { return Arrays.asList(what.split(" ")); }
    }

    private static Map<String, Meaning> nodes(String table) {
        Map<String, Meaning> out = new HashMap<>();
        for (String line : Model.file(TEST + "fixtures/stock_nodes/" + table).split("\n")) {
            if (line.startsWith("#")) continue;
            String[] f = line.split("\t");
            assertWithMessage(line).that(out.put(f[0], new Meaning(f[1], f[2]))).isNull();
        }
        return out;
    }

    private static final Map<String, Meaning> KEYSTONE = nodes("keystone.tsv"), PICTURE = nodes("picture.tsv");

    private static Map<?, ?> json(String file) { return Model.json(Model.file(TEST + "stock/" + file)); }

    private static final Map<?, ?> KEYSTONE_TREES = json("projection_screen.json"), PICTURE_TREES = json("picture_image.json"), MODES = json("picture_modes.json");

    private static String name(Object node) { return node instanceof Map<?, ?> page ? (String) page.keySet().iterator().next() : (String) node; }

    private static List<?> children(Object node) { return node instanceof Map<?, ?> page ? (List<?>) page.values().iterator().next() : List.of(); }

    private static Meaning meaning(Map<String, Meaning> of, String tree, String node) {
        assertWithMessage("%s: the stock node %s has no line in fixtures/stock_nodes, decide what Lumen shows for it", tree, node).that(of).containsKey(node);
        return of.get(node);
    }

    /** The trees are those of the settings of XGIMI. */
    static Collection<Model> xgimi() { return Model.by("xgimi"); }

    /** The page of the profile as its layers give it, or null. */
    private static Map<?, ?> page(Model x, String section) {
        Object all = Model.json(x.json).get("sections");
        return all == null ? null : (Map<?, ?>) ((Map<?, ?>) all).get(section);
    }

    private static List<Group> groups(Object json) {
        List<Group> out = new ArrayList<>();
        for (Object g : (List<?>) json) {
            Group group = new Group((String) ((Map<?, ?>) g).get("header"));
            for (Object r : (List<?>) ((Map<?, ?>) g).get("rows")) {
                group.rows.add(r instanceof Map<?, ?> page ? new Page((String) page.get("page"), groups(page.get("groups"))) : r);
            }
            out.add(group);
        }
        return out;
    }

    /** The trees that the page of the profile names, each of them known. */
    private static List<String> trees(Model x, Map<?, ?> page, Map<?, ?> known) {
        assertWithMessage(x + ": rows of that page, and no order of the stock in sections").that(page).isNotNull();
        List<String> out = new ArrayList<>();
        Matcher m = TREE.matcher((String) page.get("stock"));
        while (m.find()) out.add(m.group(1));
        assertWithMessage("%s: \"stock\" of this page names no settings_tree_product_... of its own: %s", x, page.get("stock")).that(out).isNotEmpty();
        for (String tree : out) assertWithMessage("%s: %sstock/ has no nodes of the tree %s", x, TEST, tree).that(known).containsKey(tree);
        return out;
    }

    private static Group having(List<Group> groups, String row) { return groups.stream().filter(g -> g.rows.contains(row)).findFirst().orElse(null); }

    private static void insertBehind(List<Group> groups, String anchor, String row) {
        for (Group g : groups) if (g.rows.contains(anchor)) g.rows.add(g.rows.indexOf(anchor) + 1, row);
    }

    // ------------------------------------------------------------------ the page of the image correction
    /** Trees whose models got the list of the lens positions of the TITAN: their stock keeps them in an app of its own, with the same calls. */
    private static final Set<String> LENS_POSITIONS = Set.of("athena35ultramax", "athena35profs", "athena35ultrafs");

    /** Trees with the level angles on their general page: in Lumen they are read only while the page of the keystone is open. */
    private static final Set<String> ANGLES_IN_GENERAL = Set.of("xwgnjy");

    private static List<Group> keystone(String tree) {
        List<Group> groups = new ArrayList<>();
        Group now = null;
        boolean behindSubpage = false;
        for (Object node : (List<?>) ((Map<?, ?>) KEYSTONE_TREES.get(tree)).get("projection_screen")) {
            Meaning m = meaning(KEYSTONE, tree, name(node));
            switch (m.kind) {
                case "header", "line" -> {
                    groups.add(now = new Group(m.kind.equals("line") ? MenuSpec.LINE : m.what.equals("-") ? null : m.what));
                    behindSubpage = false;
                }
                case "subpage" -> {
                    Group inPlace = new Group(m.what);
                    for (Object child : children(node)) {
                        // its row back, its lines and small titles are not drawn, it is one group here
                        if (Set.of("setting_common_back", "setting_common_line", "picture_adjustment_enhancement_title").contains(name(child))) continue;
                        Meaning row = meaning(KEYSTONE, tree, name(child));
                        assertWithMessage(tree + ": " + name(child) + " inside " + name(node)).that(row.kind).isEqualTo("row");
                        inPlace.rows.addAll(row.rows());
                    }
                    groups.add(inPlace);
                    now = null;
                    behindSubpage = true;
                }
                case "row" -> {
                    if (now == null) {
                        assertWithMessage(tree + ": rows behind a sub page without a title or a line: " + name(node)).that(behindSubpage).isFalse();
                        groups.add(now = new Group(null));
                    }
                    now.rows.addAll(m.rows());
                }
                default -> assertThat(m.kind).isEqualTo("elsewhere");
            }
        }
        insertBehind(groups, "keystone.ak_now", "keystone.fit_now");                  // a row that no stock has
        if (LENS_POSITIONS.contains(tree)) insertBehind(groups, "keystone.wall_color", "zoom.memory");
        // the level angles stand with the size and the position, the testers of the TITAN looked for them there
        for (String[] move : new String[][] {{"keystone.angle_h", "keystone.rotation"}, {"keystone.angle_v", "keystone.angle_h"}}) {
            Group from = having(groups, move[0]);
            if (from == null || having(groups, move[1]) == null) continue;
            from.rows.remove(move[0]);
            insertBehind(groups, move[1], move[0]);
        }
        if (ANGLES_IN_GENERAL.contains(tree)) for (String angle : List.of("keystone.angle_v", "keystone.angle_h")) insertBehind(groups, "keystone.restore", angle);
        List<Group> out = new ArrayList<>();
        for (Group g : groups) {
            if (!g.rows.isEmpty()) out.add(MenuSpec.LINE.equals(g.header) && out.isEmpty() ? new Group(null, g.rows) : g);     // a line never opens a page
        }
        return out;
    }

    /** The rows of the focus right behind the manual keystone, each where the model has it. The stock has them in a group of their own. */
    private static void focusUp(List<Group> groups, MenuProfile menu) {
        List<Object> focus = new ArrayList<>(those(menu, "focus.af_now", "focus.manual"));
        List<String> sub = those(menu, "focus.on_power", "focus.on_move", "focus.smart", "focus.guide");
        if (!sub.isEmpty()) focus.add(new Page("focus.settings", List.of(new Group(null, new ArrayList<>(sub)))));
        for (Group g : groups) {
            if (!g.rows.contains("keystone.manual")) continue;
            g.rows.addAll(g.rows.indexOf("keystone.manual") + 1, focus);
            return;
        }
    }

    private static List<String> those(MenuProfile menu, String... rows) {
        List<String> out = new ArrayList<>();
        for (String row : rows) if (menu.has(FeatureId.of(row))) out.add(row);
        return out;
    }

    /** The page without the rows of the focus that this model does not have: the models of one line share the page. */
    private static List<Group> withoutMissingFocus(List<Group> groups, MenuProfile menu) {
        List<Group> out = new ArrayList<>();
        for (Group g : groups) {
            Group kept = new Group(g.header);
            for (Object r : g.rows) {
                if (r instanceof Page page) {
                    Page own = new Page(page.id, withoutMissingFocus(page.groups, menu));
                    if (own.groups.stream().anyMatch(x -> !x.rows.isEmpty())) kept.rows.add(own);
                } else if (!((String) r).startsWith("focus.") || menu.has(FeatureId.of((String) r))) {
                    kept.rows.add(r);
                }
            }
            out.add(kept);
        }
        return out;
    }

    @ParameterizedTest @MethodSource("xgimi")
    void theImageCorrectionIsThePageOfTheStock(Model x) {
        // or a word that they are missing for a reason of ours, and the page keeps their places
        assertWithMessage(x + ": rows of the keystone or the zoom").that(x.menu.features().stream().anyMatch(f -> f.id.startsWith("keystone.") || f.id.startsWith("zoom")) || !x.denied().contains("keystone.manual")).isTrue();
        Map<?, ?> page = page(x, MenuSpec.KEYSTONE);
        for (String tree : trees(x, page, KEYSTONE_TREES)) {
            List<Group> stock = keystone(tree);
            for (Group g : stock) g.rows.replaceAll(r -> r instanceof String id ? shown(x, id) : r);
            focusUp(stock, x.menu);
            assertWithMessage(x + " against " + tree).that(withoutMissingFocus(groups(page.get("groups")), x.menu)).containsExactlyElementsIn(stock).inOrder();
        }
    }

    // ------------------------------------------------------------------ the picture page
    /** The builds with the step of Boost that Lumen offers (support_brightness_boost 2 of the X50 and the TITAN). */
    private static final Set<String> BOOST_TREES = Set.of("dianapro", "dianamax", "dianahy", "dianahypro", "dianahymax");

    /**
     * The rows of Lumen that the stock page does not have, each behind the last of its anchors that a group has: the Dolby Vision screen (the
     * stock has it at the end of its list of modes), Picture on every input, Same contrast behind the settings that it holds, what 3D turns
     * off, and the light level at the narrow stops of the iris.
     */
    private static final Map<String, List<String>> LUMEN_BEHIND = new LinkedHashMap<>();

    static {
        LUMEN_BEHIND.put("picture.dv_screen", List.of("picture.mode"));
        LUMEN_BEHIND.put("picture.inputs", List.of("picture.reset"));
        LUMEN_BEHIND.put("picture.keep_contrast", List.of("picture.local_contrast", "picture.dynamic_contrast", "picture.ai_contrast", "picture.db_page",
                "picture.dynamic_black", "picture.black_tuning"));
        LUMEN_BEHIND.put("picture.dble_off_3d", List.of("picture.3d"));
        LUMEN_BEHIND.put("picture.native_fps_off_3d", List.of("picture.3d", "picture.dble_off_3d"));
        LUMEN_BEHIND.put("picture.anti_rbe_off_3d", List.of("picture.3d", "picture.dble_off_3d", "picture.native_fps_off_3d"));
        LUMEN_BEHIND.put("picture.iris_light", List.of("picture.iris"));
    }

    /** The tree does not say which model offers these two, the adapter does. They have their place where the profile lists them. */
    private static final Set<String> OF_THE_PROFILE = Set.of("picture.native_fps_off_3d", "picture.anti_rbe_off_3d");

    /** @param listed the rows of the page of the profile */
    private static List<Group> picture(String tree, List<?> nodes, boolean inside, Set<String> listed) {
        List<Group> groups = new ArrayList<>();
        Group now = null;
        for (Object node : nodes) {
            if (name(node).equals("setting_common_back")) continue;
            Meaning m = meaning(PICTURE, tree, name(node));
            if (m.kind.equals("elsewhere")) continue;
            if (m.kind.equals("header") || now == null) groups.add(now = new Group(m.kind.equals("header") ? m.what : null));
            if (m.kind.equals("page")) {
                assertWithMessage(tree + ": the page " + name(node) + " inside a page").that(inside).isFalse();
                now.rows.add(new Page(m.what, picture(tree, children(node), true, listed)));
            } else if (m.kind.equals("row")) {
                for (String row : m.rows()) if (!now.rows.contains(row)) now.rows.add(row);
            }
        }
        LUMEN_BEHIND.forEach((row, anchors) -> {
            Set<String> there = rowsOf(groups);
            if (row.equals("picture.dble_off_3d") && !there.contains("picture.db_page") && !there.contains("picture.dynamic_black")) return;
            if (OF_THE_PROFILE.contains(row) && !listed.contains(row)) return;
            for (Group g : groups) {
                int at = anchors.stream().mapToInt(g.rows::indexOf).max().getAsInt();
                if (at >= 0) g.rows.add(at + 1, row);
            }
        });
        // the stock has the rows of the HDMI signal with its inputs
        if (!inside) groups.add(new Group("hdmi", new ArrayList<>(List.of("hdmi.range", "hdmi.edid", "picture.aspect"))));
        groups.removeIf(g -> g.rows.isEmpty());
        return groups;
    }

    /** Every row of the groups and of the pages in them. */
    private static Set<String> rowsOf(List<Group> groups) {
        Set<String> out = new HashSet<>();
        for (Group g : groups) for (Object r : g.rows) if (r instanceof Page page) out.addAll(rowsOf(page.groups)); else out.add((String) r);
        return out;
    }

    /** The page without the rows that the model has off for a reason and that its own tree does not have: a line of models shares one order. */
    private static List<Group> withoutUnshown(List<Group> groups, Set<String> off, Set<String> stock) {
        List<Group> out = new ArrayList<>();
        for (Group g : groups) {
            Group kept = new Group(g.header);
            for (Object r : g.rows) {
                if (r instanceof Page page) kept.rows.add(new Page(page.id, withoutUnshown(page.groups, off, stock)));
                else if (!off.contains(r) || stock.contains(r)) kept.rows.add(r);
            }
            out.add(kept);
        }
        return out;
    }

    private static boolean has(List<?> nodes, String wanted) {
        return nodes.stream().anyMatch(n -> name(n).equals(wanted) || has(children(n), wanted));
    }

    static List<Model> withPictureSettings() { return xgimi().stream().filter(x -> x.menu.has(FeatureId.PICTURE_SETTINGS)).toList(); }

    @ParameterizedTest @MethodSource("withPictureSettings")
    void thePictureIsThePageOfTheStock(Model x) {
        Map<?, ?> page = page(x, MenuSpec.PICTURE);
        Set<String> off = x.off().keySet();
        for (String tree : trees(x, page, PICTURE_TREES)) {
            List<?> nodes = (List<?>) ((Map<?, ?>) PICTURE_TREES.get(tree)).get("image");
            List<Group> own = groups(page.get("groups")), stock = picture(tree, nodes, false, rowsOf(own));
            assertWithMessage(x + " against " + tree).that(withoutUnshown(own, off, rowsOf(stock))).containsExactlyElementsIn(stock).inOrder();
            FeatureId tuning = FeatureId.PICTURE_BLACK_TUNING;
            if (x.menu.has(tuning)) {
                assertWithMessage(x + ": the tuning of the dynamic black").that(has(nodes, "image_mode_vibrant_correct")).isTrue();
                assertWithMessage(x + ": from").that(x.menu.number(tuning, "min", 0)).isEqualTo(-40);
                assertWithMessage(x + ": to").that(x.menu.number(tuning, "max", 0)).isEqualTo(40);
            }
            assertWithMessage(x + ": Boost against " + tree).that(x.menu.has(FeatureId.BOOST)).isEqualTo(BOOST_TREES.contains(tree));
        }
    }

    /**
     * Nodes whose row is off without a doubt about the stock: the screen Zoom has the digital zoom of the T10, and the AURA 3 Max hides the
     * rainbow reduction of its tree (no line in its feature.xml, no calls in its table). The dialog of the level angles has two rows, and on an
     * RS 20, which has a pan-tilt head, the stock takes the horizontal one out of it.
     */
    private static final Set<String> HIDDEN_OR_ELSEWHERE = Set.of("digital_zoom_and_displacement", "picture_anti_rbe", "angle_monitor");

    /** No reason in {@code off} says that the stock does not have a row whose node is in its tree. */
    @ParameterizedTest @MethodSource("xgimi")
    void whatTheStockHasIsNotCalledMissing(Model x) {
        Set<String> denied = x.denied();
        for (String tree : trees(x, page(x, MenuSpec.KEYSTONE), KEYSTONE_TREES)) notDenied(x, denied, KEYSTONE, (List<?>) ((Map<?, ?>) KEYSTONE_TREES.get(tree)).get("projection_screen"));
        if (!x.menu.has(FeatureId.PICTURE_SETTINGS)) return;
        for (String tree : trees(x, page(x, MenuSpec.PICTURE), PICTURE_TREES)) notDenied(x, denied, PICTURE, (List<?>) ((Map<?, ?>) PICTURE_TREES.get(tree)).get("image"));
    }

    /** The node zoom_and_move is the lens with the digital steps behind it, and the digital steps alone where the lens has no motor, also while Lumen does not drive them. */
    private static String shown(Model x, String id) {
        return id.equals("zoom") && !x.menu.has(FeatureId.ZOOM) && !x.denied().contains("zoom.digital") ? "zoom.digital" : id;
    }

    private static void notDenied(Model x, Set<String> denied, Map<String, Meaning> of, List<?> nodes) {
        for (Object node : nodes) {
            Meaning m = of.get(name(node));
            if (m != null && m.kind.equals("row") && !HIDDEN_OR_ELSEWHERE.contains(name(node))) assertWithMessage(x + ": the stock has " + name(node)).that(denied).containsNoneIn(m.rows().stream().map(id -> shown(x, id)).toList());
            notDenied(x, denied, of, children(node));
        }
    }

    // ------------------------------------------------------------------ the picture modes for each kind of content
    private static final Map<String, ContentKind> KINDS = Map.of("SDR", ContentKind.SDR, "HDR", ContentKind.HDR, "HDR10", ContentKind.HDR10, "DOLBY", ContentKind.DOLBY, "HdrVivid", ContentKind.HDR_VIVID,
            "IMAX", ContentKind.IMAX, "Filmmaker", ContentKind.FILMMAKER);

    /**
     * Modes that Lumen leaves out on purpose. The stock of the X50 asks before Performance and has a switch for Boost there, and the MIRA says
     * support_dolby_vision false in its feature.xml.
     */
    private static final Map<String, Set<String>> LEFT_OUT = Map.of("dianapro", Set.of("performance"), "dianamax", Set.of("performance"),
            "bollywood", Set.of("dv_bright", "dv_dark"), "bollywoodpro", Set.of("dv_bright", "dv_dark"));

    private static Set<String> modeTrees(Model x) {
        Set<String> out = new HashSet<>();
        Matcher m = Pattern.compile(TREE + " image").matcher(x.json);
        while (m.find()) out.add(m.group(1));
        out.retainAll(((Map<?, ?>) MODES.get("trees")).keySet());
        return out;
    }

    static List<Model> withAKnownListOfModes() {
        List<Model> out = Model.all().stream().filter(x -> x.menu.has(FeatureId.PICTURE_MODE) && !modeTrees(x).isEmpty()).toList();
        assertThat(out.size()).isAtLeast(14);
        return out;
    }

    /** Lumen offers for each kind of content the modes that the stock shows for it, in its order, and IMAX Enhanced where the feature.xml has it. */
    @ParameterizedTest @MethodSource("withAKnownListOfModes")
    void thePictureModesAreThoseOfTheStock(Model x) {
        Map<String, String> modes = new HashMap<>();
        for (String line : Model.file(TEST + "fixtures/stock_nodes/modes.tsv").split("\n")) if (!line.startsWith("#")) modes.put(line.split("\t")[0], line.split("\t")[1]);
        for (String tree : modeTrees(x)) {
            KINDS.forEach((stock, kind) -> {
                List<String> shown = new ArrayList<>(), offered = new ArrayList<>();
                for (Object node : (List<?>) ((Map<?, ?>) MODES.get("trees")).get(tree)) {
                    List<?> nameAndKinds = (List<?>) node;
                    String mode = modes.get((String) nameAndKinds.get(0));
                    assertWithMessage(tree + ": " + nameAndKinds.get(0) + " has no line in fixtures/stock_nodes/modes.tsv").that(mode).isNotNull();
                    if (mode.equals("-") || LEFT_OUT.getOrDefault(tree, Set.of()).contains(mode)) continue;
                    if (nameAndKinds.get(1) != null && ((List<?>) nameAndKinds.get(1)).contains(stock)) shown.add(mode);
                }
                for (String mode : x.menu.options(FeatureId.PICTURE_MODE)) if (SignalRule.offered(x.menu.support(FeatureId.PICTURE_MODE, mode), kind)) offered.add(mode);
                assertWithMessage(x + " against " + tree + " with " + stock).that(offered).containsExactlyElementsIn(shown).inOrder();
            });
        }
        List<?> imax = (List<?>) ((Map<?, ?>) MODES.get("support_imax")).get(x.menu.model());
        assertWithMessage(x + ": support_imax of " + x.menu.model()).that(imax).isNotNull();
        assertWithMessage(x + ": IMAX Enhanced, " + imax.get(0)).that(x.menu.options(FeatureId.PICTURE_MODE).contains("imax")).isEqualTo(imax.get(1));
    }
}
