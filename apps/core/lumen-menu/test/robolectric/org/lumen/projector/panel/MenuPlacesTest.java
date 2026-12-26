// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;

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
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.TextRow;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

/**
 * Which page a request from outside opens, from the request to the page on screen: Lumen Home's tiles, the old addresses of
 * the settings, a key of the remote. A projector without a game menu is asked for it too (the Play 6).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class MenuPlacesTest {
    private Application app;
    private MenuController menu;

    private static final class Device implements ProjectorFeatures {
        @Override public Set<FeatureId> implemented() {
            return EnumSet.of(FeatureId.PICTURE_MODE, FeatureId.PICTURE_SETTINGS, FeatureId.PICTURE_DYNAMIC_CONTRAST, FeatureId.GAME_MODE,
                    FeatureId.KEYSTONE_REALTIME, FeatureId.PROJECTION_MODE);
        }
        @Override public boolean ready() { return true; }
        @Override public void read(Consumer<MenuState> cb) {
            cb.accept(MenuState.builder().put(FeatureId.PICTURE_MODE, "movie").put(FeatureId.GAME_MODE, "off").format(HdrFormat.SDR).build());
        }
        @Override public void set(FeatureId f, String value, Consumer<Result> cb) { throw new AssertionError("nothing is changed"); }
        @Override public void run(FeatureId action, Consumer<Result> cb) { throw new AssertionError("no action is pressed"); }
        @Override public boolean open(FeatureId screen, Runnable onClosed) { throw new AssertionError("no screen is opened"); }
    }

    @Before
    public void setUp() throws Exception {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        String profile = "{\"schema\": 1, \"device\": \"t\", \"model\": \"T\", \"features\": {"
                + "\"picture.mode\": {\"options\": [\"standard\", \"movie\"]}, \"picture.settings\": {}, \"picture.dynamic_contrast\": {},"
                + " \"game.mode\": {\"options\": [\"off\", \"on\"]}, \"keystone.realtime\": {},"
                + " \"projection.mode\": {\"options\": [\"table\", \"ceiling\"]}, \"settings.licences\": {}},"
                + " \"sections\": {\"picture\": {\"stock\": \"t\", \"groups\": [{\"header\": \"image\", \"rows\": [\"picture.mode\","
                + " {\"page\": \"picture.settings\", \"groups\": [{\"rows\": [\"picture.dynamic_contrast\"]}]}]}]}},"
                + " \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"none\"}, \"game_menu\": {\"enabled\": false}}";
        File assets = File.createTempFile("profile", ".zip", app.getCacheDir());
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(assets))) {
            z.putNextEntry(new ZipEntry("assets/" + MenuController.PROFILE_ASSET));
            z.write(profile.getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        assertThat(app.getAssets().addAssetPath(assets.getPath())).isGreaterThan(0);
        menu = new MenuController(app, AppStore.of(app, new Device(), new OneThread()), null, OverlayPanelHost.get(app));
        assertThat(menu.profile().problems()).isEmpty();
        idle(0);
    }

    @After
    public void close() {
        OverlayPanelHost.get(app).dismissAll();
        idle(2_000);
    }

    private static void idle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    private MenuView panel() { return (MenuView) OverlayPanelHost.get(app).current(); }

    /** The title of the page a request opens in a closed menu, "card" for the card alone. */
    private String opens(String action, String section) {
        menu.dismiss();
        idle(2_000);
        menu.show(MenuRequest.place(action, section));
        idle(1_000);
        MenuView p = panel();
        assertThat(p != null && p.isShowing()).isTrue();
        return p.depth() == 1 ? "card" : String.valueOf(p.currentPage().getTitle());
    }

    private String home(String section) { return opens(MenuRequest.SHOW_PANEL, section); }

    /** The same for a button of a remote. */
    private String button(int code) { return home(KeyPlaces.of(code)); }

    private void back() {
        View window = panel().rootView().getRootView();
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK));
        window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK));
        idle(1_000);
    }

    private boolean open() { return panel() != null && panel().isShowing(); }

    @Test
    public void theTilesOfLumenHomeOpenTheirPage() {
        String keystone = home("keystone"), game = home("game"), projection = home("projection_mode");
        assertThat(keystone).isNotEqualTo("card");
        assertThat(home("projection")).isEqualTo(keystone);
        assertThat(game).isNotIn(java.util.Arrays.asList("card", keystone));
        assertThat(home("hdmi")).isEqualTo(game);
        assertThat(projection).isNotIn(java.util.Arrays.asList("card", keystone, game));
    }

    /** Settings > About, the settings of the HDMI app: their old screens send the menu's address of the page. */
    @Test
    public void theOldAddressesOpenTheirPageAndNotTheCard() {
        assertThat(home(FeatureId.SETTINGS_HDMI.id)).isEqualTo("lumen_m_hdmi_options");
        StockSystemPage.install(new StockSystemPage.Owner() {
            @Override public int title() { return R.string.lumen_m_about; }
            @Override public int warning() { return R.string.lumen_cancel; }
            @Override public Page make(Context app, Consumer<Page> refresh) { throw new AssertionError("nobody has said yes"); }
        });
        assertThat(home(MenuRequest.STOCK_SYSTEM)).isEqualTo("lumen_m_about");
        View first = panel().currentPage().rows().get(0);                    // what the way back erases, before the page itself
        assertThat(((TextRow) first).getText().toString()).isEqualTo("lumen_cancel");
    }

    @Test
    public void withoutThePageOfAMakerTheWayBackIsTheCard() {
        StockSystemPage.install(null);
        assertThat(home(MenuRequest.STOCK_SYSTEM)).isEqualTo("card");
    }

    @Test
    public void whatThisProjectorDoesNotHaveIsTheCard() {
        assertThat(home("sound")).isEqualTo("card");
        assertThat(home("something new")).isEqualTo("card");
        assertThat(home(null)).isEqualTo("card");
        assertThat(opens(MenuRequest.QUICK_3D, null)).isEqualTo("card");
        assertThat(opens(MenuRequest.BRIGHTNESS, null)).isEqualTo("card");
    }

    /** "Brightness", said to a projector without a light level: that of its picture. */
    @Test
    public void withoutALightLevelTheBrightnessIsOnThePicturePage() throws Exception {
        String picture = home("picture");
        assertThat(picture).isNotEqualTo("card");
        TestProjector.profile(app, "\"picture.mode\": {\"options\": [\"standard\", \"movie\"]}, \"picture.pq\": {\"items\": [\"brightness\"], \"min\": 0, \"max\": 50}");
        menu.dispose();
        menu = new MenuController(app, AppStore.of(app, new Device(), new OneThread()), null, OverlayPanelHost.get(app));
        assertThat(home(MenuSpec.LAMP)).isEqualTo(picture);
    }

    @Test
    public void theKeysOfTheRemoteOpenTheirPageAndOneBackClosesIt() {
        assertThat(opens(MenuRequest.PICTURE_PRO, null)).isNotEqualTo("card");
        assertThat(panel().currentPage().rows()).hasSize(3);          // the format, the note line and the one professional row
        back();
        assertThat(open()).isFalse();
        String game = home("game");
        back();
        assertThat(open()).isTrue();                                          // a tile's page: back to the card
        assertThat(opens(MenuRequest.GAME_MODE, null)).isEqualTo(game);
        back();
        assertThat(open()).isFalse();
    }

    /** The buttons of the RS30 and X50 remotes, also in the hand of somebody whose projector came with another one. */
    @Test
    public void thePictureButtonsOpenTheirPageAndOneBackClosesIt() {
        String picture = home("picture"), pro = opens(MenuRequest.PICTURE_PRO, null);
        assertThat(picture).isNotEqualTo("card");
        assertThat(button(KeyEvent.KEYCODE_TV_ZOOM_MODE)).isEqualTo(picture);
        back();
        assertThat(open()).isFalse();
        assertThat(button(KeyEvent.KEYCODE_TV_TIMER_PROGRAMMING)).isEqualTo(pro);
        back();
        assertThat(open()).isFalse();
        assertThat(button(KeyEvent.KEYCODE_TV_NETWORK)).isEqualTo(home("keystone"));
        assertThat(button(KeyEvent.KEYCODE_TV_NUMBER_ENTRY)).isEqualTo("card");              // no light level here: the card
        assertThat(KeyPlaces.of(KeyEvent.KEYCODE_SETTINGS)).isNull();
    }

    /** The action is offered wherever the game mode is, and a Play 6 has no game menu. */
    @Test
    public void theGameMenuKeyOpensTheGamePageWhereThereIsNoGameMenu() {
        String game = home("game");
        assertThat(opens(MenuRequest.GAME_MENU, null)).isEqualTo(game);
        back();
        assertThat(open()).isFalse();
    }
}
