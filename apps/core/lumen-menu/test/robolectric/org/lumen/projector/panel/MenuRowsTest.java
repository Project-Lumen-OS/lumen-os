// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.quick.ItemKind;
import org.lumen.projector.R;
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.projector.ui.NewProcess;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.Row;
import org.lumen.projector.ui.SliderRow;
import org.lumen.projector.ui.TextRow;
import org.lumen.projector.ui.ToggleRow;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.ThemeMode;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/**
 * One value, everywhere it stands: the rows of a page, a tile that the user put on the card, the row of a Store module, and the
 * keys of the remote that act on them.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class MenuRowsTest {
    private static final String MODULE = "a.module/speed", SLIDER = "a.module/size";

    private Application app;
    private final TestProjector device = new TestProjector(FeatureId.PICTURE_MODE, FeatureId.PICTURE_PQ, FeatureId.PICTURE_MEMC, FeatureId.PICTURE_PRO,
            FeatureId.PICTURE_DYNAMIC_CONTRAST, FeatureId.PICTURE_WB, FeatureId.PICTURE_WB2, FeatureId.PICTURE_WB2_RED_GAIN, FeatureId.PICTURE_GAMMA,
            FeatureId.PICTURE_HDR_AUTO, FeatureId.PROJECTION_REAR, FeatureId.GAME_MODE, FeatureId.INPUT);
    private FeatureStore store;
    private MenuController menu;
    /** What the module's rows hold in Core, and the presses that came there. */
    private String speed = "slow";
    private final List<String> pressed = new ArrayList<>();
    private final List<Drawable> icons = new ArrayList<>();

    @Before
    public void setUp() throws Exception {
        NamedResources.use(R.class);
        NewProcess.start();                                    // the host of another test would read the settings of that one
        app = RuntimeEnvironment.getApplication();
        TestProjector.profile(app, "\"picture.mode\": {\"options\": [\"standard\", \"movie\"]}, \"picture.pq\": {\"items\": [\"contrast\"], \"min\": 0, \"max\": 100},"
                + " \"picture.memc\": {\"options\": [\"off\", \"low\", \"high\"], \"ordered\": true}, \"picture.dynamic_contrast\": {}, \"picture.pro\": {}, \"picture.hdr_auto\": {},"
                + " \"picture.gamma\": {\"options\": [\"bt1886\", \"manual\"]}, \"picture.wb\": {}, \"picture.wb2\": {},"
                + " \"theme\": {\"options\": [\"light\", \"dark\", \"auto\"]}, \"settings.menu_arrows\": {\"options\": [\"at_once\", \"after_ok\"]}, \"picture.wb2.red_gain\": {\"min\": 0, \"max\": 100},"
                + " \"projection.rear\": {}, \"game.mode\": {\"options\": [\"off\", \"on\", \"auto\"]}, \"input\": {}",
                "\"picture\": {\"stock\": \"t\", \"groups\": [{\"rows\": [\"picture.mode\", \"picture.pq\", \"picture.memc\", \"picture.dynamic_contrast\","
                + " {\"page\": \"picture.pro\", \"groups\": [{\"rows\": [\"picture.wb\", \"picture.gamma\", \"picture.hdr_auto\"]}]}]}]}");
        device.holds.put(FeatureId.PICTURE_MODE, "standard");
        device.holds.put(FeatureId.PQ_CONTRAST, "25");
        device.holds.put(FeatureId.PICTURE_MEMC, "low");
        device.holds.put(FeatureId.PICTURE_DYNAMIC_CONTRAST, "off");
        device.holds.put(FeatureId.PICTURE_WB2_RED_GAIN, "50");
        device.holds.put(FeatureId.PICTURE_GAMMA, "bt1886");
        device.holds.put(FeatureId.PICTURE_HDR_AUTO, "off");
        device.holds.put(FeatureId.PROJECTION_REAR, "off");
        device.holds.put(FeatureId.GAME_MODE, "auto");
        AddOnRows.install(new AddOnRows.Source() {
            @Override public List<AddOnRows.Item> items() {
                return Arrays.asList(new AddOnRows.Item(MODULE, ItemKind.CHOICE, MenuSpec.PICTURE, true, false),
                        new AddOnRows.Item(SLIDER, ItemKind.CHOICE, MenuSpec.PICTURE, true, false));
            }
            @Override public CharSequence title(String key) { return key.endsWith("/switched_off") ? null : key; }
            @Override public Drawable icon(String key) {
                if (!MODULE.equals(key)) return null;
                Drawable d = new ColorDrawable(0xFF102030);
                icons.add(d);
                return d;
            }
            @Override public AddOnRows.Value value(Context c, String key) { return speed == null ? null : new AddOnRows.Value(null, speed); }
            @Override public boolean press(Context c, String key) {
                if (speed == null) return false;
                pressed.add(key);
                speed = "fast";
                return true;
            }
        });
        store = AppStore.of(app, device, new OneThread());
    }

    /** A favourite key of a row whose module is switched off does what it did before; the binding stays for later. */
    @Test
    public void aKeyOfASwitchedOffModuleIsNoBindingForNow() {
        assertThat(AddOnRows.KEYS.off(app, "do:mod:" + MODULE)).isFalse();
        assertThat(AddOnRows.KEYS.off(app, "do:mod:org.lumen.module.other/switched_off")).isTrue();
    }

    @After
    public void close() {
        OverlayPanelHost.get(app).dismissAll();
        idle(2_000);
        AddOnRows.install(null);
    }

    private static void idle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    private void menu(String... items) {
        StringBuilder card = new StringBuilder("{\"v\": 1, \"density\": \"tiles\", \"items\": [{\"id\": \"edit\", \"as\": \"round\"}, {\"id\": \"general\", \"as\": \"round\"}");
        for (String i : items) card.append(", {\"id\": \"").append(i).append("\", \"as\": \"wide\"}");
        Settings.Secure.putString(app.getContentResolver(), "lumen_quick_menu", card + "], \"seen\": []}");
        menu = new MenuController(app, store, null, OverlayPanelHost.get(app));
        idle(0);
        menu.show(null);
        idle(1_000);
    }

    private MenuView panel() { return (MenuView) menu.host().current(); }

    private void press(int key) {
        View window = panel().rootView().getRootView();
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
    }

    private void press(CardTile t) {
        assertThat(t.requestFocus()).isTrue();
        press(KeyEvent.KEYCODE_DPAD_CENTER);
    }

    private static <T extends View> List<T> all(View v, Class<T> type) {
        List<T> out = new ArrayList<>();
        if (type.isInstance(v)) out.add(type.cast(v));
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) out.addAll(all(((ViewGroup) v).getChildAt(i), type));
        return out;
    }

    private CardTile tile(String key) {
        for (CardTile t : all(panel().rootView(), CardTile.class)) if (key.equals(t.key)) return t;
        throw new AssertionError("no tile " + key);
    }

    private String says(String key) { return String.valueOf(tile(key).value()); }

    private String word(int res) { return app.getString(res); }

    private Row row(String key) {
        for (View v : panel().currentPage().rows()) if (v instanceof Row && key.equals(((Row) v).key())) return (Row) v;
        throw new AssertionError("no row " + key + " on " + panel().currentPage().getTitle());
    }

    // ------------------------------------------------------------------ rows
    /** A key of the remote, a Store module and the stored menus know a row by the id of its feature. */
    @Test
    public void everyRowIsNamedByItsFeature() {
        menu();
        menu.show(MenuRequest.PAGE + MenuSpec.PICTURE);
        List<String> keys = new ArrayList<>();
        for (View v : panel().currentPage().rows()) if (v instanceof Row) keys.add(((Row) v).key());
        assertThat(keys).containsExactly("picture.mode", "picture.pq.contrast", "picture.memc", "picture.dynamic_contrast", "picture.pro");
    }

    /** One read, and all of it stands on the page. What the device hides goes, what it closes cannot be changed. */
    @Test
    public void thePageShowsWhatWasRead() {
        menu();
        menu.show(MenuRequest.PAGE + MenuSpec.PICTURE);
        assertThat(((SliderRow) row("picture.pq.contrast")).getValue()).isEqualTo(25);
        assertThat(((ChoiceRow) row("picture.memc")).getSelected()).isEqualTo(1);
        assertThat(((ToggleRow) row("picture.dynamic_contrast")).isChecked()).isFalse();
        device.extra = b -> b.hide(FeatureId.PICTURE_DYNAMIC_CONTRAST).disable(FeatureId.PICTURE_MEMC)
                .options(FeatureId.PICTURE_MODE, Arrays.asList("movie")).put(FeatureId.PICTURE_MODE, "movie");
        store.refresh();
        assertThat(row("picture.dynamic_contrast").getVisibility()).isEqualTo(View.GONE);
        assertThat(row("picture.memc").isRowEnabled()).isFalse();
        assertThat(((ChoiceRow) row("picture.mode")).getSelected()).isEqualTo(0);
        device.holds.remove(FeatureId.PQ_CONTRAST);
        store.refresh();
        assertThat(((SliderRow) row("picture.pq.contrast")).isKnown()).isFalse();
        assertThat(row("picture.pq.contrast").isRowEnabled()).isFalse();
    }

    /** The user steps on while a read comes: his step stays until it was sent; a refused one is gone at once. */
    @Test
    public void aStepStaysUntilTheDeviceAnswered() {
        menu();
        menu.show(MenuRequest.PAGE + MenuSpec.PICTURE);
        idle(1_000);
        ChoiceRow memc = (ChoiceRow) row("picture.memc");
        assertThat(memc.requestFocus()).isTrue();
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        store.refresh();
        assertThat(memc.getSelected()).isEqualTo(2);
        idle(1_000);
        assertThat(device.sent).containsExactly("picture.memc=high");
        device.refuses = true;
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertThat(memc.getSelected()).isEqualTo(1);
        idle(600);
        assertThat(device.sent).containsExactly("picture.memc=high", "picture.memc=low").inOrder();
        assertThat(memc.getSelected()).isEqualTo(2);
    }

    // ------------------------------------------------------------------ tiles
    @Test
    public void aTileSaysWhatItsRowWouldSay() {
        menu("picture.memc", "projection.rear", "picture.pq.contrast");
        assertThat(says("picture.memc")).isEqualTo(word(R.string.lumen_m_panel_low));
        assertThat(says("projection.rear")).isEqualTo(word(R.string.lumen_off));
        assertThat(says("picture.pq.contrast")).isEqualTo("25");
        press(tile("projection.rear"));
        assertThat(device.sent).containsExactly("projection.rear=on");
        assertThat(says("projection.rear")).isEqualTo(word(R.string.lumen_on));
        assertThat(tile("projection.rear").active()).isTrue();
        device.extra = b -> b.disable(FeatureId.PICTURE_MEMC);
        store.refresh();
        press(tile("picture.memc"));
        idle(1_000);
        assertThat(device.sent).hasSize(1);                    // closed now: it only says so
    }

    /** OK steps a choice on: the tile names the step at once, and what follows quickly is sent as one change. */
    @Test
    public void aTileOfAChoiceStepsOn() {
        menu("picture.memc");
        press(tile("picture.memc"));
        assertThat(says("picture.memc")).isEqualTo(word(R.string.lumen_m_panel_high));
        store.refresh();
        press(tile("picture.memc"));
        assertThat(says("picture.memc")).isEqualTo(word(R.string.lumen_m_panel_off));
        assertThat(device.sent).isEmpty();
        idle(1_000);
        assertThat(device.sent).containsExactly("picture.memc=off");
        assertThat(says("picture.memc")).isEqualTo(word(R.string.lumen_m_panel_off));
    }

    /** The colours are the answer to the press, so it does not wait for a second one. The row in All settings is the same setting. */
    @Test
    public void theTileOfTheThemeChangesItAtOnce() {
        menu("theme");
        assertThat(says("theme")).isEqualTo(word(R.string.lumen_qpd_theme_light));
        ThemeMode[] round = {ThemeMode.DARK, ThemeMode.AUTO, ThemeMode.LIGHT};
        int[] names = {R.string.lumen_qpd_theme_dark, R.string.lumen_qpd_theme_auto, R.string.lumen_qpd_theme_light};
        for (int i = 0; i < round.length; i++) {
            press(tile("theme"));
            assertThat(LumenTheme.mode(app)).isEqualTo(round[i]);
            assertThat(says("theme")).isEqualTo(word(names[i]));
        }
        menu.window.openAll(MenuSpec.GENERAL, menu.rows.row(FeatureId.THEME));
        idle(1_000);
        assertThat(row("theme").isFocused()).isTrue();
        press(RIGHT);
        assertThat(LumenTheme.mode(app)).isEqualTo(ThemeMode.DARK);
    }

    /** The input by the name the user knows and the format; the game mode, or that it needs an HDMI input. On every model. */
    @Test
    public void theInputAndTheGameTileSayWhatIsOnScreen() {
        menu("input", "game");
        assertThat(says("game")).isEqualTo(word(R.string.lumen_m_panel_auto));
        assertThat(says("input")).isEqualTo(word(R.string.lumen_m_fmt_sdr));            // the HDMI app does not say it here
        device.extra = b -> b.put(FeatureId.INPUT, "hdmi2").label(FeatureId.INPUT, "hdmi2", "PlayStation 5");
        store.refresh();
        assertThat(says("input")).isEqualTo("PlayStation 5  \u00B7  " + word(R.string.lumen_m_fmt_sdr));
        device.sectionRefusal = Note.of("lumen_m_toast_failed");
        store.refresh();
        assertThat(says("game")).isEqualTo(word(R.string.lumen_m_panel_auto));            // closed by something else than the input
        device.extra = b -> b.put(FeatureId.INPUT, ModuleScreens.HOME).label(FeatureId.INPUT, ModuleScreens.HOME, "Android TV");
        store.refresh();
        assertThat(says("game")).isEqualTo(word(R.string.lumen_hdmi_only));
        assertThat(says("input")).startsWith("Android TV");
    }

    // ------------------------------------------------------------------ rows of Store modules
    private static final class Guest implements MenuController.Extension {
        final SliderRow slider;
        /** The menus of the next tests ask it too. */
        boolean removed;

        Guest(Context c) {
            slider = new SliderRow(c, SLIDER, 0, 10, null);
            slider.setKey(SLIDER);
            slider.setValue(3);
        }

        @Override public void addRows(Context c, Page page) { if (!removed) page.add(slider); }
    }

    /** A module that brings an icon for its row has it on the tile, and one without has the icon of the row's section. */
    @Test
    public void aModuleMayBringTheIconOfItsTile() {
        menu(MODULE, SLIDER);
        CardTile own = tile(MODULE), other = tile(SLIDER);
        assertThat(icons).isNotEmpty();
        assertThat(own.verifyDrawable(icons.get(icons.size() - 1))).isTrue();
        for (Drawable d : icons) assertThat(other.verifyDrawable(d)).isFalse();
        icons.clear();
        menu.moduleRowsReplaced();                                         // another version of the module, with another icon
        assertThat(icons).isNotEmpty();
        assertThat(tile(MODULE).verifyDrawable(icons.get(icons.size() - 1))).isTrue();
    }

    /** Core has the value and takes the press; the row on the page is asked for nothing. Only a slider needs it for its strip. */
    @Test
    public void theTileOfAModuleAsksCore() {
        menu(MODULE, SLIDER);
        assertThat(says(MODULE)).isEqualTo("slow");
        press(tile(MODULE));
        assertThat(pressed).containsExactly(MODULE);
        assertThat(says(MODULE)).isEqualTo("fast");
        speed = "slow";
        menu.moduleRowsChanged();                              // written somewhere else, by the module itself
        assertThat(says(MODULE)).isEqualTo("slow");
        press(tile(SLIDER));
        assertThat(pressed).containsExactly(MODULE, SLIDER);   // no page has it: one step
        Guest guest = new Guest(app);
        MenuController.addExtension(MenuSpec.PICTURE, Collections.singletonList("picture.memc"), guest, menu);
        press(tile(SLIDER));
        assertThat(pressed).hasSize(2);
        assertThat(all(panel().rootView(), AdjustStrip.class)).hasSize(1);
        press(KeyEvent.KEYCODE_BACK);
        guest.removed = true;
        speed = null;
        menu.moduleRowsChanged();
        press(tile(MODULE));
        assertThat(tile(MODULE).value()).isNull();
        assertThat(pressed).hasSize(2);
    }

    // ------------------------------------------------------------------ the professional settings
    /** OK on one of them hides the menu for the strip, as on the page before it. */
    @Test
    public void theStripOpensOnAProfessionalSettingToo() {
        menu();
        menu.show(MenuRequest.PRO_PAGE);
        idle(1_000);
        ChoiceRow gamma = (ChoiceRow) row("picture.gamma");
        assertThat(gamma.requestFocus()).isTrue();
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        assertThat(all(panel().rootView(), AdjustStrip.class)).hasSize(1);
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertThat(gamma.getSelected()).isEqualTo(1);
        press(KeyEvent.KEYCODE_BACK);
        assertThat(all(panel().rootView(), AdjustStrip.class)).isEmpty();
        assertThat(row("picture.gamma").getVisibility()).isEqualTo(View.VISIBLE);
    }

    /** Without the 11 points the page shows the 2 points itself, and it says on top whose values they are. */
    @Test
    public void theWhiteBalanceSaysWhoseItIs() {
        device.extra = b -> b.note(FeatureId.PICTURE_WB, "HDMI 1");
        menu();
        menu.show(MenuRequest.PRO_PAGE);
        idle(1_000);
        assertThat(row("picture.wb").requestFocus()).isTrue();
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        idle(1_000);
        assertThat(((SliderRow) row("picture.wb2.red_gain")).getValue()).isEqualTo(50);
        TextRow line = (TextRow) panel().currentPage().rows().get(0);
        assertThat(line.getVisibility()).isEqualTo(View.VISIBLE);
        device.extra = b -> { };
        store.refresh();
        assertThat(line.getVisibility()).isEqualTo(View.GONE);
    }

    private void closed() {
        menu();
        menu.dismiss();
        idle(2_000);
    }

    /** A key of the remote reads first: it changes what is set now, not what the row showed last, and opens no window for a switch. */
    @Test
    public void aKeyActsOnTheRowOnceItWasRead() {
        closed();
        List<String> offered = new ArrayList<>();
        for (ProKeys.Item i : menu.proKeys().items()) offered.add(i.key + " " + i.kind);
        assertThat(offered).containsExactly("picture.wb OPEN", "picture.gamma BAR", "picture.hdr_auto FLIP").inOrder();
        menu.proKeys().press("picture.hdr_auto");
        assertThat(device.sent).containsExactly("picture.hdr_auto=on");
        assertThat(menu.isShowing()).isFalse();
        device.slow = true;
        device.holds.put(FeatureId.PICTURE_HDR_AUTO, "off");
        menu.proKeys().press("picture.hdr_auto");
        assertThat(device.sent).hasSize(1);
        device.answer();
        assertThat(device.sent).containsExactly("picture.hdr_auto=on", "picture.hdr_auto=on");
        idle(6_000);
        menu.proKeys().press("picture.gamma");
        idle(ProKeys.READ_MS + 1);
        device.answer();                                       // too late: the press is dropped
        assertThat(menu.proKeys().bar()).isNull();
        device.slow = false;
        device.refusal = Note.of("lumen_m_toast_failed");
        menu.proKeys().press("picture.hdr_auto");
        assertThat(device.sent).hasSize(2);                    // the page is closed now
    }

    /** A key that was given a setting before the rows were features of the menu still finds it, on whatever page it stands now. */
    @Test
    public void aKeyWithAnOldNameFindsItsRow() {
        closed();
        menu.proKeys().press("hdr");
        assertThat(device.sent).containsExactly("picture.hdr_auto=on");
        menu.proKeys().press("red_gain");
        assertThat(menu.proKeys().bar()).isNotNull();
        assertThat(menu.proKeys().bar().key).isEqualTo("picture.wb2.red_gain");
        menu.proKeys().press("red_gain");                      // the same key again closes its bar
        assertThat(menu.proKeys().bar() == null || !menu.proKeys().bar().isShowing()).isTrue();
        menu.proKeys().press("noise");                         // this model has no such row
        menu.proKeys().press("nothing");
        assertThat(device.sent).hasSize(1);
    }

    @Test
    public void aTileFollowsEveryRead() {
        menu("picture.memc");
        for (String[] c : new String[][] {{"off", word(R.string.lumen_m_panel_off)}, {"high", word(R.string.lumen_m_panel_high)}}) {
            device.holds.put(FeatureId.PICTURE_MEMC, c[0]);
            store.refresh();
            assertWithMessage(c[0]).that(says("picture.memc")).isEqualTo(c[1]);
        }
        device.ready = false;
        store.refresh();
        assertThat(tile("picture.memc").value()).isNull();
    }

    // ------------------------------------------------------------------ LEFT and RIGHT change a value only after OK
    private static final int OK = KeyEvent.KEYCODE_DPAD_CENTER, LEFT = KeyEvent.KEYCODE_DPAD_LEFT, RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT;

    private Row focused(String key) {
        Row r = row(key);
        assertThat(r.requestFocus()).isTrue();
        return r;
    }

    private void arrows(String when) { assertThat(MenuLookPrefs.set(app, FeatureId.SETTINGS_MENU_ARROWS, when)).isTrue(); }

    /** A picture setting has the strip, and there the arrows change it. */
    @Test
    public void afterOkTheArrowsChangeAPictureSettingInTheStrip() {
        arrows("after_ok");
        menu();
        menu.show(MenuRequest.PAGE + MenuSpec.PICTURE);
        idle(1_000);
        ChoiceRow memc = (ChoiceRow) focused("picture.memc");
        press(RIGHT);
        idle(1_000);
        assertThat(memc.getSelected()).isEqualTo(1);
        press(OK);
        assertThat(all(panel().rootView(), AdjustStrip.class)).hasSize(1);
        press(RIGHT);
        idle(1_000);
        press(KeyEvent.KEYCODE_DPAD_UP);
        press(RIGHT);
        idle(1_000);
        assertThat(device.sent).containsExactly("picture.memc=high", "picture.pq.contrast=26").inOrder();
        press(OK);
        assertThat(all(panel().rootView(), AdjustStrip.class)).isEmpty();
        assertThat(row("picture.pq.contrast").isFocused()).isTrue();
        int depth = panel().depth();
        press(LEFT);
        idle(1_000);
        assertThat(panel().depth()).isEqualTo(depth - 1);
        assertThat(device.sent).hasSize(2);
    }

    /** Any other choice is taken where it stands. New values that come meanwhile leave it with the user. */
    @Test
    public void afterOkARowWithoutTheStripIsTakenInItsPlace() {
        arrows("after_ok");
        menu();
        menu.show(MenuRequest.ROW + FeatureId.GAME_MODE.id);
        idle(1_000);
        ChoiceRow game = (ChoiceRow) focused("game.mode");
        int depth = panel().depth();
        press(LEFT);
        idle(1_000);
        assertThat(panel().depth()).isEqualTo(depth - 1);
        menu.show(MenuRequest.ROW + FeatureId.GAME_MODE.id);
        idle(1_000);
        press(OK);
        assertThat(all(panel().rootView(), AdjustStrip.class)).isEmpty();
        press(LEFT);
        idle(1_000);
        store.refresh();
        press(LEFT);
        idle(1_000);
        assertThat(device.sent).containsExactly("game.mode=on", "game.mode=off").inOrder();
        press(OK);
        assertThat(game.isActivated()).isFalse();
        press(RIGHT);
        idle(1_000);
        assertThat(device.sent).hasSize(2);
        press(OK);
        press(KeyEvent.KEYCODE_DPAD_DOWN);                     // on to another row: this one is let go
        assertThat(game.isActivated()).isFalse();
    }

    /** The row of a Store module is no feature of ours. A window that closes over a row that is taken leaves nothing behind. */
    @Test
    public void afterOkASliderOfAModuleIsTakenUntilTheWindowGoes() {
        arrows("after_ok");
        menu();
        Guest guest = new Guest(app);
        MenuController.addExtension(MenuSpec.PICTURE, Collections.singletonList("picture.memc"), guest, menu);
        try {
            for (int i = 0; i < 2; i++) {
                menu.show(MenuRequest.PAGE + MenuSpec.PICTURE);
                idle(1_000);
                focused(SLIDER);
                press(RIGHT);
                assertThat(guest.slider.getValue()).isEqualTo(3 + i);
                press(OK);
                press(RIGHT);
                assertThat(guest.slider.getValue()).isEqualTo(4 + i);
                menu.dismiss();
                idle(2_000);
                assertThat(guest.slider.isActivated()).isFalse();
            }
        } finally {
            guest.removed = true;
        }
    }

    /** A row that is closed now does not hold LEFT either, and says why only to somebody who wants to change it. */
    @Test
    public void afterOkAClosedRowLetsLeftOut() {
        arrows("after_ok");
        menu();
        menu.show(MenuRequest.ROW + FeatureId.GAME_MODE.id);
        idle(1_000);
        ChoiceRow game = (ChoiceRow) focused("game.mode");
        device.refusal = Note.of("lumen_m_toast_failed");
        press(OK);
        press(RIGHT);
        idle(1_000);
        assertThat(game.getSelected()).isEqualTo(2);
        press(OK);
        int depth = panel().depth();
        press(LEFT);
        idle(1_000);
        assertThat(panel().depth()).isEqualTo(depth - 1);
        assertThat(device.sent).isEmpty();
    }

    /** A tile of the card steps on with OK as before. */
    @Test
    public void afterOkTheCardIsAsBefore() {
        arrows("after_ok");
        menu("picture.memc");
        press(tile("picture.memc"));
        idle(1_000);
        assertThat(device.sent).containsExactly("picture.memc=high");
    }

    /** The choice itself: the menu opens again on its row, and the arrows are the other ones at once. */
    @Test
    public void theChoiceOfTheArrowsHoldsAtOnce() {
        menu();
        menu.window.openAll(MenuSpec.GENERAL, menu.rows.row(FeatureId.SETTINGS_MENU_ARROWS));
        idle(1_000);
        press(RIGHT);
        idle(3_000);
        assertThat(MenuLookPrefs.afterOk(app)).isTrue();
        ChoiceRow arrows = (ChoiceRow) row("settings.menu_arrows");
        assertThat(arrows.isFocused()).isTrue();
        press(RIGHT);
        press(LEFT);                                            // to the sections
        idle(1_000);
        assertThat(arrows.isFocused()).isFalse();
        press(RIGHT);
        idle(1_000);
        assertThat(arrows.requestFocus()).isTrue();
        press(OK);
        press(LEFT);
        idle(3_000);
        assertThat(MenuLookPrefs.afterOk(app)).isFalse();
    }
}
