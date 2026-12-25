// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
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
import org.lumen.projector.ui.HeaderRow;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.Row;
import org.lumen.projector.ui.SliderRow;
import org.lumen.projector.ui.ToggleRow;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/**
 * One value, everywhere it stands: the rows of a page, a tile that the user put on the card, the row of a Store module, a page
 * of the family's own, and the keys of the remote that act on them.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class MenuRowsTest {
    private static final String MODULE = "a.module/speed", SLIDER = "a.module/size";

    private Application app;
    private final TestProjector device = new TestProjector(FeatureId.PICTURE_MODE, FeatureId.PICTURE_PQ, FeatureId.PICTURE_MEMC, FeatureId.PICTURE_PRO,
            FeatureId.PICTURE_DYNAMIC_CONTRAST, FeatureId.PROJECTION_REAR, FeatureId.GAME_MODE, FeatureId.INPUT);
    private FeatureStore store;
    private MenuController menu;
    /** What the module's rows hold in Core, and the presses that came there. */
    private String speed = "slow";
    private final List<String> pressed = new ArrayList<>();
    /** The family's own professional page, its reads. */
    private final Page pro = new Page("professional");
    private int proReads;

    @Before
    public void setUp() throws Exception {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        TestProjector.profile(app, "\"picture.mode\": {\"options\": [\"standard\", \"movie\"]}, \"picture.pq\": {\"items\": [\"contrast\"], \"min\": 0, \"max\": 100},"
                + " \"picture.memc\": {\"options\": [\"off\", \"low\", \"high\"], \"ordered\": true}, \"picture.dynamic_contrast\": {}, \"picture.pro\": {},"
                + " \"projection.rear\": {}, \"game.mode\": {\"options\": [\"off\", \"on\", \"auto\"]}, \"input\": {}");
        device.holds.put(FeatureId.PICTURE_MODE, "standard");
        device.holds.put(FeatureId.PQ_CONTRAST, "25");
        device.holds.put(FeatureId.PICTURE_MEMC, "low");
        device.holds.put(FeatureId.PICTURE_DYNAMIC_CONTRAST, "off");
        device.holds.put(FeatureId.PROJECTION_REAR, "off");
        device.holds.put(FeatureId.GAME_MODE, "auto");
        AddOnRows.install(new AddOnRows.Source() {
            @Override public List<AddOnRows.Item> items() {
                return Arrays.asList(new AddOnRows.Item(MODULE, ItemKind.CHOICE, MenuSpec.PICTURE, true, false),
                        new AddOnRows.Item(SLIDER, ItemKind.CHOICE, MenuSpec.PICTURE, true, false));
            }
            @Override public CharSequence title(String key) { return key; }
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
        menu = new MenuController(app, store, (f, m) -> f == FeatureId.PICTURE_PRO ? pro : null, OverlayPanelHost.get(app));
        idle(0);
        menu.show(null);
        idle(1_000);
    }

    private QpdPanel panel() { return (QpdPanel) menu.host().current(); }

    private void press(int key) {
        View window = panel().rootView().getRootView();
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
    }

    private void press(QpdTile t) {
        assertThat(t.requestFocus()).isTrue();
        press(KeyEvent.KEYCODE_DPAD_CENTER);
    }

    private static <T extends View> List<T> all(View v, Class<T> type) {
        List<T> out = new ArrayList<>();
        if (type.isInstance(v)) out.add(type.cast(v));
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) out.addAll(all(((ViewGroup) v).getChildAt(i), type));
        return out;
    }

    private QpdTile tile(String key) {
        for (QpdTile t : all(panel().rootView(), QpdTile.class)) if (key.equals(t.key)) return t;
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

    // ------------------------------------------------------------------ the family's own professional page
    private void proPage() {
        pro.add(new HeaderRow(app, "Colour"));
        SliderRow gain = pro.add(new SliderRow(app, "Gain", 0, 100, null));
        gain.setKey("red_gain");
        gain.setValue(50);
        ChoiceRow gamma = pro.add(new ChoiceRow(app, "Gamma", new CharSequence[] {"1", "2", "3"}, null));
        gamma.setKey("gamma");
        gamma.setSelected(0);
        ToggleRow hdr = pro.add(new ToggleRow(app, "HDR", (r, wanted) -> { pressed.add("hdr " + wanted); r.setChecked(wanted); }));
        hdr.setKey("hdr");
        hdr.setChecked(false);
        pro.setOnShown(() -> proReads++);
    }

    /** OK on a setting of it hides the menu for the strip, as on the picture pages that the profile builds. */
    @Test
    public void theStripOpensOnAFamilysOwnPictureSettingsToo() {
        proPage();
        menu();
        menu.show(MenuRequest.PRO_PAGE);
        idle(1_000);
        assertThat(panel().currentPage()).isSameInstanceAs(pro);
        SliderRow gain = (SliderRow) row("red_gain");
        assertThat(gain.requestFocus()).isTrue();
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        List<AdjustStrip> strip = all(panel().rootView(), AdjustStrip.class);
        assertThat(strip).hasSize(1);
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertThat(gain.getValue()).isEqualTo(51);
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        assertThat(row("gamma").isFocused()).isTrue();
        press(KeyEvent.KEYCODE_BACK);
        assertThat(all(panel().rootView(), AdjustStrip.class)).isEmpty();
        assertThat(panel().currentPage()).isSameInstanceAs(pro);
    }

    /** A key of the remote reads the page first; its switch flips without a window, and the row keeps its own way to write. */
    @Test
    public void aKeyActsOnTheRowOnceItWasRead() {
        proPage();
        menu();
        menu.dismiss();
        idle(2_000);
        List<String> offered = new ArrayList<>();
        for (ProKeys.Item i : menu.proKeys().items()) offered.add(i.key + " " + i.kind);
        assertThat(offered).containsExactly("red_gain BAR", "gamma BAR", "hdr FLIP").inOrder();
        menu.proKeys().press("hdr");
        assertThat(proReads).isEqualTo(1);
        assertThat(pressed).isEmpty();
        pro.valuesShown();
        assertThat(pressed).containsExactly("hdr true");
        menu.proKeys().press("red_gain");
        idle(ProKeys.READ_MS + 1);
        pro.valuesShown();                                     // too late: the press is dropped
        assertThat(menu.proKeys().bar()).isNull();
        device.refusal = Note.of("lumen_m_toast_failed");
        menu.proKeys().press("hdr");
        pro.valuesShown();
        assertThat(pressed).containsExactly("hdr true");       // the page is closed now
    }

    /** The professional page that the profile builds: the key waits for the values of the store. */
    @Test
    public void aKeyActsOnAPageOfTheProfileToo() throws Exception {
        TestProjector.profile(app, "\"picture.mode\": {\"options\": [\"standard\", \"movie\"]}, \"picture.settings\": {}, \"picture.dynamic_contrast\": {}",
                "\"picture\": {\"stock\": \"t\", \"groups\": [{\"rows\": [\"picture.mode\", {\"page\": \"picture.settings\", \"groups\": [{\"rows\": [\"picture.dynamic_contrast\"]}]}]}]}");
        device.implemented.add(FeatureId.PICTURE_SETTINGS);
        store = AppStore.of(app, device, new OneThread());
        menu();
        menu.dismiss();
        idle(2_000);
        menu.proKeys().press("picture.dynamic_contrast");
        assertThat(device.sent).containsExactly("picture.dynamic_contrast=on");
        assertThat(menu.isShowing()).isFalse();
        device.holds.put(FeatureId.PICTURE_DYNAMIC_CONTRAST, "on");
        menu.proKeys().press("picture.dynamic_contrast");       // what it is now, not what the row showed last
        assertThat(device.sent).containsExactly("picture.dynamic_contrast=on", "picture.dynamic_contrast=off").inOrder();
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
}
