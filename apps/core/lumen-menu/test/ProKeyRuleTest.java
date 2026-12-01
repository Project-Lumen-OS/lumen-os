// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;

/**
 * A remote key given one professional picture setting (2026-11-30, ProKeyRule): the rule alone, then every
 * profile whose professional page is built from the profile (the X50 family's picture.settings): every row of the page
 * takes a key (switch, bar or page), none is missing, no name twice, only the one-shot rows (reset, delete) take none.
 * The device pages (picture.pro of the gmpf families and the Play 6) are checked by test/prokeys/pages.py.
 *   java org.lumen.menu.ProKeyRuleTest ROOT [TABLE_OUT]
 */
public final class ProKeyRuleTest {
    private static int fails;
    /** Profile rows that are no row of their own on the page or a list (ProKeyRule.kindOf): no key, by design. */
    private static final Set<String> NO_ROW = new HashSet<>(Arrays.asList(FeatureId.PICTURE_CUSTOM_NEW.id, FeatureId.BOOST.id,
            FeatureId.LAMP.id, FeatureId.PICTURE_MODE.id, FeatureId.PICTURE_ANTI_RBE_MODE.id, FeatureId.PROJECTION_MODE.id));

    private static void ok(String what, boolean cond) {
        if (cond) {
            System.out.println("ok   " + what);
        } else {
            fails++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] a) throws Exception {
        rule();
        TreeMap<String, String> table = new TreeMap<>();
        int pages = 0;
        for (File d : new File(a[0], "devices").listFiles()) {
            File j = new File(d, "menu.json");
            if (!j.isFile()) continue;
            String t = profile(d.getName(), MenuProfile.parse(new String(Files.readAllBytes(j.toPath()), StandardCharsets.UTF_8)));
            if (t != null) { table.put(d.getName(), t); pages++; }
        }
        ok("profiles with a professional page of their own rows: " + pages, pages > 0);
        if (a.length > 1) {
            try (PrintWriter w = new PrintWriter(a[1], "UTF-8")) {
                for (String m : table.keySet()) w.println(m + "\t" + table.get(m));
            }
        }
        if (fails > 0) {
            System.out.println("ProKeyRuleTest: " + fails + " FAILED");
            System.exit(1);
        }
        System.out.println("ProKeyRuleTest: all ok");
    }

    static void rule() {
        ok("a switch flips", ProKeyRule.kind(true, false, false, false) == ProKeyRule.Kind.FLIP);
        ok("a slider or a choice in place gets the bar", ProKeyRule.kind(false, true, false, false) == ProKeyRule.Kind.BAR);
        ok("a row with a chevron opens its page", ProKeyRule.kind(false, false, true, true) == ProKeyRule.Kind.OPEN);
        ok("a one-shot row (no chevron) takes no key", ProKeyRule.kind(false, false, true, false) == null);
        ok("a header or a note takes no key", ProKeyRule.kind(false, false, false, false) == null);
        List<String> keys = Arrays.asList("a", null, "b", "a", "c", "d");
        List<ProKeyRule.Kind> kinds = Arrays.asList(ProKeyRule.Kind.FLIP, ProKeyRule.Kind.BAR, ProKeyRule.Kind.BAR,
                ProKeyRule.Kind.BAR, null, ProKeyRule.Kind.OPEN);
        ok("offered: page order, no row without a name or a kind, a name once", ProKeyRule.offered(keys, kinds).equals(Arrays.asList(0, 2, 5)));
        ok("the key of the bar on screen closes it", ProKeyRule.closesOwnBar("picture.gamma", "picture.gamma"));
        ok("another key does not close it as its own", !ProKeyRule.closesOwnBar("picture.gamma", "picture.noise")
                && !ProKeyRule.closesOwnBar(null, "picture.noise"));
        ok("read: a switch flips with no window", ProKeyRule.act(ProKeyRule.Kind.FLIP, true, true, false, false) == ProKeyRule.Act.FLIP);
        ok("read: a slider or a choice shows the bar", ProKeyRule.act(ProKeyRule.Kind.BAR, true, true, false, false) == ProKeyRule.Act.BAR);
        for (ProKeyRule.Kind k : new ProKeyRule.Kind[]{ProKeyRule.Kind.FLIP, ProKeyRule.Kind.BAR}) {
            ok("read " + k + ": hidden now = nothing", ProKeyRule.act(k, false, true, false, false) == ProKeyRule.Act.NOTHING);
            ok("read " + k + ": greyed now = nothing", ProKeyRule.act(k, true, false, false, false) == ProKeyRule.Act.NOTHING);
            ok("read " + k + ": the page refused (AI mode) = nothing", ProKeyRule.act(k, true, true, true, false) == ProKeyRule.Act.NOTHING);
            ok("read " + k + ": stock keeps the row closed = nothing", ProKeyRule.act(k, true, true, false, true) == ProKeyRule.Act.NOTHING);
        }
        ok("read: a page row never acts after a read (it opens at once)", ProKeyRule.act(ProKeyRule.Kind.OPEN, true, true, false, false) == ProKeyRule.Act.NOTHING);
        ok("bar: RIGHT +1, LEFT -1", ProKeyRule.step(ProKeyRule.DPAD_RIGHT, false) == 1 && ProKeyRule.step(ProKeyRule.DPAD_LEFT, false) == -1);
        ok("bar: mirrored in a right to left language", ProKeyRule.step(ProKeyRule.DPAD_RIGHT, true) == -1 && ProKeyRule.step(ProKeyRule.DPAD_LEFT, true) == 1);
        ok("bar: UP, DOWN, OK do not step", ProKeyRule.step(ProKeyRule.DPAD_UP, false) == 0 && ProKeyRule.step(ProKeyRule.DPAD_DOWN, true) == 0
                && ProKeyRule.step(ProKeyRule.DPAD_CENTER, false) == 0);
        ok("bar: OK, ENTER, UP, DOWN close it", ProKeyRule.closes(ProKeyRule.DPAD_CENTER) && ProKeyRule.closes(ProKeyRule.ENTER)
                && ProKeyRule.closes(ProKeyRule.NUMPAD_ENTER) && ProKeyRule.closes(ProKeyRule.DPAD_UP) && ProKeyRule.closes(ProKeyRule.DPAD_DOWN));
        ok("bar: LEFT, RIGHT, BACK (4) and media keys are not its close keys", !ProKeyRule.closes(ProKeyRule.DPAD_LEFT)
                && !ProKeyRule.closes(ProKeyRule.DPAD_RIGHT) && !ProKeyRule.closes(4) && !ProKeyRule.closes(85));
        ok("the bar goes 3 s after the last key", ProKeyRule.HIDE_MS == 3_000);
        // a choice of exactly off, on is drawn as a switch (MenuController.switchChoice): it flips; any other choice steps
        MenuProfile two = MenuProfile.parse("{\"schema\": 1, \"device\": \"t\", \"model\": \"T\", \"adapter\": \"a\", \"features\": {"
                + "\"picture.memc\": {\"options\": [\"off\", \"on\"]}, \"hdmi.range\": {\"options\": [\"auto\", \"full\", \"limited\"]}},"
                + " \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}");
        ok("an off / on choice flips with no bar", ProKeyRule.kindOf(FeatureId.PICTURE_MEMC, two) == ProKeyRule.Kind.FLIP);
        ok("a choice of more values gets the bar", ProKeyRule.kindOf(FeatureId.HDMI_RANGE, two) == ProKeyRule.Kind.BAR);
    }

    /** One profile: its professional page of profile rows, every row with its key kind; null without such a page. */
    static String profile(String model, MenuProfile p) {
        MenuSpec spec = MenuSpec.of(p);
        FeatureId page = null;
        for (FeatureId f : new FeatureId[]{FeatureId.PICTURE_SETTINGS, FeatureId.PICTURE_PRO}) {
            if (spec.pages.containsKey(f)) page = f;
        }
        boolean device = p.has(FeatureId.PICTURE_PRO) && FeatureId.PICTURE_PRO.kind != FeatureKind.PAGE;
        if (page == null) {
            ok(model + ": the professional page is a device page (picture.pro, test/prokeys/pages.py) or none", device || !p.has(FeatureId.PICTURE_SETTINGS));
            return null;
        }
        List<String> keys = new ArrayList<>();
        List<ProKeyRule.Kind> kinds = new ArrayList<>();
        List<String> none = new ArrayList<>();
        for (FeatureId f : spec.pageRowsOf(page)) {
            if (f == FeatureId.PICTURE_PQ) {                // one slider row per picture slider (MenuController.addRow)
                for (String item : p.items(f)) { keys.add(FeatureId.pq(item).id); kinds.add(ProKeyRule.Kind.BAR); }
                continue;
            }
            ProKeyRule.Kind k = ProKeyRule.kindOf(f, p);
            if (f.kind == FeatureKind.ACTION || f.kind == FeatureKind.INFO) {
                ok(model + ": the one-shot row " + f.id + " takes no key", k == null);
            }
            if (f.kind == FeatureKind.TOGGLE) ok(model + ": the switch " + f.id + " flips with no bar", k == ProKeyRule.Kind.FLIP);
            if (f.kind == FeatureKind.CHOICE && p.options(f).equals(Arrays.asList("off", "on"))) {
                ok(model + ": the off / on choice " + f.id + " is a switch: it flips with no bar", k == ProKeyRule.Kind.FLIP);
            }
            keys.add(f.id);
            kinds.add(k);
            if (k == null) none.add(f.id + ":" + f.kind);
        }
        List<Integer> offered = ProKeyRule.offered(keys, kinds);
        Set<String> unique = new HashSet<>(keys);
        ok(model + ": every row of " + page.id + " has its own name (" + keys.size() + " rows)", unique.size() == keys.size());
        boolean onlyOneShot = true;
        for (String n : none) {
            onlyOneShot &= n.endsWith(":ACTION") || n.endsWith(":INFO") || NO_ROW.contains(n.substring(0, n.indexOf(':')));
        }
        ok(model + ": every setting row takes a key, only one-shot or list rows do not " + none, onlyOneShot);
        ok(model + ": offered = every row with a kind (" + offered.size() + ")", offered.size() == keys.size() - none.size());
        StringBuilder t = new StringBuilder();
        for (int i = 0; i < keys.size(); i++) {
            t.append(i == 0 ? "" : " ").append(keys.get(i)).append('=').append(kinds.get(i) == null ? "none" : kinds.get(i));
        }
        return t.toString();
    }
}
