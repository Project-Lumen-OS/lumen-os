// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.lumen.menu.quick.Catalogs;

/**
 * The finished menu of every model: as text beside the one that was recorded (snapshots), its pages, its card, and what is left of it when one
 * feature is taken away. The texts on its rows: MenuLabelsTest. The rules behind it with made-up profiles: MenuSpecTest.
 */
public final class MenuOfModelsTest {
    static final String EVERY = "org.lumen.menu.Model#all";
    /** Option tokens that name a number, a level or a time: such a list has an order of its own. */
    private static final Pattern ORDER_WORD = Pattern.compile("[0-9]+|[a-z]|g[0-9]_[0-9]|f[0-9](_[0-9])?|m[0-9]+|low|medium|high|never");

    @ParameterizedTest @MethodSource(EVERY)
    void theMenuAsRecorded(Model x) {
        assertWithMessage(x + ": " + x.menu.problems()).that(x.menu.ok()).isTrue();
        MenuSnapshot.RECORDED.same(x + ".txt", MenuSnapshot.render(x.menu));
    }

    @Test void noMenuIsRecordedForAModelThatIsGone() {
        List<String> codes = Model.all().stream().map(x -> x.code).collect(Collectors.toList());
        assertWithMessage("snapshots").that(MenuSnapshot.RECORDED.names("")).isEqualTo(codes);
        assertWithMessage("snapshots/quick").that(MenuSnapshot.RECORDED.names("quick")).isEqualTo(codes);
    }

    /** A folder that got another name keeps the old one in its menu.json, which is a file of the package (devices/ALIASES.tsv). */
    @Test void aProfileNamesItsModel() {
        Map<String, String> old = new HashMap<>();
        for (String l : Model.file("devices/ALIASES.tsv").split("\n")) {
            if (!l.startsWith("#") && l.contains("\t")) old.put(l.split("\t")[1].trim(), l.split("\t")[0].trim());
        }
        for (Model x : Model.all()) assertWithMessage(x + ": device is " + x.menu.device()).that(x.code.equals(x.menu.device()) || x.menu.device().equals(old.get(x.code))).isTrue();
    }

    @ParameterizedTest @MethodSource(EVERY)
    void everyRowIsReachedFromTheCardOnce(Model x) {
        List<String> shown = tokens(MenuSnapshot.render(x.menu));
        for (FeatureId id : x.menu.features()) assertWithMessage(x + ": " + id + " in the profile but not in the menu").that(shown.contains(id.id) || id.is(Trait.QUICK_ONLY)).isTrue();
        MenuSpecTest.reachedOnce(x.code, x.spec);
    }

    @ParameterizedTest @MethodSource(EVERY)
    void generalIsTheFirstPageAndTheOneForDevelopersTheLast(Model x) {
        String dev = x.code;
        MenuProfile p = x.menu;
        MenuSpec dm = x.spec;
        List<FeatureId> devRows = new ArrayList<>();
        for (FeatureId d : new FeatureId[]{FeatureId.SIGNAL_PANEL, FeatureId.SENSORS_PANEL, FeatureId.SIGNAL_PIN,
                FeatureId.SIGNAL_REFRESH, FeatureId.SETTINGS_TEMPERATURE, FeatureId.SETTINGS_DIAGNOSTICS, FeatureId.MIRROR_DIAG,
                FeatureId.DEV_NETWORK_ADB, FeatureId.DEV_ANDROID}) {
            if (p.has(d)) devRows.add(d);
        }
        // option B 2026-11-26: General is the first page of All settings, Send a problem report opens its last
        // group (Help), picture off has no row there but stays in the quick menu editor
        assertWithMessage(dev + ": General is not the first page " + dm.allSettings).that(dm.allSettings.get(0)).isEqualTo(MenuSpec.GENERAL);
        assertWithMessage(dev + ": expected one shared statistics row in General")
                .that(Collections.frequency(dm.rowsOf(MenuSpec.GENERAL), FeatureId.SETTINGS_STATS) == 1).isTrue();
        List<MenuSpec.Group> gen = dm.sections.get(MenuSpec.GENERAL);
        MenuSpec.Group help = gen == null ? null : gen.get(gen.size() - 1);
        assertWithMessage(dev + ": Send a problem report does not open Help at the bottom of General")
                .that(!p.has(FeatureId.SETTINGS_REPORT) || help != null && MenuSpec.HELP.equals(help.header)
                        && help.rows.get(0) == FeatureId.SETTINGS_REPORT).isTrue();
        assertWithMessage(dev + ": picture off is a row of General").that(dm.rowsOf(MenuSpec.GENERAL).contains(FeatureId.LAMP_OFF)).isFalse();
        assertWithMessage(dev + ": picture off left the quick menu editor")
                .that(!p.has(FeatureId.LAMP_OFF) || Catalogs.of(dm, id -> true).has(FeatureId.LAMP_OFF.id)).isTrue();
        assertWithMessage(dev + ": For developers rows " + dm.rowsOf(MenuSpec.DEVELOPER) + ", want " + devRows)
                .that(dm.rowsOf(MenuSpec.DEVELOPER)).isEqualTo(devRows);
        String lastPage = dm.allSettings.get(dm.allSettings.size() - 1);
        assertWithMessage(dev + ": For developers is not the last page of All settings " + dm.allSettings)
                .that(devRows.isEmpty() ? !dm.allSettings.contains(MenuSpec.DEVELOPER) : MenuSpec.DEVELOPER.equals(lastPage)).isTrue();
        for (FeatureId d : devRows) {
            assertWithMessage(dev + ": " + d + " is a row of " + MenuSpec.sectionOf(d)).that(MenuSpec.sectionOf(d)).isEqualTo(MenuSpec.DEVELOPER);
            for (String sec : dm.sections.keySet()) {
                assertWithMessage(dev + ": " + d + " also on page " + sec).that(MenuSpec.DEVELOPER.equals(sec) || !dm.rowsOf(sec).contains(d)).isTrue();
            }
            assertWithMessage(dev + ": developer row " + d + " is a tile of the card").that(dm.hasTile(d.id)).isFalse();
        }
        assertWithMessage(dev + ": For developers is a tile or a popup")
                .that(!dm.hasTile(MenuSpec.DEVELOPER) && MenuSpec.allSettingsOnly(MenuSpec.DEVELOPER) && MenuSpec.allSettingsOnly(MenuSpec.GENERAL)
                        && !MenuSpec.allSettingsOnly(MenuSpec.PICTURE)).isTrue();
    }

    /** Auto color space writes in a game where the stock lets its user do it there. The stock of the Z9X does not, and neither does a projector without a game menu. */
    @Test void theColourSpaceIsInTheGameMenuOfItsStock() {
        for (String dev : new String[] {"g0111", "h0063", "g0171"}) assertWithMessage(dev).that(Model.of(dev).menu.game().colourSpace()).isTrue();
        for (String dev : new String[] {"g0082", "g0058"}) assertWithMessage(dev).that(Model.of(dev).menu.game().colourSpace()).isFalse();
    }

    /** The page with the power-on source and the names of the inputs. */
    @Test void theHdmiOptionsAreReachedFromTheInputSource() {
        for (String dev : new String[] {"g0082", "g0130"}) {
            assertWithMessage(dev + ": HDMI page is reachable under Input source")
                    .that(Model.of(dev).spec.rowsOf(MenuSpec.SOURCE).contains(FeatureId.SETTINGS_HDMI)).isTrue();
        }
    }

    /**
     * The slider tiles of the card are the brightness slider and right under it the iris, each only where the profile has it. The iris steps
     * through the options in the order of the stock, one step for each.
     */
    @ParameterizedTest @MethodSource(EVERY)
    void theSlidersOfTheCard(Model x) {
        String dev = x.code;
        MenuProfile p = x.menu;
        MenuSpec sliderSpec = x.spec;
        List<String> wantSliders = new ArrayList<>();
        if (p.has(FeatureId.LAMP)) wantSliders.add("lamp");
        if (p.has(FeatureId.PICTURE_IRIS)) wantSliders.add("picture.iris");
        List<String> gotSliders = new ArrayList<>();
        for (MenuSpec.Tile t : sliderSpec.sliders) {
            gotSliders.add(t.id);
            assertWithMessage(dev + ": slider tile " + t + " is no registered slider tile of the card")
                    .that(MenuSpec.SLIDER.equals(t.size) && t.feature != null && MenuSpec.isSliderTile(t.id) && sliderSpec.hasTile(t.id)).isTrue();
        }
        assertWithMessage(dev + ": slider tiles " + gotSliders + ", want " + wantSliders).that(gotSliders).isEqualTo(wantSliders);
        if (p.has(FeatureId.PICTURE_IRIS)) {
            List<String> opts = p.options(FeatureId.PICTURE_IRIS);
            int[] range = sliderSpec.sliderRange(FeatureId.PICTURE_IRIS);
            assertWithMessage(dev + ": iris slider range " + Arrays.toString(range) + " for " + opts.size() + " options")
                    .that(range != null && range[0] == 0 && range[1] == opts.size() - 1).isTrue();
            for (int i = 0; i < opts.size(); i++) {
                assertWithMessage(dev + ": iris step " + i + " and token " + opts.get(i) + " do not map both ways")
                        .that(Integer.valueOf(i).equals(MenuSpec.sliderStep(opts, opts.get(i))) && opts.get(i).equals(MenuSpec.sliderToken(opts, i))).isTrue();
            }
            assertWithMessage(dev + ": iris slider invents a step or a token outside the stock options")
                    .that(MenuSpec.sliderToken(opts, -1) == null && MenuSpec.sliderToken(opts, opts.size()) == null
                            && MenuSpec.sliderStep(opts, null) == null && MenuSpec.sliderStep(opts, "f9") == null).isTrue();
            assertWithMessage(dev + ": the iris slider has no page row to stay in step with")
                    .that(sliderSpec.rowsOf(MenuSpec.PICTURE).contains(FeatureId.PICTURE_IRIS)).isTrue();
        }
        int[] lampRange = p.has(FeatureId.LAMP) ? sliderSpec.sliderRange(FeatureId.LAMP) : null;
        assertWithMessage(dev + ": the brightness slider range is not the profile's")
                .that(lampRange == null || lampRange[0] == p.number(FeatureId.LAMP, "min", -1) && lampRange[1] == p.number(FeatureId.LAMP, "max", -1)).isTrue();
    }

    /** Without one feature its rows, tiles and hints are gone and nothing else has moved. */
    @ParameterizedTest @MethodSource(EVERY)
    void withoutAFeatureTheRestOfTheMenuStays(Model x) {
        for (FeatureId id : x.menu.features()) without(x, id);
    }

    private static void without(Model x, FeatureId id) {
        String dev = x.code;
        MenuProfile p = x.menu;
        String j2 = without(x.json, id.id);
        MenuProfile p2 = MenuProfile.parse(j2);
        if (!p2.ok()) {
            // a feature others depend on (boost needs lamp): the profile without it must say so
            assertWithMessage(dev + " -" + id + ": invalid but silent").that(p2.problems().isEmpty()).isFalse();
            return;
        }
        assertWithMessage(dev + " -" + id + ": still has it").that(p2.has(id)).isFalse();
        String snap = MenuSnapshot.render(p2);
        assertWithMessage(dev + " -" + id + ": the menu still shows it:\n" + snap).that(tokens(snap).contains(id.id)).isFalse();
        MenuSpec m2 = MenuSpec.of(p2);
        assertWithMessage(dev + " -" + id + ": tile still there").that(m2.hasTile(id.id)).isFalse();
        for (String sec : m2.sections.keySet()) {
            assertWithMessage(dev + " -" + id + ": row still in " + sec).that(m2.rowsOf(sec).contains(id)).isFalse();
        }
        assertWithMessage(dev + " -" + id + ": hint still there").that(p2.hint(id)).isNull();
        // nothing else moved: same tiles in the same rows and the same rows in the same sections, minus it
        MenuSpec m1 = x.spec;
        // a section tile goes with the last row of its popup, so a vanished popup is no change
        List<String> wantCard = minus(cardIds(m1), id.id);
        // (a tile that is a feature of its own, Bluetooth or Network, stays without its popup)
        for (String s : m1.popups.keySet()) {
            if (!m2.popups.containsKey(s) && (FeatureId.known(s) == null || !p2.has(FeatureId.known(s)))) wantCard = minus(wantCard, s);
        }
        // without the 3D tile network is back on the card
        if (id == FeatureId.PICTURE_3D && p.has(FeatureId.NETWORK)) {
            List<String> r0 = new ArrayList<>(Arrays.asList(wantCard.get(0).split(" ")));
            r0.remove(FeatureId.NETWORK.id);
            wantCard.set(0, String.join(" ", r0));
        }
        assertWithMessage(dev + " -" + id + ": the card changed beyond it: " + cardIds(m1) + " -> " + cardIds(m2)).that(cardIds(m2)).isEqualTo(wantCard);
        // Empty parent pages also disappear, including ancestors of the removed leaf.
        Set<FeatureId> removed = EnumSet.of(id);
        boolean grew;
        do {
            grew = false;
            for (FeatureId page : m1.pages.keySet()) {
                if (removed.containsAll(m1.pageRowsOf(page))) grew |= removed.add(page);
            }
        } while (grew);
        for (String sec : m1.sections.keySet()) {
            List<FeatureId> want = new ArrayList<>(m1.rowsOf(sec));
            want.removeAll(removed);
            assertWithMessage(dev + " -" + id + ": section " + sec + " changed beyond it").that(want).isEqualTo(m2.rowsOf(sec));
            List<FeatureId> wantPopup = new ArrayList<>(m1.popupRowsOf(sec));
            wantPopup.removeAll(removed);
            assertWithMessage(dev + " -" + id + ": popup " + sec + " changed beyond it").that(wantPopup).isEqualTo(m2.popupRowsOf(sec));
        }
        // The pages of the menu's own rows: the same rows in the same order, minus removed rows.
        for (FeatureId pg : m1.pages.keySet()) {
            List<FeatureId> want = new ArrayList<>(m1.pageRowsOf(pg));
            want.removeAll(removed);
            assertWithMessage(dev + " -" + id + ": page " + pg + " changed beyond it").that(want).isEqualTo(m2.pageRowsOf(pg));
        }
        assertWithMessage(dev + " -" + id + ": Boost moved").that(m2.boostLevel() == (FeatureId.BOOST == id ? -1 : m1.boostLevel())).isTrue();
    }

    /**
     * Ordered and unordered option lists (TITAN user 2026-12-01: past the last colour space the first one): a choice of
     * the profile is "ordered": true where its options have an order of their own (levels, numbers, on and off, times,
     * the iris, versions) and LEFT / RIGHT stop at its ends as stock; without the key it is a list of named modes and
     * goes round. One feature is the same kind on every model, every list of numbers, levels or on and off is ordered,
     * and the key is only true and only on a choice.
     */
    @Test void aChoiceIsOfOneKindOnEveryModel() {
        Map<FeatureId, Boolean> kind = new HashMap<>();
        Map<FeatureId, String> firstDev = new HashMap<>();
        int ordered = 0, named = 0;
        for (Model x : Model.all()) {
            MenuProfile p = x.menu;
            for (FeatureId f : p.features()) {
                if (p.kind(f) != FeatureKind.CHOICE) {
                    assertWithMessage(p.device() + ": " + f + " is no choice, it neither stops nor goes round").that(!p.ordered(f) && !p.wraps(f)).isTrue();
                    continue;
                }
                boolean o = p.ordered(f);
                assertWithMessage(p.device() + ": " + f + " both ordered and going round").that(o == !p.wraps(f)).isTrue();
                Boolean was = kind.putIfAbsent(f, o);
                firstDev.putIfAbsent(f, p.device());
                assertWithMessage(p.device() + ": " + f + (o ? " ordered" : " not ordered") + ", on " + firstDev.get(f) + " the other way (a layer that gives the options again must give \"ordered\" again)")
                        .that(was == null || was == o).isTrue();
                List<String> opts = p.options(f);
                boolean words = opts.stream().allMatch(t -> ORDER_WORD.matcher(t).matches() || "off".equals(t) || "auto".equals(t)
                        || "original".equals(t) || "dynamic".equals(t));
                boolean onOff = opts.contains("off") && opts.contains("on");
                boolean levels = opts.stream().anyMatch(t -> ORDER_WORD.matcher(t).matches());
                assertWithMessage(p.device() + ": " + f + " " + opts + " has an order of its own, it needs \"ordered\": true")
                        .that(!(words && levels || onOff) || o).isTrue();
                if (o) ordered++; else named++;
            }
        }
        assertWithMessage("choice order: both kinds on the models (" + ordered + " ordered, " + named + " named)").that(ordered > 0 && named > 0).isTrue();
        // the named lists of the request go round on every model that has them, the levels never do
        for (FeatureId f : new FeatureId[]{FeatureId.PICTURE_GAMUT, FeatureId.PICTURE_MODE, FeatureId.PICTURE_GAMMA, FeatureId.SOUND_MODE,
                FeatureId.HDMI_RANGE, FeatureId.PICTURE_ASPECT, FeatureId.PICTURE_COLOR_TEMP}) {
            assertWithMessage("choice order: " + f + " goes round (" + kind.get(f) + ")").that(kind.get(f)).isEqualTo(Boolean.FALSE);
        }
        for (FeatureId f : new FeatureId[]{FeatureId.PICTURE_MEMC, FeatureId.PICTURE_IRIS, FeatureId.PICTURE_LOCAL_CONTRAST,
                FeatureId.PICTURE_NOISE, FeatureId.PICTURE_GAMMA_INDEX, FeatureId.EYE_ELDER_COLOR, FeatureId.GAME_MODE}) {
            assertWithMessage("choice order: " + f + " stops at its ends (" + kind.get(f) + ")").that(kind.get(f)).isEqualTo(Boolean.TRUE);
        }
    }

    /** The screensaver rows of each model. That the menu's own rows are there and keep what they are given: ModuleRowsTest. */
    @Test void theScreensaverRowsOfEachModel() {
        // stock trees (stock analysis): screen_saver_simple on Z9X, HB, X50, X50 Max, RS30, Play 6, not
        // TITAN; TITAN has the rows as its X50 Ultra twin (2026-12-07: Gallery and Photos on every model). The app of every one has the
        // screensaver part, and so all the rows stand in a group of their own; the light only where the app may touch it
        for (String model : Arrays.asList("g0111", "g0100", "g0155", "g0170", "g0104", "g0153", "g0058", "h0061", "h0062", "h0063",
                "g0082", "g0092", "g0063", "g0130", "g0147")) {
            MenuProfile p = Model.of(model).menu;
            assertWithMessage(model + ": the screensaver rows of every model")
                    .that(p.has(FeatureId.SETTINGS_SCREENSAVER_NOW) && p.has(FeatureId.SETTINGS_SCREENSAVER_DELAY)
                            && p.has(FeatureId.SETTINGS_SCREENSAVER_SHOW)).isTrue();
            boolean tv = Arrays.asList("g0082", "g0092", "g0063").contains(model);
            assertWithMessage(model + ": the start after list")
                    .that(p.options(FeatureId.SETTINGS_SCREENSAVER_DELAY)).isEqualTo(tv ? Arrays.asList("m5", "m15", "m30", "m60", "m120") : Arrays.asList("never", "m1", "m5", "m10", "m30", "m60"));
            List<String> own = new ArrayList<>(), shared = new ArrayList<>();
            for (MenuSpec.Group g : Model.of(model).spec.sections.get(MenuSpec.GENERAL)) {
                for (FeatureId f : g.rows) if (f.id.startsWith("settings.screensaver")) (MenuSpec.SCREENSAVER.equals(g.header) ? own : shared).add(f.id);
            }
            assertWithMessage(model + ": the rows of the screensaver stand together").that(shared).isEmpty();
            List<String> all = new ArrayList<>(Arrays.asList("settings.screensaver", "settings.screensaver_delay", "settings.screensaver_light", "settings.screensaver_standby",
                    "settings.screensaver_show", "settings.screensaver_photos", "settings.screensaver_now"));
            if (!p.has(FeatureId.LAMP)) all.remove("settings.screensaver_light");
            assertWithMessage(model + ": in their order").that(own).isEqualTo(all);
            // the Play 6 has its own Auto by the name of the console and one speed: the mark of an input is what is left. The Z6X Pro Flagship has no high frame rate
            assertWithMessage(model + ": the console rows").that(p.has(FeatureId.GAME_AUTO_CONSOLE)).isEqualTo(!model.equals("g0058"));
            assertWithMessage(model + ": the high frame rate for consoles").that(p.has(FeatureId.GAME_HFR_CONSOLES)).isEqualTo(!model.equals("g0058") && !model.equals("g0147"));
            assertWithMessage(model + ": an input marked as a console").that(p.has(FeatureId.GAME_INPUT_CONSOLE)).isTrue();
            assertWithMessage(model + ": the system temperature row (sys_tempe, every tree)").that(p.features().contains(FeatureId.SETTINGS_TEMPERATURE)).isTrue();
            assertWithMessage(model + ": Show lists the four screensavers, a named list that goes round")
                    .that(p.options(FeatureId.SETTINGS_SCREENSAVER_SHOW).equals(Arrays.asList("sky", "gallery", "photos", "clock"))
                            && !p.ordered(FeatureId.SETTINGS_SCREENSAVER_SHOW)).isTrue();
        }
    }

    /**
     * The Network popup (variant A, 2026-11-19): Wi-Fi, a line, the four stock hotspot rows, opened by the
     * network tile and its round button; a profile names all five rows or none, with the network tile, and
     * network.hotspot carries the default name and the vendor AP interface. Play 6 has none until a live check.
     */
    @Test void theHotspotRowsOfTheZ9x() {
        MenuProfile z = Model.of("g0082").menu;
        MenuSpec m = Model.of("g0082").spec;
        assertWithMessage("hotspot: the Network popup is Wi-Fi, switch, name, password, restore " + m.popupRowsOf(MenuSpec.NETWORK))
                .that(m.popupRowsOf(MenuSpec.NETWORK)).isEqualTo(Arrays.asList(FeatureId.NETWORK_WIFI, FeatureId.NETWORK_HOTSPOT, FeatureId.NETWORK_HOTSPOT_NAME, FeatureId.NETWORK_HOTSPOT_PASSWORD, FeatureId.NETWORK_HOTSPOT_RESET));
        List<MenuSpec.Group> g = m.popups.get(MenuSpec.NETWORK);
        assertWithMessage("hotspot: a line parts Wi-Fi from the hotspot rows")
                .that(g != null && g.size() == 2 && g.get(0).header == null && MenuSpec.LINE.equals(g.get(1).header)).isTrue();
        // the stock 1.3.38 rail (X50 live audit 2026-11-24): Network is a category of All settings too
        assertWithMessage("hotspot: Network is a category of All settings (stock rail)").that(m.allSettings.contains(MenuSpec.NETWORK)).isTrue();
        assertWithMessage("hotspot: the Z9X default name and AP interface")
                .that("Lumen Z9X".equals(z.text(FeatureId.NETWORK_HOTSPOT, "name")) && "ap0".equals(z.text(FeatureId.NETWORK_HOTSPOT, "iface"))).isTrue();
        for (FeatureId f : MenuSpec.HOTSPOT_ROWS) assertWithMessage("hotspot: " + f + " is a module row").that(f.own()).isTrue();
        MenuProfile p6 = Model.of("g0058").menu;
        assertWithMessage("hotspot: Play 6 has no hotspot rows until its live check")
                .that(!p6.has(FeatureId.NETWORK_HOTSPOT) && !Model.of("g0058").spec.hasSection(MenuSpec.NETWORK)).isTrue();
    }

    /**
     * MenuSpec.cardRows (2026-11-13): eye protection is the last tile of row 4, screen mirroring takes the place
     * of projection where its receiver is installed, the row never holds more than one wide and two small tiles, no
     * USB tile, the theme button and the gear on top.
     */
    @Test void theCardOfTheZ9x() {
        MenuSpec m = Model.of("g0082").spec;
        // 3D (a Z9X user, 2026-11-14): the 3D tile in the network place, network a round button left of the theme button
        assertWithMessage("top row is network, the theme button, the gear: " + ids(m.round)).that(ids(m.round)).isEqualTo("network theme general");
        assertWithMessage("3D takes the network place").that(ids(m.cardRows(id -> true).get(2))).isEqualTo("input bluetooth picture.3d");
        assertWithMessage("network on top while 3D is usable").that(ids(m.roundRow(id -> true))).isEqualTo("network theme general");
        // the signal panel (2026-11-18): a developer feature, never a round button, one row in All settings
        assertWithMessage("no signal button on the top row: " + ids(m.roundRow(id -> true))).that(ids(m.roundRow(id -> true)).contains("signal.panel")).isFalse();
        assertWithMessage("3D not usable now: network back in its card place, not on top")
                .that("input bluetooth network".equals(ids(m.cardRows(id -> !"picture.3d".equals(id)).get(2)))
                        && "theme general".equals(ids(m.roundRow(id -> !"picture.3d".equals(id))))).isTrue();
        assertWithMessage("network not usable: no round network, 3D keeps its place")
                .that("theme general".equals(ids(m.roundRow(id -> !"network".equals(id))))
                        && "input bluetooth picture.3d".equals(ids(m.cardRows(id -> !"network".equals(id)).get(2)))).isTrue();
        for (String dev : new String[]{"g0130", "g0058"}) {
            MenuSpec o = Model.of(dev).spec;
            assertWithMessage(dev + ": no stock 3D, the layout of today: " + ids(o.round))
                    .that(!o.profile.has(FeatureId.PICTURE_3D) && "theme general".equals(ids(o.round))
                            && "input bluetooth network".equals(ids(o.cardRows(id -> true).get(2)))).isTrue();
        }
        assertWithMessage("row 4 candidates: " + ids(m.rows.get(3))).that(ids(m.rows.get(3))).isEqualTo("game projection mirroring eye");
        assertWithMessage("only projection yields").that(m.rows.get(3).get(1).yields && !m.rows.get(3).get(2).yields && !m.rows.get(3).get(3).yields).isTrue();
        assertWithMessage("a USB tile is back").that(!m.hasTile("usb_files") && !m.hasTile("usb")).isTrue();
        Predicate<String> all = id -> true;
        List<List<MenuSpec.Tile>> on = m.cardRows(all);
        assertWithMessage("receiver installed: " + ids(on.get(3))).that(ids(on.get(3))).isEqualTo("game mirroring eye");
        for (List<MenuSpec.Tile> r : on) assertWithMessage("a row over its places: " + ids(r)).that(r.size() <= MenuSpec.ROW_PLACES).isTrue();
        assertWithMessage("no receiver").that("game projection eye".equals(ids(m.cardRows(id -> !"mirroring".equals(id)).get(3)))).isTrue();
        assertWithMessage("no eye protection: projection keeps its place")
                .that("game projection mirroring".equals(ids(m.cardRows(id -> !"eye".equals(id)).get(3)))).isTrue();
        assertWithMessage("neither: a shorter row, no placeholder")
                .that("game projection".equals(ids(m.cardRows(id -> !"eye".equals(id) && !"mirroring".equals(id)).get(3)))).isTrue();
        assertWithMessage("no projection").that("game mirroring eye".equals(ids(m.cardRows(id -> !"projection".equals(id)).get(3)))).isTrue();
        assertWithMessage("rows 1 to 3 unchanged").that("keystone.ak_now keystone zoom".equals(ids(on.get(0))) && on.size() == 4).isTrue();
        List<List<MenuSpec.Tile>> r6 = Model.of("g0058").spec.cardRows(all);
        assertWithMessage("a slot's second candidate keeps its feature")
                .that("keystone.ak_now keystone zoom.digital".equals(ids(r6.get(0))) && r6.get(0).get(2).feature == FeatureId.ZOOM_DIGITAL).isTrue();
        assertWithMessage("nothing usable: no rows").that(Model.of("g0082").spec.cardRows(id -> false).isEmpty()).isTrue();
    }

    /** Every word of a snapshot that names a feature or a section. */
    private static List<String> tokens(String snap) {
        List<String> out = new ArrayList<>();
        Matcher m = Pattern.compile("[a-z0-9_]+(\\.[a-z0-9_]+)*").matcher(snap);
        while (m.find()) out.add(m.group());
        return out;
    }

    /** The profile text without one feature (and its hint line entry). */
    public static String without(String json, String feature) {
        String q = Pattern.quote("\"" + feature + "\"");
        String s = json.replaceAll("(?m)^\\s*" + q + ":\\s*\\{[^\\n]*\\},?\\n", "");
        s = s.replaceAll(q + ":\\s*\"[a-z_]+\",?\\s*", "");
        s = s.replaceAll(",(\\s*[}\\]])", "$1");
        return s;
    }

    private static String ids(List<MenuSpec.Tile> row) {
        StringBuilder b = new StringBuilder();
        for (MenuSpec.Tile t : row) b.append(b.length() == 0 ? "" : " ").append(t.id);
        return b.toString();
    }

    /** The card as a list of rows of tile ids ("|" between the two candidates of the last slot). */
    static List<String> cardIds(MenuSpec m) {
        List<String> out = new ArrayList<>();
        StringBuilder r0 = new StringBuilder();
        for (MenuSpec.Tile t : m.round) r0.append(t.id).append(' ');
        out.add(r0.toString().trim());
        for (List<MenuSpec.Tile> row : m.rows) {
            StringBuilder r = new StringBuilder();
            for (MenuSpec.Tile t : row) r.append(t.id).append(t.orElse == null ? "" : "|" + t.orElse).append(' ');
            out.add(r.toString().trim());
        }
        return out;
    }

    /** The same rows without one id (a tile row that becomes empty goes; a "a|b" slot keeps the other). */
    private static List<String> minus(List<String> rows, String id) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            String r = rows.get(i);
            if (r.equals(id)) continue;
            if (!r.contains(" ") && !r.contains("|")) { out.add(r); continue; }
            StringBuilder b = new StringBuilder();
            for (String x : r.split(" ")) {
                if (x.isEmpty()) continue;
                if (x.equals(id)) continue;
                if (x.startsWith(id + "|")) x = x.substring(id.length() + 1);
                else if (x.endsWith("|" + id)) x = x.substring(0, x.length() - id.length() - 1);
                b.append(x).append(' ');
            }
            String s = b.toString().trim();
            if (!s.isEmpty() || i == 0) out.add(s);
        }
        return out;
    }
}
