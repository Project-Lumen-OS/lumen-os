// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Beside: where the row of a module of Lumen Store stands, beside the stock rows it works with. The rule
 * (an anchor's own row or a family page's short key, the first anchor shown, the place after the anchor's lines and
 * the module rows before it in key order), then every model of the tree against the places of a folder of modules
 * (ID/assets/lumen_module/places.tsv): where each placed row stands. Here these are the two made-up modules of
 * test/fixtures/modules, which name what the real ones do, and the answer is test/snapshots/places/modules.txt (run.sh
 * --update rewrites it; review the diff line by line). The repository lumen-modules runs this class with its own modules.
 */
public final class BesideTest {
    private static int failed;

    static void ok(String what, boolean good) {
        System.out.println((good ? "ok   " : "FAIL ") + "beside: " + what);
        if (!good) failed++;
    }

    public static void main(String[] a) throws Exception {
        rule();
        // TREE MODULES SNAPSHOT [--update]: the checkout with the finished menus, the folder of the modules, the file to compare with
        File gsi = new File(a[0]), modules = new File(a[1]);
        snapshot(gsi, modules, new File(a[2]), a.length > 3 && "--update".equals(a[3]));
        sectionsOfEveryRow(gsi, modules);
        if (failed > 0) {
            System.out.println("beside: " + failed + " FAILED");
            System.exit(1);
        }
    }

    static void rule() {
        ok("a row of the profile is its feature id", Beside.matches("picture.dynamic_black", "picture.dynamic_black"));
        ok("a family page's row is the feature's last word", Beside.matches("dynamic_black", "picture.dynamic_black")
                && Beside.matches("hdr_mapping", "picture.hdr_mapping"));
        ok("another feature's last word is not it", !Beside.matches("black", "picture.dynamic_black")
                && !Beside.matches("dynamic_black", "picture.black_tuning"));
        ok("a profile row of another section is not it", !Beside.matches("sound.dynamic_black", "picture.dynamic_black"));
        ok("a module's row (PACKAGE/ID) is never an anchor", !Beside.matches("org.lumen.module.b/dynamic_black", "picture.dynamic_black")
                && !Beside.matches("org.lumen.module.b/x", "org.lumen.module.b/x"));
        ok("no key, no anchor", !Beside.matches(null, "picture.hdr") && !Beside.matches("", "picture.hdr") && !Beside.matches("hdr", null));
        ok("a bare anchor word matches only itself", Beside.matches("hdr", "hdr") && !Beside.matches("x.hdr", "hdr"));

        Set<String> shown = new HashSet<>(Arrays.asList("picture.dynamic_black", "picture.hdr"));
        ok("the first anchor shown wins", "picture.dynamic_black".equals(Beside.pick(
                Arrays.asList("picture.black_tuning", "picture.dynamic_black", "picture.hdr"), shown::contains)));
        ok("none shown: the section's end", Beside.pick(Arrays.asList("picture.black_tuning"), shown::contains) == null
                && Beside.pick(Collections.emptyList(), shown::contains) == null && Beside.pick(null, shown::contains) == null);

        String h = Beside.HEADER, r = Beside.ROW, b = "org.lumen.module.b/black_frame", c = "org.lumen.module.c/clip",
                d = "org.lumen.module.d/dynamic_light";
        // header, dynamic contrast, DBLE + its note, black tuning, header, a reset
        List<String> page = Arrays.asList(h, "picture.dynamic_contrast", "picture.dynamic_black", "picture.dynamic_black",
                null, "picture.black_tuning", h, r);
        Set<String> none = Collections.emptySet();
        ok("right after the anchor and its lines (a note, a summary)", Beside.insertAt(page, 2, none, b) == 5);
        ok("the last row of a group: before the next header", Beside.insertAt(page, 5, none, b) == 6);
        ok("the last row of a page: at its end", Beside.insertAt(Arrays.asList(h, "picture.hdr"), 1, none, b) == 2);
        ok("not an index of the page: -1", Beside.insertAt(page, -1, none, b) == -1 && Beside.insertAt(page, 8, none, b) == -1);
        // DBLE, then module b with its summary line, then module d
        List<String> placed = Arrays.asList(h, "picture.dynamic_black", b, null, d, "picture.black_tuning");
        Set<String> both = new HashSet<>(Arrays.asList(b, d));
        ok("several modules beside one anchor: key order (c between b and d)", Beside.insertAt(placed, 1, both, c) == 4);
        ok("a key before every placed one: right after the anchor", Beside.insertAt(placed, 1, both, "org.lumen.module.a/x") == 2);
        ok("a key after every placed one: after the last with its lines", Beside.insertAt(placed, 1, both, "org.lumen.module.z/x") == 5);
        ok("rows of other anchors are not skipped", Beside.insertAt(placed, 1, Collections.singleton(b), "org.lumen.module.z/x") == 4);
        ok("a row without a key ends the anchor's lines", Beside.insertAt(Arrays.asList("picture.hdr", r, null), 0, none, b) == 1);
    }

    /** Every module's places (module folder -> row id -> anchors) and its rows' sections (row id -> section). */
    static Map<String, Map<String, List<String>>> places(File modules, Map<String, Map<String, String>> sections) throws Exception {
        Map<String, Map<String, List<String>>> out = new LinkedHashMap<>();
        File[] mods = modules.listFiles();
        if (mods == null) return out;
        Arrays.sort(mods);
        for (File m : mods) {
            File p = new File(m, "assets/lumen_module/places.tsv"), rows = new File(m, "assets/lumen_module/rows.tsv");
            if (!p.isFile() || !rows.isFile()) continue;
            Map<String, String> sec = new LinkedHashMap<>();
            for (String[] f : lines(rows)) if (f[0].equals("row")) sec.put(f[2], f[1]);
            Map<String, List<String>> at = new LinkedHashMap<>();
            for (String[] f : lines(p)) {
                ok(m.getName() + " places: a beside line of a row of its rows file", f[0].equals("beside") && f.length >= 3 && sec.containsKey(f[1]));
                at.put(f[1], new ArrayList<>(Arrays.asList(f).subList(2, f.length)));
                for (String anchor : at.get(f[1])) ok(m.getName() + " places: the menu knows the row " + anchor, FeatureId.known(anchor) != null);
            }
            out.put(m.getName(), at);
            sections.put(m.getName(), sec);
        }
        return out;
    }

    private static List<String[]> lines(File f) throws Exception {
        List<String[]> out = new ArrayList<>();
        for (String l : new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).split("\n")) {
            int hash = l.indexOf('#');
            if (hash >= 0) l = l.substring(0, hash);
            l = l.trim();
            if (!l.isEmpty()) out.add(l.split("[ \t]+"));
        }
        return out;
    }

    /** Where {@code f} stands in {@code spec}: its section, or the page of the profile that lists it; null when nowhere. */
    static String where(MenuSpec spec, FeatureId f) {
        if (f == null || !spec.profile.has(f)) return null;
        for (FeatureId page : spec.pages.keySet()) if (spec.pageRowsOf(page).contains(f)) return "page " + page.id;
        for (String sec : spec.sections.keySet()) if (spec.rowsOf(sec).contains(f)) return "section " + sec;
        return null;
    }

    /**
     * Every row of every Store module, also the modules that name no place (General's and the developer page's rows end
     * at their section), has its section in every model's profile: the menu puts a module's row on a section page of
     * the profile and says "not shown: this profile has no such section" (MenuController.place) for any other, so a
     * profile without the section would hide the row for good, quietly. The places snapshot above lists only the
     * modules with places, and prints the section of a row whatever the profile has.
     */
    static void sectionsOfEveryRow(File gsi, File modules) throws Exception {
        Map<String, Set<String>> sections = new LinkedHashMap<>();
        File[] mods = modules.listFiles();
        if (mods == null) mods = new File[0];
        Arrays.sort(mods);
        for (File m : mods) {
            File rows = new File(m, "assets/lumen_module/rows.tsv");
            if (!rows.isFile()) continue;
            Set<String> own = new HashSet<>();
            for (String[] f : lines(rows)) if (f[0].equals("row") && f.length > 2) own.add(f[1]);
            sections.put(m.getName(), own);
        }
        ok("there are modules with rows in " + modules.getName(), !sections.isEmpty());
        List<String> devs = new ArrayList<>();
        for (File d : new File(gsi, "devices").listFiles()) if (new File(d, "menu.json").isFile()) devs.add(d.getName());
        Collections.sort(devs);
        for (String dev : devs) {
            MenuProfile p = MenuProfile.parse(new String(Files.readAllBytes(new File(gsi, "devices/" + dev + "/menu.json").toPath()),
                    StandardCharsets.UTF_8));
            if (!p.ok()) { ok(dev + ": a valid profile", false); continue; }
            MenuSpec spec = MenuSpec.of(p);
            List<String> lost = new ArrayList<>();
            for (Map.Entry<String, Set<String>> m : sections.entrySet()) {
                for (String s : m.getValue()) if (!spec.hasSection(s)) lost.add(m.getKey() + " (" + s + ")");
            }
            ok(dev + ": the profile has the section of every Store module row" + (lost.isEmpty() ? "" : ", not shown: " + lost), lost.isEmpty());
        }
    }

    static void snapshot(File gsi, File modules, File expected, boolean update) throws Exception {
        Map<String, Map<String, String>> sections = new LinkedHashMap<>();
        Map<String, Map<String, List<String>>> places = places(modules, sections);
        ok("there are modules with places in " + modules.getName(), !places.isEmpty());
        List<String> devs = new ArrayList<>();
        for (File d : new File(gsi, "devices").listFiles()) if (new File(d, "menu.json").isFile()) devs.add(d.getName());
        Collections.sort(devs);
        StringBuilder out = new StringBuilder("# MODULE/ROW<TAB>where it stands<TAB>the models: every row with places, by the rule of the menu (BesideTest). At run\n"
                + "# time MenuController.place also needs the projector to show the row that it stands beside.\n");
        Map<String, List<String>> models = new java.util.TreeMap<>();
        for (String dev : devs) {
            String j = new String(Files.readAllBytes(new File(gsi, "devices/" + dev + "/menu.json").toPath()), StandardCharsets.UTF_8);
            MenuProfile p = MenuProfile.parse(j);
            if (!p.ok()) { ok(dev + ": a valid profile", false); continue; }
            MenuSpec spec = MenuSpec.of(p);
            boolean familyPage = spec.profile.has(FeatureId.PICTURE_PRO) && FeatureId.PICTURE_PRO.kind == FeatureKind.SCREEN;
            for (Map.Entry<String, Map<String, List<String>>> m : places.entrySet()) {
                for (Map.Entry<String, List<String>> r : m.getValue().entrySet()) {
                    // the run-time order (MenuController.findAnchor): each anchor as a row of the profile, else on the
                    // family's own professional page by its last word, the first one found wins
                    String hit = null;
                    List<String> words = new ArrayList<>();
                    for (String anchor : r.getValue()) {
                        String w = where(spec, FeatureId.known(anchor));
                        if (w != null) { hit = "beside " + anchor + " (" + w + ")"; break; }
                        if (familyPage) words.add(anchor.substring(anchor.lastIndexOf('.') + 1));
                    }
                    String at = hit != null ? hit : "the end of " + sections.get(m.getKey()).get(r.getKey());
                    if (!words.isEmpty()) at = "the family's professional page beside the first of " + words + " it shows, else " + at;
                    models.computeIfAbsent(m.getKey() + "/" + r.getKey() + "\t" + at, k -> new ArrayList<>()).add(dev);
                }
            }
        }
        for (Map.Entry<String, List<String>> e : models.entrySet()) out.append(e.getKey()).append('\t').append(String.join(" ", e.getValue())).append('\n');
        String now = out.toString();
        if (update) {
            Files.createDirectories(expected.toPath().getParent());
            Files.write(expected.toPath(), now.getBytes(StandardCharsets.UTF_8));
            System.out.println("updated " + expected);
            return;
        }
        String was = expected.isFile() ? new String(Files.readAllBytes(expected.toPath()), StandardCharsets.UTF_8) : "";
        if (!was.equals(now)) {
            Set<String> a = new java.util.TreeSet<>(Arrays.asList(was.split("\n"))), b = new java.util.TreeSet<>(Arrays.asList(now.split("\n")));
            for (String l : a) if (!b.contains(l)) System.out.println("- " + l);
            for (String l : b) if (!a.contains(l)) System.out.println("+ " + l);
        }
        ok("every model: the places snapshot equals " + expected.getName(), was.equals(now));
    }
}
