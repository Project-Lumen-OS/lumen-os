// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.testkit.Check;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** The models the LumenProjector app is built for (family mt9681), from the registry: tools/devices/layered.py --members
 *  and each model's models= key. A test that checks every model takes its list here, so a new model is checked
 *  without editing a test (system property lumen.gsi of test/run.sh, else the working folder). */
final class FamilyModels {
    /** The checks a row of test/family_gaps.tsv may name; "adapter": every check, the adapter has no rows for the model. */
    static final java.util.Set<String> CHECKS = java.util.Set.of("light", "system", "serial", "adapter");
    /** {codename, model code} of every member of the registry, sorted by codename. */
    private static final String[][] MEMBERS = load();
    /** {codename, model code} of the members the adapter has a model row for (org.lumen.hal.GmpfModel), sorted by
     *  codename: every model check runs on them. */
    static final String[][] PAIRS = adapted(true);
    /**
     * {codename, model code} of the members it has no model row for yet (their stock read only from a Lumen Installer
     * report, no image): each one an "adapter" row of test/family_gaps.tsv with the reason, a member without a model row
     * and without that row (or a row naming a model that has one) fails the test run. Their own check (the feature
     * test's unread) asserts that the app fails closed there and that the menu profile has no light row: never skipped.
     */
    static final String[][] UNREAD = adapted(false);
    static final String[] DEVICES = column(0);
    static final String[] MODELS = column(1);

    /** One model of each stock tree by the name that the recordings give it. */
    static final java.util.Map<String, String> LINES = new java.util.LinkedHashMap<>();
    static {
        String[][] lines = {{"X50", "G0111"}, {"RS30", "G0155"}, {"RS30_ULTRA", "G0170"}, {"G0168", "G0168"}, {"G0153", "G0153"},
                {"RS30_OLD", "G0125"}, {"TITAN", "H0062"}, {"MIRA", "G0109"}, {"AURA_3", "G0104"}};
        for (String[] l : lines) LINES.put(l[0], l[1]);
    }

    private FamilyModels() { }

    /**
     * Gives the app the tables of every model at once, where an image has those of its own line. The X50 Ultra is the first, so any other
     * code reads as the X50.
     */
    static void tables() throws Exception {
        java.util.Map<String, ModelMenu> all = new java.util.LinkedHashMap<>();
        all.put("G0111", table("g0111", "G0111"));
        for (String[] p : PAIRS) if (!all.containsKey(p[1])) all.put(p[1], table(p[0], p[1]));
        ModelMenu.use(all);
    }

    private static ModelMenu table(String codename, String code) throws Exception {
        ModelMenu m = ModelMenu.parse(nearest(codename, "stock_rows.tsv"), org.lumen.projector.picture.PictureModes.parse(nearest(codename, "picture_modes.tsv")))
                .get(code);
        if (m == null) throw new IllegalStateException(code + ": no row in its hal/stock_rows.tsv");
        return m;
    }

    /** The file of the model's folder or of the nearest folder of its line that has it, as the recipe takes it. */
    private static String nearest(String codename, String name) throws Exception {
        File gsi = new File(System.getProperty("lumen.gsi", "."));
        List<String> dirs = new ArrayList<>(List.of("devices/" + codename));
        dirs.addAll(Check.families(gsi, codename));
        for (String d : dirs) {
            File f = new File(gsi, d + "/hal/" + name);
            if (f.isFile()) return java.nio.file.Files.readString(f.toPath());
        }
        throw new IllegalStateException(codename + ": no hal/" + name);
    }

    /** The options of the picture mode row: the modes of the model, then the two of Dolby Vision. */
    static List<String> listTokens(String code) {
        List<String> l = new ArrayList<>(ModelMenu.of(code).pictureTokens());
        if (ModelMenu.of(code).dolbyModes) l.addAll(java.util.Arrays.asList(ColorSequences.DV_PICTURE_MODES));
        return l;
    }

    /** PAIRS without the models test/family_gaps.tsv leaves out of CHECK (a model whose stock data that check does not
     *  have yet, the reason in the row). A row of an unknown model or check, or without a reason, fails the test run. */
    static String[][] of(String check) {
        java.util.Set<String> skip = gaps().getOrDefault(check, java.util.Set.of());
        return java.util.Arrays.stream(PAIRS).filter(p -> !skip.contains(p[0])).toArray(String[][]::new);
    }

    /** The members with (true) or without (false) a model row of the adapter, checked against the "adapter" rows. */
    private static String[][] adapted(boolean row) {
        java.util.Set<String> listed = gaps().getOrDefault("adapter", java.util.Set.of());
        List<String[]> out = new ArrayList<>();
        for (String[] p : MEMBERS) {
            boolean has = false;
            for (org.lumen.hal.GmpfModel g : org.lumen.hal.GmpfModel.values()) has |= g.codename.equals(p[0]) && g.model.equals(p[1]);
            if (has == listed.contains(p[0])) {
                throw new IllegalStateException(p[1] + (has ? ": an adapter row of test/family_gaps.tsv, but the adapter has its model row"
                        : ": no model row of the adapter (org.lumen.hal.GmpfModel) and no adapter row with the reason in test/family_gaps.tsv"));
            }
            if (has == row) out.add(p);
        }
        return out.toArray(new String[0][]);
    }

    private static java.util.Map<String, java.util.Set<String>> gaps() {
        File f = new File(System.getProperty("lumen.gsi", "."), "apps/LumenProjector/host/activity/test/family_gaps.tsv");
        java.util.Map<String, java.util.Set<String>> out = new java.util.HashMap<>();
        java.util.Set<String> members = new java.util.HashSet<>();
        for (String[] p : MEMBERS) members.add(p[0]);
        try {
            for (String line : java.nio.file.Files.readAllLines(f.toPath(), java.nio.charset.StandardCharsets.UTF_8)) {
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] w = line.split("\t", -1);
                if (w.length != 3 || !members.contains(w[0]) || !CHECKS.contains(w[1]) || w[2].trim().isEmpty())
                    throw new IllegalStateException(f + ": a gap row is codename (a family member), check " + CHECKS
                            + ", reason: " + line);
                out.computeIfAbsent(w[1], k -> new java.util.HashSet<>()).add(w[0]);
            }
        } catch (java.io.IOException e) {
            throw new IllegalStateException("the family gaps: " + e.getMessage(), e);
        }
        return out;
    }

    /** The stock facts of a model (devices/&lt;c&gt;/research/stock_*.tsv and its family folders' research/stock_*.tsv):
     *  the \"tree\" rows, kind -> {node, value}. RS30 family models keep there the nodes of their own stock tree that
     *  differ from the G0155 one (settings_tree_product_athena35ultramax), which the stands take as the family tree. */
    static java.util.Map<String, String[]> tree(String model) {
        java.util.Map<String, String[]> out = new java.util.HashMap<>();
        String c = codename(model);
        if (c == null) return out;
        try {
            File gsi = new File(System.getProperty("lumen.gsi", "."));
            List<File> dirs = new ArrayList<>();
            dirs.add(new File(gsi, "devices/" + c + "/research"));
            for (String fam : Check.families(gsi, c)) dirs.add(new File(gsi, fam + "/research"));
            for (File d : dirs) {
                File[] fs = d.listFiles((x, n) -> n.startsWith("stock_") && n.endsWith(".tsv"));
                if (fs == null) continue;
                java.util.Arrays.sort(fs);
                for (File f : fs) for (String line : java.nio.file.Files.readAllLines(f.toPath(), java.nio.charset.StandardCharsets.UTF_8)) {
                    String[] w = line.split("\t", -1);
                    if (w.length >= 4 && "tree".equals(w[0]) && !out.containsKey(w[1])) out.put(w[1], new String[] {w[2], w[3]});
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("the stock facts of " + model + ": " + e.getMessage(), e);
        }
        return out;
    }

    /** The rows the model's stock facts name absent from its tree ("tree absent ROW", every one). */
    static List<String> absent(String model) {
        List<String> out = new ArrayList<>();
        String c = codename(model);
        if (c == null) return out;
        try {
            File gsi = new File(System.getProperty("lumen.gsi", "."));
            List<File> dirs = new ArrayList<>();
            dirs.add(new File(gsi, "devices/" + c + "/research"));
            for (String fam : Check.families(gsi, c)) dirs.add(new File(gsi, fam + "/research"));
            for (File d : dirs) {
                File[] fs = d.listFiles((x, n) -> n.startsWith("stock_") && n.endsWith(".tsv"));
                if (fs == null) continue;
                for (File f : fs) for (String line : java.nio.file.Files.readAllLines(f.toPath(), java.nio.charset.StandardCharsets.UTF_8)) {
                    String[] w = line.split("\t", -1);
                    if (w.length >= 3 && "tree".equals(w[0]) && "absent".equals(w[1])) out.add(w[2]);
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("the stock facts of " + model + ": " + e.getMessage(), e);
        }
        return out;
    }

    /** The codename of a family model code, null for any other. */
    static String codename(String model) {
        for (String[] p : PAIRS) if (p[1].equals(model)) return p[0];
        return null;
    }

    static final java.util.Set<String> RS30 = rs30Members();

    private static java.util.Set<String> rs30Members() {
        try {
            return new java.util.HashSet<>(Check.members(new File(System.getProperty("lumen.gsi", ".")), "rs30"));
        } catch (Exception e) {
            throw new IllegalStateException("the rs30 family: " + e.getMessage(), e);
        }
    }

    /** Whether the model's stock tree is the RS30 one (a member of vendors/xgimi/lines/rs30: G0155 and the models whose stock
     *  facts list only how their tree differs from it): no Boost row, no dynamic black tuning, no high altitude, no serial
     *  page, the vendor's f/2.0 picture modes. */
    static boolean rs30(String model) {
        String c = codename(model);
        return c != null && RS30.contains(c);
    }

    /** The model's stock iris options in its tree's map order: its own iris node where its stock facts name one, else
     *  the family tree's (RS30: athena3ultramax, X50 and TITAN: diana). */
    static List<String> iris(String model, List<String> rs30, List<String> x50) {
        String[] t = tree(model).get("iris");
        if (t != null) return java.util.Arrays.asList(t[1].trim().split("\\s+"));
        return rs30(model) ? rs30 : x50;
    }

    /** Two stops of the model's iris other than f/2.0 and dynamic, in map order: [0] the one a stand reads, [1] the one
     *  it sets (f3 / f4 on the six step iris, f3_5 / f5 on the single iris). */
    static String[] irisStops(List<String> options) {
        List<String> s = new ArrayList<>();
        for (String o : options) if (!"f2".equals(o) && !"dynamic".equals(o)) s.add(o);
        return new String[] {s.get(0), s.get(1)};
    }

    private static String[][] load() {
        try {
            File gsi = new File(System.getProperty("lumen.gsi", "."));
            List<String[]> out = new ArrayList<>();
            for (String c : Check.members(gsi, "mt9681")) {
                for (String line : Check.descriptor(gsi, "devices/" + c + "/device.conf").split("\n")) {
                    if (line.startsWith("models=")) out.add(new String[] {c, line.substring(7).trim().split("\\s+")[0]});
                }
            }
            return out.toArray(new String[0][]);
        } catch (Exception e) {
            throw new IllegalStateException("the family models: " + e.getMessage(), e);
        }
    }

    private static String[] column(int i) {
        String[] out = new String[PAIRS.length];
        for (int j = 0; j < PAIRS.length; j++) out[j] = PAIRS[j][i];
        return out;
    }
}
