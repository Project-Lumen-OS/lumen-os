// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The lens iris row (picture.iris) and its light level rule (IrisRule, stock DisplayMutexManager.setDlpLumenLevel):
 * java org.lumen.menu.IrisRuleTest &lt;gsi root&gt;.
 */
public final class IrisRuleTest {
    private static int pass, fail;

    private static void check(boolean ok, String what) {
        if (ok) pass++;
        else { fail++; System.out.println("FAIL " + what); }
    }

    private static MenuProfile parse(String features) {
        return MenuProfile.parse("{\"schema\": 1, \"device\": \"t\", \"model\": \"T\", \"adapter\": \"a\", \"features\": {" + features
                + "}, \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}");
    }

    private static MenuState iris(String v) { return MenuState.builder().put(FeatureId.PICTURE_IRIS, v).build(); }

    private static String note(MenuProfile p, FeatureId f, MenuState s) {
        ProjectorFeatures.Note n = IrisRule.blocked(p, f, s);
        return n == null ? null : n.res;
    }

    private static String read(Path p) throws Exception { return new String(Files.readAllBytes(p), StandardCharsets.UTF_8); }

    public static void main(String[] a) throws Exception {
        Path root = Paths.get(a[0]);
        Path mod = root.resolve("apps/core/lumen-menu");
        MenuProfile both = parse("\"lamp\": {\"min\": 1, \"max\": 10}, "
                + "\"picture.iris\": {\"options\": [\"dynamic\", \"f2\", \"f3\", \"f4\", \"f5_5\", \"f7\"]}");
        check(both.ok(), "a profile with the lamp and the iris is valid " + both.problems());
        // ---- the rule
        check("lumen_m_iris_lamp_dynamic".equals(note(both, FeatureId.LAMP, iris("dynamic"))), "dynamic iris holds the light level");
        check("lumen_m_iris_lamp_held".equals(note(both, FeatureId.LAMP, iris("f5_5"))), "f/5.5 holds the light level");
        check("lumen_m_iris_lamp_held".equals(note(both, FeatureId.LAMP, iris("f7"))), "f/7.0 holds the light level");
        for (String free : new String[] {"f2", "f3", "f4"}) {
            check(note(both, FeatureId.LAMP, iris(free)) == null, "the light level moves at " + free);
        }
        check(note(both, FeatureId.LAMP, MenuState.builder().build()) == null, "iris not read: the slider moves (nothing invented)");
        check(note(both, FeatureId.LAMP, iris("f9")) == null, "an unknown iris value holds nothing");
        // the single iris (RS30 Ultra G0170, stock picture_iris_ring_adjustment_athena3: 20, 35, 50, 0): f/5.0 holds the
        // light level as f/5.5 and f/7.0 do (stock setDlpLumenLevel refuses 50 and 51), f/3.5 leaves it free
        MenuProfile single = parse("\"lamp\": {\"min\": 1, \"max\": 10}, "
                + "\"picture.iris\": {\"options\": [\"f2\", \"f3_5\", \"f5\", \"dynamic\"]}");
        check(single.ok(), "a profile with the single iris is valid " + single.problems());
        check("lumen_m_iris_lamp_held".equals(note(single, FeatureId.LAMP, iris("f5"))), "f/5.0 holds the light level");
        check(note(single, FeatureId.LAMP, iris("f3_5")) == null && note(single, FeatureId.LAMP, iris("f2")) == null,
                "the light level moves at f/2.0 and f/3.5");
        check("lumen_m_iris_lamp_dynamic".equals(note(single, FeatureId.LAMP, iris("dynamic"))), "single iris: dynamic holds it");
        MenuProfile g0170 = MenuProfile.parse(read(root.resolve("devices/g0170/menu.json")));
        check(g0170.options(FeatureId.PICTURE_IRIS).equals(Arrays.asList("f2", "f3_5", "f5", "dynamic")),
                "g0170 iris options = the stock picture_iris_ring_adjustment_athena3 map order");
        check(note(both, FeatureId.LAMP, null) == null, "no state yet: allowed");
        check(note(both, FeatureId.PQ_BRIGHTNESS, iris("dynamic")) == null, "the picture brightness slider is not the light level");
        check(note(both, FeatureId.PICTURE_IRIS, iris("dynamic")) == null, "the iris row itself is never refused by the rule");
        MenuProfile lampOnly = parse("\"lamp\": {\"min\": 1, \"max\": 10}");
        check(note(lampOnly, FeatureId.LAMP, iris("dynamic")) == null, "a model without the iris row: no iris refusal");
        check(note(null, FeatureId.LAMP, iris("dynamic")) == null, "no profile: allowed");
        check("lumen_m_iris_lamp_dynamic".equals(IrisRule.heldNote("dynamic")) && IrisRule.heldNote("f2") == null
                && IrisRule.heldNote(null) == null, "heldNote for the adapters");
        // ---- the level the light rows show (TITAN tester 2026-11-30: the last level stayed on the slider under the
        // dynamic iris): none while the iris holds the light, as stock BrightFactory clears the brightness row's value
        MenuState held7 = MenuState.builder().put(FeatureId.PICTURE_IRIS, "dynamic").number(FeatureId.LAMP, 7).build();
        MenuState free7 = MenuState.builder().put(FeatureId.PICTURE_IRIS, "f2").number(FeatureId.LAMP, 7).build();
        check(IrisRule.holdsLight(both, held7) && IrisRule.shownLevel(both, held7) == null, "dynamic iris: no level shown");
        for (String h : new String[] {"f5_5", "f7"}) {
            MenuState s = MenuState.builder().put(FeatureId.PICTURE_IRIS, h).number(FeatureId.LAMP, 4).build();
            check(IrisRule.holdsLight(both, s) && IrisRule.shownLevel(both, s) == null, h + ": no level shown");
        }
        MenuState single5 = MenuState.builder().put(FeatureId.PICTURE_IRIS, "f5").number(FeatureId.LAMP, 3).build();
        check(IrisRule.shownLevel(single, single5) == null, "single iris f/5.0: no level shown");
        check(!IrisRule.holdsLight(both, free7) && Integer.valueOf(7).equals(IrisRule.shownLevel(both, free7)),
                "f/2.0: the level read is shown");
        MenuState lamp7 = MenuState.builder().number(FeatureId.LAMP, 7).build();
        check(Integer.valueOf(7).equals(IrisRule.shownLevel(both, lamp7)), "iris not read: the level read is shown");
        check(Integer.valueOf(7).equals(IrisRule.shownLevel(lampOnly, held7)) && !IrisRule.holdsLight(lampOnly, held7),
                "a model without the iris row shows its level");
        check(IrisRule.shownLevel(both, null) == null && !IrisRule.holdsLight(both, null), "nothing read: no level, open");
        check(IrisRule.shownLevel(both, MenuState.builder().put(FeatureId.PICTURE_IRIS, "f2").build()) == null,
                "level not read: none shown");
        // the closed look: the light rows under a holding iris, nothing else (the device's own locks stay its own)
        check(LockedRow.locked(null, both, FeatureId.LAMP, held7), "light row closed under the dynamic iris");
        check(!LockedRow.locked(null, both, FeatureId.LAMP, free7), "light row open at f/2.0");
        check(!LockedRow.locked(null, both, FeatureId.PICTURE_IRIS, held7) && !LockedRow.locked(null, both, FeatureId.PQ_BRIGHTNESS, held7),
                "the iris row and the picture brightness stay open");
        check(!LockedRow.locked(null, lampOnly, FeatureId.LAMP, held7), "no iris row: the light row stays open");
        // ---- iris-laser-2-1130: the option "Allow lowering brightness at F5.5 and F7" (picture.iris_light, off = stock)
        // frees the light level at f/5.5 and f/7 only, up to the device's top there; the dynamic iris and the single
        // iris' f/5.0 keep holding it
        MenuProfile opt = parse("\"lamp\": {\"min\": 1, \"max\": 10}, "
                + "\"picture.iris\": {\"options\": [\"dynamic\", \"f2\", \"f3\", \"f4\", \"f5_5\", \"f7\"]}, \"picture.iris_light\": {}");
        check(opt.ok(), "a profile with the option is valid " + opt.problems());
        for (String h : new String[] {"f5_5", "f7"}) {
            MenuState on = MenuState.builder().put(FeatureId.PICTURE_IRIS, h).on(FeatureId.PICTURE_IRIS_LIGHT, true)
                    .number(FeatureId.LAMP, 6).top(FeatureId.LAMP, 7).build();
            MenuState noTop = MenuState.builder().put(FeatureId.PICTURE_IRIS, h).on(FeatureId.PICTURE_IRIS_LIGHT, true)
                    .number(FeatureId.LAMP, 6).build();
            MenuState off = MenuState.builder().put(FeatureId.PICTURE_IRIS, h).on(FeatureId.PICTURE_IRIS_LIGHT, false)
                    .number(FeatureId.LAMP, 6).top(FeatureId.LAMP, 7).build();
            MenuState unread = MenuState.builder().put(FeatureId.PICTURE_IRIS, h).number(FeatureId.LAMP, 6).build();
            check(note(opt, FeatureId.LAMP, on) == null && !IrisRule.holdsLight(opt, on)
                    && Integer.valueOf(6).equals(IrisRule.shownLevel(opt, on)) && !LockedRow.locked(null, opt, FeatureId.LAMP, on)
                    && IrisRule.narrowFree(opt, on, h), h + ", option on: the light row open with its level");
            check("lumen_m_iris_lamp_held".equals(note(opt, FeatureId.LAMP, off)) && IrisRule.shownLevel(opt, off) == null
                    && LockedRow.locked(null, opt, FeatureId.LAMP, off), h + ", option off: held as stock");
            check("lumen_m_iris_lamp_held".equals(note(opt, FeatureId.LAMP, unread)), h + ", option not read: held");
            check("lumen_m_iris_lamp_held".equals(note(opt, FeatureId.LAMP, noTop)) && !IrisRule.narrowFree(opt, noTop, h),
                    h + ", option on but no top from the device (no laser table for this picture mode): held as stock");
            check("lumen_m_iris_lamp_held".equals(note(both, FeatureId.LAMP, on)), h + ": a profile without the option row holds it");
        }
        MenuState dynOn = MenuState.builder().put(FeatureId.PICTURE_IRIS, "dynamic").on(FeatureId.PICTURE_IRIS_LIGHT, true)
                .top(FeatureId.LAMP, 7).build();
        check("lumen_m_iris_lamp_dynamic".equals(note(opt, FeatureId.LAMP, dynOn)) && !IrisRule.narrowFree(opt, dynOn, "dynamic"),
                "the dynamic iris holds the light with the option on");
        MenuProfile singleOpt = parse("\"lamp\": {\"min\": 1, \"max\": 10}, "
                + "\"picture.iris\": {\"options\": [\"f2\", \"f3_5\", \"f5\", \"dynamic\"]}, \"picture.iris_light\": {}");
        MenuState f5On = MenuState.builder().put(FeatureId.PICTURE_IRIS, "f5").on(FeatureId.PICTURE_IRIS_LIGHT, true).build();
        check("lumen_m_iris_lamp_held".equals(note(singleOpt, FeatureId.LAMP, f5On)), "the single iris' f/5.0 stays held");
        check(!IrisRule.narrowFree(null, f5On, "f5_5") && !IrisRule.narrowFree(opt, null, "f5_5"), "no profile or state: not free");
        // the top level a slider takes: the device's top (never above the stock light), else the profile's max
        MenuState top7 = MenuState.builder().put(FeatureId.PICTURE_IRIS, "f7").on(FeatureId.PICTURE_IRIS_LIGHT, true)
                .number(FeatureId.LAMP, 6).top(FeatureId.LAMP, 7).build();
        check(IrisRule.lampTop(top7, 1, 10) == 7 && Integer.valueOf(7).equals(top7.top(FeatureId.LAMP)), "the device's top: 7");
        check(IrisRule.lampTop(f5On, 1, 10) == 10 && IrisRule.lampTop(null, 1, 10) == 10, "no top: the profile's max");
        check(IrisRule.lampTop(MenuState.builder().top(FeatureId.LAMP, 12).build(), 1, 10) == 10
                && IrisRule.lampTop(MenuState.builder().top(FeatureId.LAMP, 0).build(), 1, 10) == 1, "a top within min..max");
        check(!IrisRule.boostPastEnd(top7, 1, 10) && IrisRule.boostPastEnd(f5On, 1, 10) && IrisRule.boostPastEnd(null, 1, 10)
                && IrisRule.boostPastEnd(MenuState.builder().top(FeatureId.LAMP, 10).build(), 1, 10),
                "Boost past the end only where the end is the profile's top, never past the device's 7");
        MenuState kept = top7.with(MenuState.builder().put(FeatureId.PICTURE_IRIS_LIGHT, "on").build());
        MenuState opened = top7.with(MenuState.builder().put(FeatureId.PICTURE_IRIS, "f4").number(FeatureId.LAMP, 4).build());
        MenuState narrowed = opened.with(MenuState.builder().number(FeatureId.LAMP, 5).top(FeatureId.LAMP, 8).build());
        check(Integer.valueOf(7).equals(kept.top(FeatureId.LAMP)) && opened.top(FeatureId.LAMP) == null
                && Integer.valueOf(8).equals(narrowed.top(FeatureId.LAMP)),
                "a live part keeps the top, a new light level brings its own top (none = the max) " + opened);
        // ---- the place: first row of the picture page, before the picture mode (stock image page)
        MenuProfile pic = parse("\"lamp\": {\"min\": 1, \"max\": 10}, \"picture.mode\": {\"options\": [\"ai\", \"soft\"]}, "
                + "\"picture.iris\": {\"options\": [\"dynamic\", \"f2\", \"f3\", \"f4\", \"f5_5\", \"f7\"]}");
        List<FeatureId> rows = MenuSpec.of(pic).rowsOf(MenuSpec.PICTURE);
        check(rows.size() > 1 && rows.get(0) == FeatureId.PICTURE_IRIS && rows.get(1) == FeatureId.PICTURE_MODE,
                "the iris is the first picture row, the mode follows " + rows);
        MenuSpec ps = MenuSpec.of(pic);
        boolean inTileRows = false;
        for (List<MenuSpec.Tile> r : ps.rows) for (MenuSpec.Tile t : r) inTileRows |= t.id.equals(FeatureId.PICTURE_IRIS.id);
        check(!inTileRows && ps.sliders.size() == 2 && ps.sliders.get(0).feature == FeatureId.LAMP
                        && ps.sliders.get(1).feature == FeatureId.PICTURE_IRIS && MenuSpec.SLIDER.equals(ps.sliders.get(1).size),
                "the iris has no tile in the tile rows, its slider tile sits right under the brightness slider (x50-iris-quick)");
        // ---- the X50 Ultra profile: the stock tree map, in its order
        MenuProfile u = MenuProfile.parse(read(root.resolve("devices/g0111/menu.json")));
        check(u.options(FeatureId.PICTURE_IRIS).equals(Arrays.asList("dynamic", "f2", "f3", "f4", "f5_5", "f7")),
                "g0111 iris options = the stock picture_iris_ring_adjustment_diana map order");
        // its stock image page (sections.picture): the light level, the iris right under it, then the mode
        List<FeatureId> ur = MenuSpec.of(u).rowsOf(MenuSpec.PICTURE);
        check(ur.size() > 3 && ur.get(0) == FeatureId.LAMP && ur.get(1) == FeatureId.PICTURE_IRIS
                && ur.get(2) == FeatureId.PICTURE_IRIS_LIGHT && ur.get(3) == FeatureId.PICTURE_MODE,
                "g0111: the light level, then the iris, the option under it, then the mode " + ur);
        MenuProfile pico = parse("\"lamp\": {\"min\": 1, \"max\": 10}, \"picture.mode\": {\"options\": [\"ai\", \"soft\"]}, "
                + "\"picture.iris\": {\"options\": [\"dynamic\", \"f2\", \"f3\", \"f4\", \"f5_5\", \"f7\"]}, \"picture.iris_light\": {}");
        List<FeatureId> ro = MenuSpec.of(pico).rowsOf(MenuSpec.PICTURE);
        check(ro.size() > 2 && ro.get(0) == FeatureId.PICTURE_IRIS && ro.get(1) == FeatureId.PICTURE_IRIS_LIGHT
                && ro.get(2) == FeatureId.PICTURE_MODE, "the option sits right under the iris " + ro);
        // ---- labels: every option token of every profile's iris row has a label, the strings exist in every locale
        String labels = read(mod.resolve("src/org/lumen/projector/panel/MenuLabels.java"));
        check(labels.contains("case \"picture.iris\": return R.string.lumen_m_iris;"), "MenuLabels titles the iris row");
        check(labels.contains("case \"picture.iris_light\": return R.string.lumen_m_iris_light;")
                && labels.contains("case \"picture.iris\": case \"picture.iris_light\": return R.drawable.lumen_qpd_ic_iris;"),
                "MenuLabels titles the option row, the iris icon");
        for (String o : pic.options(FeatureId.PICTURE_IRIS)) {
            check(labels.contains("case \"picture.iris|" + o + "\": return R.string.lumen_m_iris_" + o + ";"), "label of iris option " + o);
        }
        File devs = root.resolve("devices").toFile();
        for (File d : devs.listFiles()) {
            File j = new File(d, "menu.json");
            if (!j.isFile()) continue;
            MenuProfile p = MenuProfile.parse(read(j.toPath()));
            for (String o : p.options(FeatureId.PICTURE_IRIS)) {
                check(labels.contains("case \"picture.iris|" + o + "\": return R.string.lumen_m_iris_" + o + ";"),
                        d.getName() + ": label of iris option " + o);
            }
        }
        Pattern str = Pattern.compile("<string name=\"(lumen_m_iris[a-z0-9_]*)\"([^>]*)>([^<]*)</string>");
        String[] translated = {"lumen_m_iris", "lumen_m_iris_dynamic", "lumen_m_iris_lamp_dynamic", "lumen_m_iris_lamp_held",
                "lumen_m_iris_light"};
        int locales = 0;
        for (File d : mod.resolve("res").toFile().listFiles()) {
            if (!d.getName().equals("values") && !d.getName().startsWith("values-")) continue;
            locales++;
            String s = read(new File(d, "lumen_strings_v3.xml").toPath());
            for (String n : translated) check(s.contains("<string name=\"" + n + "\">"), d.getName() + " has " + n);
            Matcher m = str.matcher(s);
            while (m.find()) {
                String t = m.group(3);
                check(t.indexOf(';') < 0 && t.indexOf('\u2014') < 0 && t.indexOf('\u2013') < 0,
                        d.getName() + " " + m.group(1) + ": no semicolon, no dash");
                if (!d.getName().equals("values")) check(!m.group(2).contains("translatable"), d.getName() + " " + m.group(1) + " is a translation");
            }
        }
        check(locales == 18, "the iris strings in 18 resource folders (default + 17 locales): " + locales);
        // the row title is the word the stock iris notes use where a stock build has the language (TITAN 1.2.99
        // newsettings, RS30 SystemUI toasts), not the stock row title IRIS (devices/g0111/stock analysis)
        String[][] words = {{"ru", "Диафрагма"}, {"de", "Blende"}, {"es", "Apertura"}, {"it", "Apertura"},
                {"fr", "Ouverture"}, {"pl", "Przysłona"}, {"pt", "Abertura"}, {"pt-rBR", "Abertura"}};
        for (String[] w : words) {
            check(read(mod.resolve("res/values-" + w[0] + "/lumen_strings_v3.xml")).contains(
                    "<string name=\"lumen_m_iris\">" + w[1] + "</string>"), w[0] + ": the iris row is " + w[1]);
        }
        String def = read(mod.resolve("res/values/lumen_strings_v3.xml"));
        // the owner's words for the option and its hint (2026-11-30: lower only)
        String ru = read(mod.resolve("res/values-ru/lumen_strings_v3.xml"));
        check(def.contains("<string name=\"lumen_m_iris_light\">Allow lowering brightness at F5.5 and F7</string>")
                && def.contains("<string name=\"lumen_m_iris_light_note\">Never above the stock light level</string>")
                && ru.contains("<string name=\"lumen_m_iris_light\">Разрешить уменьшать яркость на F5.5 и F7</string>")
                && ru.contains("<string name=\"lumen_m_iris_light_note\">"), "the option's EN / RU text and hint");
        String[][] stops = {{"f2", "f/2.0"}, {"f3", "f/3.0"}, {"f4", "f/4.0"}, {"f5_5", "f/5.5"}, {"f7", "f/7.0"},
                {"f3_5", "f/3.5"}, {"f5", "f/5.0"}};
        for (String[] f : stops) {
            check(def.contains("<string name=\"lumen_m_iris_" + f[0] + "\" translatable=\"false\">" + f[1] + "</string>"),
                    "the stock f-number " + f[1] + " is one text in every language");
        }
        System.out.println("IrisRuleTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
