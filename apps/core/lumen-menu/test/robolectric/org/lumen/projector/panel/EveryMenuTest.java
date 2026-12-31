// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.Assume.assumeTrue;

import android.app.Application;
import android.content.Context;
import android.provider.Settings;
import android.view.View;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureKind;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.Model;
import org.lumen.menu.RowForm;
import org.lumen.menu.quick.QuickCatalog;
import org.lumen.projector.R;
import org.lumen.projector.ui.HeaderRow;
import org.lumen.projector.ui.NavRow;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.Row;
import org.lumen.projector.ui.TextRow;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.voice.Commands;
import org.robolectric.ParameterizedRobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/**
 * The menu of every model as its package has it, built and opened place by place over a projector that has all of its rows, with rows of Store
 * modules on every page. A profile that the menu cannot build is a projector without a menu.
 */
@RunWith(ParameterizedRobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class EveryMenuTest {
    @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
    public static Collection<Object[]> models() {
        List<Object[]> out = new ArrayList<>();
        for (Model x : Model.all()) out.add(new Object[] {x.code});
        return out;
    }

    private final Model model;
    private final TestProjector device = new TestProjector();
    private final List<Guest> guests = new ArrayList<>();
    private MenuOnScreen screen;

    public EveryMenuTest(String code) { model = Model.of(code); }

    /** The rows of a module: a title of its own and one row. */
    private static final class Guest implements MenuController.Extension {
        final String name;
        /** The menus of the next tests ask it too. */
        boolean removed;

        Guest(String name) { this.name = name; }

        @Override public void addRows(Context c, Page page) {
            if (removed) return;
            page.add(new HeaderRow(c, name));
            page.add(new TextRow(c, "a row of " + name));
        }
    }

    private void guest(String section, String name, MenuController built) {
        Guest g = new Guest(name);
        guests.add(g);
        MenuController.addExtension(section, null, g, built);
    }

    @Before
    public void setUp() throws Exception {
        NamedResources.use(R.class);
        Application app = RuntimeEnvironment.getApplication();
        MenuOnScreen.install(app, model.json);
        Settings.Global.putInt(app.getContentResolver(), Settings.Global.DEVICE_PROVISIONED, 1);
        device.implemented.addAll(EnumSet.allOf(FeatureId.class));
        for (FeatureId f : model.menu.features()) {
            List<String> options = model.menu.options(f);
            if (f == FeatureId.PICTURE_PQ) for (String item : model.menu.items(f)) device.holds.put(FeatureId.pq(item), "50");
            else if (!options.isEmpty()) device.holds.put(f, options.get(0));
            else if (f.kind == FeatureKind.TOGGLE) device.holds.put(f, "off");
            else if (f.kind == FeatureKind.SLIDER) device.holds.put(f, Integer.toString(model.menu.number(f, "min", 0)));
        }
        for (String section : model.spec.sections.keySet()) guest(section, "before " + section, null);
        screen = new MenuOnScreen(app, AppStore.of(app, device, new OneThread()));
        for (String section : model.spec.sections.keySet()) guest(section, "after " + section, screen.menu);
    }

    @After
    public void close() {
        for (Guest g : guests) g.removed = true;
        screen.close();
    }

    @Test
    public void everyTileOfTheCardOpens() {
        screen.show(null);
        List<String> tiles = new ArrayList<>();
        for (CardTile t : MenuOnScreen.all(screen.root(), CardTile.class)) {
            tiles.add(t.key);
            assertWithMessage(t.key + ": its title").that(t.title().toString()).isNotEmpty();
        }
        assertThat(tiles).containsAtLeast(QuickCatalog.EDIT, MenuSpec.GENERAL).inOrder();
        assertThat(tiles.contains(MenuSpec.PICTURE)).isEqualTo(model.spec.hasSection(MenuSpec.PICTURE));
        for (String key : tiles) {
            if (!screen.menu.isShowing()) screen.show(null);
            CardTile t = screen.tile(key);
            if (t == null || !model.spec.popups.containsKey(key)) continue;
            assertThat(t.requestFocus()).isTrue();
            screen.press(MenuOnScreen.OK);
            MenuOnScreen.idle(1_000);
            if (screen.menu.isShowing() && screen.panel().depth() > 1) assertWithMessage(key + ": its popup").that(screen.panel().currentPage().rows()).isNotEmpty();
            screen.show(null);
        }
    }

    /** Everything that can be a tile has its line behind the pencil, with a name. */
    @Test
    public void theEditorNamesEverything() {
        screen.show(null);
        assertThat(screen.tile(QuickCatalog.EDIT).requestFocus()).isTrue();
        screen.press(MenuOnScreen.OK);
        MenuOnScreen.idle(500);
        QuickEditSheet sheet = MenuOnScreen.all(screen.root(), QuickEditSheet.class).get(0);
        for (QuickEditSheet.Pick p : MenuOnScreen.all(sheet, QuickEditSheet.Pick.class)) assertWithMessage(p.key).that(p.getContentDescription().toString()).isNotEmpty();
        for (FeatureId f : List.of(FeatureId.NETWORK, FeatureId.THEME, FeatureId.NETWORK_WIFI, FeatureId.SOUND_VOLUME)) assertWithMessage(f.id).that(sheet.pick(f.id)).isNotNull();
    }

    /** A word to the voice assistant opens its page. For an input, the focus and the keystone it asks first whether the projector has them (AssistantTest). */
    @Test
    public void everyPlaceThatTheVoiceNamesIsThere() {
        assumeTrue(model.menu.has(FeatureId.VOICE_KEY));
        List<String> places = new ArrayList<>(List.of(Commands.SEC_SOUND, Commands.SEC_PICTURE, Commands.SEC_LAMP));
        if (model.menu.has(FeatureId.SETTINGS_SCREENSAVER_DELAY)) places.add(Commands.SEC_SCREENSAVER);
        for (String place : places) {
            screen.menu.dismiss();
            MenuOnScreen.idle(2_000);
            screen.show(place);
            assertWithMessage(place).that(screen.panel().isBar() || screen.panel().depth() > 1).isTrue();
        }
    }

    /** The gear at the top of the card leads to all settings, which begin with General. */
    @Test
    public void theGearOfTheCardOpensGeneral() {
        screen.show(null);
        assertThat(screen.tile(MenuSpec.GENERAL).requestFocus()).isTrue();
        screen.press(MenuOnScreen.OK);
        MenuOnScreen.idle(1_000);
        assertThat(screen.panel().isAllMode()).isTrue();
        assertThat(screen.panel().currentPage()).isSameInstanceAs(screen.menu.pages.page(MenuSpec.GENERAL));
    }

    /** Each row of the profile stands on its page under the name of its feature, with a title. */
    @Test
    public void everyPageHasItsRows() {
        for (String section : model.spec.allSettings) {
            screen.menu.dismiss();
            MenuOnScreen.idle(1_000);
            screen.show(MenuSpec.allSettingsOnly(section) ? section : MenuRequest.PAGE + section);
            check(section, screen.menu.pages.page(section), model.spec.rowsOf(section));
        }
        for (FeatureId page : model.spec.pages.keySet()) {
            Page own = screen.menu.pages.sub(page);
            if (own == null) {                                     // white balance with two points only: its page has their rows itself
                assertWithMessage(page + " stands on a page above it").that(Collections.frequency(model.spec.pages.values(), model.spec.pages.get(page))).isEqualTo(2);
                continue;
            }
            if (screen.menu.pages.home(page) != null) {            // a page inside a page is opened from that one
                screen.show(MenuRequest.ROW_PAGE + page.id);
                assertWithMessage(page + " is on top").that(screen.panel().currentPage()).isSameInstanceAs(own);
            }
            check(page.id, own, model.spec.pageRowsOf(page));
        }
    }

    private void check(String name, Page page, List<FeatureId> wanted) {
        List<String> keys = new ArrayList<>(), want = new ArrayList<>();
        for (View v : page.rows()) {
            if (!(v instanceof Row) || ((Row) v).key() == null) continue;
            keys.add(((Row) v).key());
            assertWithMessage(name + ": the title of " + ((Row) v).key()).that(((Row) v).getTitle().toString()).isNotEmpty();
        }
        for (FeatureId f : wanted) {
            RowForm form = screen.menu.rows.form(f);
            // eye protection with its modes has a page of its own, any other page has only the way there
            if (!screen.menu.has(f) || form == RowForm.MODES && !name.equals(MenuSpec.sectionOf(f))) continue;
            switch (form) {
                case NONE: case HINT: case RADIOS: break;      // no row of its own, a line of text, a row for each option
                case SLIDERS: for (String item : model.menu.items(f)) want.add(FeatureId.pq(item).id); break;
                default: want.add(f.id);
            }
        }
        assertWithMessage(name).that(keys).containsAtLeastElementsIn(want).inOrder();
    }

    // ------------------------------------------------------------------ BACK, when the settings button opens Picture
    private void settingsButton() {
        if (screen.menu.isShowing()) screen.menu.dismiss();
        MenuOnScreen.idle(1_000);
        screen.menu.onGearShort();
        MenuOnScreen.idle(1_000);
    }

    /** "category depth", and whether the focus is in the list or on the rail; "closed" without the menu. */
    private String where() {
        if (!screen.menu.isShowing()) return "closed";
        return screen.panel().allCategory() + " " + screen.panel().depth() + (screen.root().findFocus() instanceof Row ? " list" : " rail");
    }

    /** "Back closes the entire menu from second-level pages if the settings button is set to go directly to Picture." Each page behind a row. */
    @Test
    public void backLeadsFromEveryPageBehindPictureToPicture() {
        assumeTrue(model.spec.hasSection(MenuSpec.PICTURE));              // else the settings button has no such choice
        assertThat(GearKeyPrefs.set(RuntimeEnvironment.getApplication(), "picture")).isTrue();
        settingsButton();
        assertThat(where()).isEqualTo("picture 2 list");
        int pages = 0;
        for (Row row : MenuOnScreen.all(screen.root(), NavRow.class)) {
            if (row.getVisibility() != View.VISIBLE || !row.requestFocus()) continue;
            screen.press(MenuOnScreen.OK);
            MenuOnScreen.idle(1_000);
            if (where().equals("picture 3 list")) {
                pages++;
                screen.press(MenuOnScreen.BACK);
                MenuOnScreen.idle(1_000);
                assertWithMessage("BACK from " + row.getTitle()).that(where()).isEqualTo("picture 2 list");
            } else if (!where().equals("picture 2 list")) settingsButton();       // a screen of its own or a card beside the picture
        }
        assertThat(pages).isGreaterThan(0);
        screen.press(MenuOnScreen.BACK);
        MenuOnScreen.idle(1_000);
        assertWithMessage("the page that the button opened").that(where()).isEqualTo("closed");
    }

    /** The same for the list of every section that the user goes to from there. */
    @Test
    public void backLeadsFromTheListOfEverySectionToTheRail() {
        assumeTrue(model.spec.hasSection(MenuSpec.PICTURE));              // else the settings button has no such choice
        assertThat(GearKeyPrefs.set(RuntimeEnvironment.getApplication(), "picture")).isTrue();
        settingsButton();
        for (int i = 0; i < 30 && where().endsWith("list"); i++) {               // LEFT is a step on a choice, so from another row
            screen.press(MenuOnScreen.LEFT);
            if (where().endsWith("list")) screen.press(MenuOnScreen.DOWN);
        }
        assertThat(where()).isEqualTo("picture 2 rail");
        for (int i = 0; i < model.spec.allSettings.size(); i++) screen.press(MenuOnScreen.UP);
        List<String> seen = new ArrayList<>();
        for (int i = 0; i < model.spec.allSettings.size(); i++) {
            MenuOnScreen.idle(500);
            String section = screen.panel().allCategory();
            if (!seen.contains(section)) seen.add(section);
            screen.press(MenuOnScreen.RIGHT);
            MenuOnScreen.idle(500);
            if (where().endsWith("list")) {
                screen.press(MenuOnScreen.BACK);
                MenuOnScreen.idle(500);
            }
            assertWithMessage("BACK from the list of " + section).that(where()).isEqualTo(section + " 2 rail");
            screen.press(MenuOnScreen.DOWN);
        }
        assertThat(seen).containsExactlyElementsIn(model.spec.allSettings);
        screen.press(MenuOnScreen.BACK);
        MenuOnScreen.idle(1_000);
        assertThat(where()).isEqualTo("closed");
    }

    /** What a module adds to General stands above the help, which is the last group of the page. */
    @Test
    public void theRowsOfModulesStandAboveTheHelp() {
        screen.show(MenuSpec.GENERAL);
        List<String> headers = new ArrayList<>();
        for (View v : screen.menu.pages.page(MenuSpec.GENERAL).rows()) if (v instanceof HeaderRow) headers.add(((HeaderRow) v).getText().toString());
        String help = RuntimeEnvironment.getApplication().getString(MenuLabels.header(MenuSpec.HELP));
        assertThat(headers).containsAtLeast("before general", "after general", help).inOrder();
    }
}
