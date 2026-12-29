// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.EnumSet;
import java.util.Set;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.HdrFormat;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.R;
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.projector.ui.NewProcess;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.Row;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/**
 * BACK in the menu with the keys of the remote: one level up each time, and at once out of the menu on the page that a key
 * of the remote opened. The rail of All settings is the level above every list.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class MenuBackTest {
    private static final int BACK = KeyEvent.KEYCODE_BACK, LEFT = KeyEvent.KEYCODE_DPAD_LEFT, RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT,
            UP = KeyEvent.KEYCODE_DPAD_UP, DOWN = KeyEvent.KEYCODE_DPAD_DOWN, OK = KeyEvent.KEYCODE_DPAD_CENTER;

    private Application app;
    private MenuController menu;

    /** A projector with a picture page that opens a page of its own, and a sound page. */
    private static final class Device implements ProjectorFeatures {
        @Override public Set<FeatureId> implemented() {
            return EnumSet.of(FeatureId.PICTURE_MODE, FeatureId.PICTURE_SETTINGS, FeatureId.PICTURE_DYNAMIC_CONTRAST, FeatureId.SOUND_MODE);
        }
        @Override public boolean ready() { return true; }
        @Override public void read(Consumer<MenuState> cb) {
            cb.accept(MenuState.builder().put(FeatureId.PICTURE_MODE, "movie").put(FeatureId.SOUND_MODE, "music")
                    .on(FeatureId.PICTURE_DYNAMIC_CONTRAST, true).format(HdrFormat.SDR).build());
        }
        @Override public void set(FeatureId f, String value, Consumer<Result> cb) { throw new AssertionError("nothing is changed"); }
        @Override public void run(FeatureId action, Consumer<Result> cb) { throw new AssertionError("no action is pressed"); }
        @Override public boolean open(FeatureId screen, Runnable onClosed) { throw new AssertionError("no screen is opened"); }
    }

    /** The settings button opens Picture. */
    @Before
    public void setUp() throws Exception {
        NamedResources.use(R.class);
        NewProcess.start();                                    // the host of another test would read the settings of that one
        app = RuntimeEnvironment.getApplication();
        String profile = "{\"schema\": 1, \"device\": \"t\", \"model\": \"T\", \"features\": {"
                + "\"picture.mode\": {\"options\": [\"standard\", \"movie\"]}, \"picture.settings\": {}, \"picture.dynamic_contrast\": {},"
                + " \"sound.mode\": {\"options\": [\"music\", \"movie\"]}},"
                + " \"sections\": {\"picture\": {\"stock\": \"t\", \"groups\": [{\"header\": \"image\", \"rows\": [\"picture.mode\","
                + " {\"page\": \"picture.settings\", \"groups\": [{\"rows\": [\"picture.dynamic_contrast\"]}]}]}]}},"
                + " \"keys\": {\"gear_short\": \"picture\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}";
        File assets = File.createTempFile("profile", ".zip", app.getCacheDir());
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(assets))) {
            z.putNextEntry(new ZipEntry("assets/" + MenuController.PROFILE_ASSET));
            z.write(profile.getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        assertThat(app.getAssets().addAssetPath(assets.getPath())).isGreaterThan(0);
        menu = new MenuController(app, AppStore.of(app, new Device(), new OneThread()), null, OverlayPanelHost.get(app));
        assertThat(menu.profile().problems()).isEmpty();
        assertThat(GearKeyPrefs.set(app, "picture")).isTrue();
        idle(0);
    }

    @After
    public void close() {
        OverlayPanelHost.get(app).dismissAll();
        idle(2_000);
    }

    private static void idle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    private MenuView panel() { return (MenuView) OverlayPanelHost.get(app).current(); }

    private void press(int... keys) {
        for (int k : keys) {
            View window = panel().rootView().getRootView();
            window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, k));
            window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, k));
            idle(1_000);
        }
    }

    private void gear() {
        menu.onGearShort();
        idle(1_000);
    }

    /** Where the menu is: "closed", "card", else the section with its depth and "rail" or "list", or "popup". */
    private String where() {
        MenuView p = panel();
        if (p == null || !p.isShowing()) return "closed";
        if (p.depth() == 1) return "card";
        View f = p.rootView().findFocus();
        if (p.allCategory() == null) return "popup " + p.depth();
        return p.allCategory() + " " + p.depth() + (f instanceof Row ? " list" : " rail");
    }

    /** From the list of Picture to the rail: LEFT, but not on the picture mode, which it would change. */
    private void toRail() {
        press(DOWN, LEFT);
        assertThat(where()).isEqualTo("picture 2 rail");
    }

    /** From the rail to the section {@code key}, up or down. */
    private void toSection(String key) {
        for (int i = 0; i < 10 && !where().startsWith(key + " "); i++) press(DOWN);
        for (int i = 0; i < 10 && !where().startsWith(key + " "); i++) press(UP);
        assertThat(where()).isEqualTo(key + " 2 rail");
    }

    // ------------------------------------------------------------------ the page that a key opened
    @Test
    public void onePressClosesThePageThatTheSettingsButtonOpened() {
        gear();
        assertThat(where()).isEqualTo("picture 2 list");
        press(BACK);
        assertThat(where()).isEqualTo("closed");
    }

    @Test
    public void onePressClosesItFromTheRailToo() {
        gear();
        toRail();
        press(BACK);
        assertThat(where()).isEqualTo("closed");
    }

    @Test
    public void aPageOpenedFromItGoesBackToItFirst() {
        gear();
        for (int i = 0; i < 10 && where().equals("picture 2 list"); i++) {
            if (panel().rootView().findFocus() instanceof org.lumen.projector.ui.NavRow) press(OK);
            else press(DOWN);
        }
        assertThat(where()).isEqualTo("picture 3 list");
        press(BACK);
        assertThat(where()).isEqualTo("picture 2 list");
        press(BACK);
        assertThat(where()).isEqualTo("closed");
    }

    // ------------------------------------------------------------------ where the user went by himself
    @Test
    public void theListOfAnotherSectionGoesBackToTheRail() {
        gear();
        toRail();
        toSection(MenuSpec.SOUND);
        press(RIGHT);
        assertThat(where()).isEqualTo("sound 2 list");
        press(BACK);
        assertThat(where()).isEqualTo("sound 2 rail");
        press(BACK);
        assertThat(where()).isEqualTo("closed");
    }

    @Test
    public void theSameListEnteredFromTheRailGoesBackToTheRail() {
        gear();
        toRail();
        press(OK);
        assertThat(where()).isEqualTo("picture 2 list");
        press(BACK);
        assertThat(where()).isEqualTo("picture 2 rail");
        press(BACK);
        assertThat(where()).isEqualTo("closed");
    }

    @Test
    public void aPanelOpenedFromTheQuickMenuGoesBackToIt() {
        gear();
        toRail();
        press(LEFT);
        assertThat(where()).isEqualTo("card");
        menu.show(MenuSpec.PICTURE);
        idle(1_000);
        assertThat(where()).isEqualTo("popup 2");
        press(BACK);
        assertThat(where()).isEqualTo("card");
    }

    /**
     * The tile Picture settings, which the user put into the quick menu, opens the whole Picture page beside it, and BACK
     * goes back to that tile. The Picture tile next to it still opens the list of picture modes.
     */
    @Test
    public void theTileOfThePicturePageOpensItAndTakesTheFocusBack() {
        Settings.Secure.putString(app.getContentResolver(), "lumen_quick_menu", "{\"v\": 1, \"density\": \"tiles\", \"items\": ["
                + "{\"id\": \"edit\", \"as\": \"round\"}, {\"id\": \"general\", \"as\": \"round\"}, {\"id\": \"picture\", \"as\": \"wide\"},"
                + " {\"id\": \"page:picture\", \"as\": \"wide\"}], \"seen\": []}");
        menu.show((String) null);
        idle(1_000);
        for (String[] tile : new String[][] {{"page:picture", "ChoiceRow"}, {"picture", "CheckRow"}}) {
            assertThat(tile(panel().rootView(), tile[0]).requestFocus()).isTrue();
            press(OK);
            assertThat(where()).isEqualTo("popup 2");
            View first = panel().currentPage().rows().stream().filter(v -> v instanceof Row).findFirst().get();
            assertThat(first.getClass().getSimpleName()).isEqualTo(tile[1]);
            press(BACK);
            assertThat(where()).isEqualTo("card");
            assertThat(((CardTile) panel().rootView().findFocus()).key).isEqualTo(tile[0]);
        }
    }

    private static CardTile tile(View v, String key) {
        if (v instanceof CardTile && key.equals(((CardTile) v).key)) return (CardTile) v;
        for (int i = 0; v instanceof ViewGroup && i < ((ViewGroup) v).getChildCount(); i++) {
            CardTile t = tile(((ViewGroup) v).getChildAt(i), key);
            if (t != null) return t;
        }
        return null;
    }

    /** The next press of a key opens a page of its own again. */
    @Test
    public void aKeyPressedLaterHasItsOwnPage() {
        gear();
        toRail();
        press(OK);
        menu.show(MenuRequest.key(MenuSpec.PICTURE));
        idle(1_000);
        assertThat(where()).isEqualTo("popup 2");
        press(BACK);
        assertThat(where()).isEqualTo("closed");
    }

    /** Without a key it was always one level: list, rail, quick menu. */
    @Test
    public void allSettingsFromTheQuickMenuGoesBackToIt() {
        menu.show(MenuSpec.GENERAL);
        idle(1_000);
        toSection(MenuSpec.SOUND);
        press(RIGHT);
        assertThat(where()).isEqualTo("sound 2 list");
        press(BACK);
        assertThat(where()).isEqualTo("sound 2 rail");
        press(BACK);
        assertThat(where()).isEqualTo("card");
        press(BACK);
        assertThat(where()).isEqualTo("closed");
    }

    // ------------------------------------------------------------------ LEFT and RIGHT change a value only after OK
    private void afterOk() { assertThat(MenuLookPrefs.set(app, FeatureId.SETTINGS_MENU_ARROWS, "after_ok")).isTrue(); }

    /** The device throws at every change. */
    @Test
    public void afterOkLeftLeadsFromAChoiceToTheSections() {
        afterOk();
        gear();
        View mode = panel().rootView().findFocus();
        assertThat(((Row) mode).key()).isEqualTo("picture.mode");
        press(RIGHT);
        assertThat(where()).isEqualTo("picture 2 list");
        assertThat(mode.isFocused()).isTrue();
        press(LEFT);
        assertThat(where()).isEqualTo("picture 2 rail");
        assertThat(((ChoiceRow) mode).getSelected()).isEqualTo(1);
        press(RIGHT, OK);                                       // the picture mode has its list, as before
        assertThat(where()).isEqualTo("picture 3 list");
        press(LEFT);
        assertThat(where()).isEqualTo("picture 2 list");
    }

    /** BACK first lets go of the row that OK has taken, on the page of a key too. */
    @Test
    public void afterOkBackLetsGoOfTheRowFirst() {
        afterOk();
        gear();
        press(LEFT);
        toSection(MenuSpec.SOUND);
        press(RIGHT);
        for (int i = 0; i < 10 && !"sound.mode".equals(((Row) panel().rootView().findFocus()).key()); i++) press(DOWN);
        View mode = panel().rootView().findFocus();
        assertThat(((Row) mode).key()).isEqualTo("sound.mode");
        press(OK);
        assertThat(mode.isActivated()).isTrue();
        press(BACK);
        assertThat(mode.isActivated()).isFalse();
        assertThat(where()).isEqualTo("sound 2 list");
        press(BACK);
        assertThat(where()).isEqualTo("sound 2 rail");
    }

    @Test
    public void afterOkLeftClosesThePopup() {
        afterOk();
        Settings.Secure.putString(app.getContentResolver(), "lumen_quick_menu", "{\"v\": 1, \"density\": \"tiles\", \"items\": ["
                + "{\"id\": \"edit\", \"as\": \"round\"}, {\"id\": \"general\", \"as\": \"round\"}, {\"id\": \"page:picture\", \"as\": \"wide\"}], \"seen\": []}");
        menu.show((String) null);
        idle(1_000);
        assertThat(tile(panel().rootView(), "page:picture").requestFocus()).isTrue();
        press(OK);
        assertThat(panel().rootView().findFocus()).isInstanceOf(ChoiceRow.class);
        press(RIGHT);
        assertThat(where()).isEqualTo("popup 2");
        press(LEFT);
        assertThat(where()).isEqualTo("card");
    }
}
