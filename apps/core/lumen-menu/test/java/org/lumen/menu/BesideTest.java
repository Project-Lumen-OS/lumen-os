// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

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
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

/**
 * Beside: where the row of a module of the Store stands, next to the rows of the menu that it works with: the first anchor that is shown,
 * behind the anchor's own lines and the module rows before it in the order of their keys. Then the places of two made-up modules
 * (fixtures/modules, named like real ones) on every model, recorded.
 */
final class BesideTest {
    private static final File MODULES = new File(System.getProperty("lumen.root"), "apps/core/lumen-menu/test/fixtures/modules");

    @Test void theFirstAnchorShownWins() {
        Set<String> shown = new HashSet<>(Arrays.asList("picture.dynamic_black", "picture.hdr"));
        assertWithMessage("the first anchor shown wins")
                .that(Beside.pick(Arrays.asList("picture.black_tuning", "picture.dynamic_black", "picture.hdr"), shown::contains)).isEqualTo("picture.dynamic_black");
        assertWithMessage("none shown: the section's end")
                .that(Beside.pick(Arrays.asList("picture.black_tuning"), shown::contains) == null
                        && Beside.pick(Collections.emptyList(), shown::contains) == null && Beside.pick(null, shown::contains) == null).isTrue();
    }

    @Test void aRowStandsBehindTheLinesOfItsAnchorAndTheModulesBeforeIt() {
        String h = Beside.HEADER, r = Beside.ROW, b = "org.lumen.module.b/black_frame", c = "org.lumen.module.c/clip",
                d = "org.lumen.module.d/dynamic_light";
        // header, dynamic contrast, DBLE + its note, black tuning, header, a reset
        List<String> page = Arrays.asList(h, "picture.dynamic_contrast", "picture.dynamic_black", "picture.dynamic_black",
                null, "picture.black_tuning", h, r);
        Set<String> none = Collections.emptySet();
        assertWithMessage("right after the anchor and its lines (a note, a summary)").that(Beside.insertAt(page, 2, none, b) == 5).isTrue();
        assertWithMessage("the last row of a group: before the next header").that(Beside.insertAt(page, 5, none, b) == 6).isTrue();
        assertWithMessage("the last row of a page: at its end").that(Beside.insertAt(Arrays.asList(h, "picture.hdr"), 1, none, b) == 2).isTrue();
        assertWithMessage("not an index of the page: -1").that(Beside.insertAt(page, -1, none, b) == -1 && Beside.insertAt(page, 8, none, b) == -1).isTrue();
        // DBLE, then module b with its summary line, then module d
        List<String> placed = Arrays.asList(h, "picture.dynamic_black", b, null, d, "picture.black_tuning");
        Set<String> both = new HashSet<>(Arrays.asList(b, d));
        assertWithMessage("several modules beside one anchor: key order (c between b and d)").that(Beside.insertAt(placed, 1, both, c) == 4).isTrue();
        assertWithMessage("a key before every placed one: right after the anchor").that(Beside.insertAt(placed, 1, both, "org.lumen.module.a/x") == 2).isTrue();
        assertWithMessage("a key after every placed one: after the last with its lines")
                .that(Beside.insertAt(placed, 1, both, "org.lumen.module.z/x") == 5).isTrue();
        assertWithMessage("rows of other anchors are not skipped").that(Beside.insertAt(placed, 1, Collections.singleton(b), "org.lumen.module.z/x") == 4).isTrue();
        assertWithMessage("a row without a key ends the anchor's lines").that(Beside.insertAt(Arrays.asList("picture.hdr", r, null), 0, none, b) == 1).isTrue();
    }

    /** Every module's places (module folder -> row id -> anchors) and its rows' sections (row id -> section). */
    private static Map<String, Map<String, List<String>>> places(Map<String, Map<String, String>> sections) throws Exception {
        Map<String, Map<String, List<String>>> out = new LinkedHashMap<>();
        for (File m : modules()) {
            File p = new File(m, "assets/lumen_module/places.tsv"), rows = new File(m, "assets/lumen_module/rows.tsv");
            if (!p.isFile() || !rows.isFile()) continue;
            Map<String, String> sec = new LinkedHashMap<>();
            for (String[] f : lines(rows)) if (f[0].equals("row")) sec.put(f[2], f[1]);
            Map<String, List<String>> at = new LinkedHashMap<>();
            for (String[] f : lines(p)) {
                assertWithMessage(m.getName() + " places: a beside line of a row of its rows file")
                        .that(f[0].equals("beside") && f.length >= 3 && sec.containsKey(f[1])).isTrue();
                at.put(f[1], new ArrayList<>(Arrays.asList(f).subList(2, f.length)));
                for (String anchor : at.get(f[1])) assertWithMessage(m.getName() + " places: the menu knows the row " + anchor).that(FeatureId.known(anchor)).isNotNull();
            }
            out.put(m.getName(), at);
            sections.put(m.getName(), sec);
        }
        return out;
    }

    private static File[] modules() {
        File[] all = MODULES.listFiles();
        Arrays.sort(all);
        return all;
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
    private static String where(MenuSpec spec, FeatureId f) {
        if (!spec.profile.has(f)) return null;
        for (FeatureId page : spec.pages.keySet()) if (spec.pageRowsOf(page).contains(f)) return "page " + page.id;
        for (String sec : spec.sections.keySet()) if (spec.rowsOf(sec).contains(f)) return "section " + sec;
        return null;
    }

    /**
     * Every row of every Store module, also the modules that name no place (General's and the developer page's rows end
     * at their section), has its section in every model's profile: the menu puts a module's row on a section page of
     * the profile and says "not shown: this profile has no such section" (MenuPages.place) for any other, so a
     * profile without the section would hide the row for good, quietly. A projector without a page for the picture has no
     * module for the picture. The places snapshot above lists only the
     * modules with places, and prints the section of a row whatever the profile has.
     */
    @Test void everyModelHasTheSectionOfEveryModuleRow() throws Exception {
        Map<String, Set<String>> sections = new LinkedHashMap<>();
        for (File m : modules()) {
            File rows = new File(m, "assets/lumen_module/rows.tsv");
            if (!rows.isFile()) continue;
            Set<String> own = new HashSet<>();
            for (String[] f : lines(rows)) if (f[0].equals("row") && f.length > 2) own.add(f[1]);
            sections.put(m.getName(), own);
        }
        assertWithMessage("there are modules with rows in " + MODULES.getName()).that(sections.isEmpty()).isFalse();
        for (Model dev : Model.all()) {
            MenuSpec spec = dev.spec;
            List<String> lost = new ArrayList<>();
            for (Map.Entry<String, Set<String>> m : sections.entrySet()) {
                for (String s : m.getValue()) if (!spec.hasSection(s) && (!s.equals(MenuSpec.PICTURE) || Model.withPicture().contains(dev))) lost.add(m.getKey() + " (" + s + ")");
            }
            assertWithMessage(dev + ": the profile has the section of every Store module row" + (lost.isEmpty() ? "" : ", not shown: " + lost))
                    .that(lost.isEmpty()).isTrue();
        }
    }

    @Test void whereEveryRowWithPlacesStandsOnEveryModel() throws Exception {
        Map<String, Map<String, String>> sections = new LinkedHashMap<>();
        Map<String, Map<String, List<String>>> places = places(sections);
        assertWithMessage("there are modules with places in " + MODULES.getName()).that(places.isEmpty()).isFalse();
        StringBuilder out = new StringBuilder("# MODULE/ROW<TAB>where it stands<TAB>the models: every row with places, by the rule of the menu (BesideTest). At run\n"
                + "# time MenuPages.place also needs the projector to show the row that it stands beside.\n");
        Map<String, List<String>> models = new TreeMap<>();
        for (Model dev : Model.all()) {
            MenuSpec spec = dev.spec;
            for (Map.Entry<String, Map<String, List<String>>> m : places.entrySet()) {
                for (Map.Entry<String, List<String>> r : m.getValue().entrySet()) {
                    // as MenuPages.findAnchor: the first anchor that this model has a row for wins
                    String at = null;
                    for (String anchor : r.getValue()) for (FeatureId f : FeatureId.ofKey(anchor)) {
                        String w = at == null ? where(spec, f) : null;
                        if (w != null) at = "beside " + f.id + " (" + w + ")";
                    }
                    if (at == null) at = "the end of " + sections.get(m.getKey()).get(r.getKey());
                    models.computeIfAbsent(m.getKey() + "/" + r.getKey() + "\t" + at, k -> new ArrayList<>()).add(dev.code);
                }
            }
        }
        for (Map.Entry<String, List<String>> e : models.entrySet()) out.append(e.getKey()).append('\t').append(String.join(" ", e.getValue())).append('\n');
        MenuSnapshot.RECORDED.same("places/modules.txt", out.toString());
    }
}
