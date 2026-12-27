// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.menu.HdrFormat;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.R;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.Panel;
import org.lumen.projector.ui.PanelHost;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** When the game menu opens: the held gear and the key of a remote through the projector menu, and once by itself. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class GameMenuTest {
    private Application app;
    private Windows windows;
    private final Projector projector = new Projector();
    private int fallbacks;

    /** A projector whose HDMI input and game mode the test sets. */
    private static final class Projector implements GameMenu.Io {
        int port = 1;
        /** Null: the vendor does not answer. */
        Boolean game = true;
        boolean console;

        @Override public void read(int port, Consumer<GameMenu.Snap> cb) { cb.accept(new GameMenu.Snap()); }
        @Override public void apply(String key, int value, int port, GameMenu.ApplyResult cb) { throw new AssertionError("nothing is changed"); }
        @Override public void fullFrame(Consumer<Boolean> cb) { cb.accept(true); }
        @Override public int activePort() { return port; }
        @Override public boolean isConsolePort(int port) { return console; }
        @Override public void gameRunning(Consumer<Boolean> cb) { cb.accept(game); }
        @Override public void fps(Consumer<Integer> cb) { cb.accept(-1); }
    }

    private static final class Device implements ProjectorFeatures {
        @Override public Set<FeatureId> implemented() { return EnumSet.of(FeatureId.GAME_MODE); }
        @Override public boolean ready() { return true; }
        @Override public void read(Consumer<MenuState> cb) { cb.accept(MenuState.builder().put(FeatureId.GAME_MODE, "on").format(HdrFormat.SDR).build()); }
        @Override public void set(FeatureId f, String value, Consumer<Result> cb) { throw new AssertionError("nothing is changed"); }
        @Override public void run(FeatureId action, Consumer<Result> cb) { throw new AssertionError("no action is pressed"); }
        @Override public boolean open(FeatureId screen, Runnable onClosed) { throw new AssertionError("no screen is opened"); }
    }

    /** Every value is read and written at once. */
    private static final class OneThread implements FeatureStore.Threads {
        @Override public void main(Runnable r) { r.run(); }
        @Override public void later(Runnable r, long ms) { new Handler(Looper.getMainLooper()).postDelayed(r, ms); }
        @Override public void work(Runnable r) { r.run(); }
        @Override public long now() { return SystemClock.uptimeMillis(); }
        @Override public boolean setupDone() { return true; }
    }

    /** The overlay windows of the app, with the notes written down. */
    private static final class Windows implements PanelHost {
        final PanelHost real;
        final List<String> notes = new ArrayList<>();

        Windows(PanelHost real) { this.real = real; }

        @Override public boolean show(Panel p) { return real.show(p); }
        @Override public void dismiss(Panel p) { real.dismiss(p); }
        @Override public void dismissAll() { real.dismissAll(); }
        @Override public Panel current() { return real.current(); }
        @Override public boolean addStatic(View v, WindowManager.LayoutParams lp) { return real.addStatic(v, lp); }
        @Override public void removeStatic(View v) { real.removeStatic(v); }
        @Override public void note(CharSequence text) { notes.add(text.toString()); }
        @Override public void note(CharSequence title, CharSequence text) { notes.add(title + ": " + text); }
        @Override public void toast(int res) { throw new AssertionError("no toast"); }
    }

    @Before
    public void setUp() {
        NamedResources.use(R.class);
        app = RuntimeEnvironment.getApplication();
        windows = new Windows(OverlayPanelHost.get(app));
        GameMenuEntry.set(null);
        GameMenu.sIo = null;
        GameMenu.Watch.sInstance = null;
        Gm3dGate.sBroken = false;
    }

    @After
    public void close() {
        projector.game = false;                                // else the menu shows itself for the first game now
        windows.dismissAll();
        idle(2_000);
        assertThat(GameMenu.isShowing()).isFalse();
    }

    private static void idle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    /** The projector menu of a model whose profile says {@code game} about the game menu, after the start of the app. */
    private MenuController start(String gearLong, String game, GameMenu.Io io) throws Exception {
        String profile = "{\"schema\": 1, \"device\": \"t\", \"model\": \"T\", \"features\": {"
                + "\"game.mode\": {\"options\": [\"off\", \"on\"]}, \"settings.licences\": {}},"
                + " \"keys\": {\"gear_short\": \"quick_menu\", \"gear_long\": \"" + gearLong + "\"}, \"game_menu\": " + game + "}";
        File assets = File.createTempFile("profile", ".zip", app.getCacheDir());
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(assets))) {
            z.putNextEntry(new ZipEntry("assets/" + MenuController.PROFILE_ASSET));
            z.write(profile.getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        assertThat(app.getAssets().addAssetPath(assets.getPath())).isGreaterThan(0);
        assertThat(MenuController.profile(app).problems()).isEmpty();
        MenuController menu = new MenuController(app, AppStore.of(app, new Device(), new OneThread()), null, windows);
        GameMenu.install(app, io, windows);
        return menu;
    }

    private static final String GAME = "{\"enabled\": true, \"items\": [\"lat\", \"theme\"], \"themes\": [\"ps\"], \"cec_detect\": true}";

    private MenuController start() throws Exception { return start("game_menu", GAME, projector); }

    private void holdGear(MenuController menu) {
        menu.onGearLong(() -> fallbacks++);
        idle(1_000);
    }

    private void pressKey(MenuController menu) {
        menu.show(MenuRequest.place(MenuRequest.GAME_MENU, null));
        idle(1_000);
    }

    @Test
    public void theHeldGearOpensItInAGameAndClosesItAgain() throws Exception {
        MenuController menu = start();
        holdGear(menu);
        assertThat(GameMenu.isShowing()).isTrue();
        holdGear(menu);
        assertThat(GameMenu.isShowing()).isFalse();
        assertThat(fallbacks).isEqualTo(0);
    }

    @Test
    public void theHeldGearDoesItsOldJobWithoutAGame() throws Exception {
        MenuController menu = start();
        projector.game = false;
        holdGear(menu);
        assertThat(fallbacks).isEqualTo(1);
        projector.game = true;
        projector.port = -1;
        holdGear(menu);
        assertThat(fallbacks).isEqualTo(2);
        assertThat(GameMenu.isShowing()).isFalse();
    }

    @Test
    public void theKeyOfTheRemoteOpensItOrSaysWhatIsMissing() throws Exception {
        MenuController menu = start();
        projector.port = -1;
        pressKey(menu);
        projector.port = 1;
        projector.game = false;
        pressKey(menu);
        assertThat(windows.notes).containsExactly("lumen_gm_need_source", "lumen_gm_need_game_mode").inOrder();
        assertThat(windows.current()).isNull();
        projector.game = true;
        pressKey(menu);
        assertThat(GameMenu.isShowing()).isTrue();
    }

    @Test
    public void itShowsItselfInTheFirstGameAndNeverAgain() throws Exception {
        start();
        idle(4_000);
        assertThat(GameMenu.isShowing()).isTrue();
        windows.dismissAll();
        idle(2_000);
        projector.game = false;
        idle(4_000);
        projector.game = true;
        idle(8_000);
        assertThat(GameMenu.isShowing()).isFalse();
    }

    /** The vendor answers one question of many not in time: the game runs on, with its crosshair, and the held gear still opens the menu. */
    @Test
    public void aVendorThatDoesNotAnswerHasNotEndedTheGame() throws Exception {
        MenuController menu = start();
        idle(4_000);
        windows.dismissAll();
        idle(2_000);
        projector.game = null;
        idle(4_000);
        assertThat(GameMenu.gameRunning()).isTrue();
        holdGear(menu);
        assertThat(GameMenu.isShowing()).isTrue();
        assertThat(fallbacks).isEqualTo(0);
        windows.dismissAll();
        idle(2_000);
        projector.port = 2;
        idle(4_000);
        assertThat(GameMenu.gameRunning()).isFalse();
        projector.port = 1;
        idle(4_000);
        assertThat(GameMenu.gameRunning()).isFalse();
    }

    /** An app that runs with the settings for games is no console: the menu waits for one on HDMI. */
    @Test
    public void theFirstGameIsOneOnHdmi() throws Exception {
        projector.port = -1;
        start();
        idle(30_000);
        assertThat(GameMenu.isShowing()).isFalse();
        projector.port = 2;
        idle(4_000);
        assertThat(GameMenu.isShowing()).isTrue();
    }

    @Test
    public void aUnitWithoutItGoesOnAsAModelWithoutIt() throws Exception {
        MenuController menu = start("game_menu", GAME, null);
        holdGear(menu);
        assertThat(fallbacks).isEqualTo(1);
        pressKey(menu);
        assertThat(windows.notes).isEmpty();
        assertThat(windows.current()).isInstanceOf(MenuView.class);           // its page Game
        idle(10_000);
        assertThat(GameMenu.isShowing()).isFalse();
    }

    @Test
    public void aProfileWithoutItKeepsItOff() throws Exception {
        MenuController menu = start("none", "{\"enabled\": false}", projector);
        holdGear(menu);
        assertThat(fallbacks).isEqualTo(1);
        idle(10_000);
        assertThat(GameMenu.isShowing()).isFalse();
    }

    private static <T extends View> T find(View v, Class<T> type) {
        if (type.isInstance(v)) return type.cast(v);
        for (int i = 0; v instanceof ViewGroup && i < ((ViewGroup) v).getChildCount(); i++) {
            T t = find(((ViewGroup) v).getChildAt(i), type);
            if (t != null) return t;
        }
        return null;
    }

    private static void draw(View v) { v.draw(new Canvas(Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888))); }

    /** The controller of a console turns on the GPU. Without a first frame the card keeps the still picture of it, and after a failure the next menu does not try. */
    @Test
    public void aControllerThatTheGpuDoesNotDrawIsAStillPicture() throws Exception {
        projector.console = true;
        MenuController menu = start();
        holdGear(menu);
        GmStage stage = find(windows.current().rootView(), GmStage.class);
        Gm3dGate gate = ReflectionHelpers.getField(stage.view, "gate");
        idle(Gm3dGate.READY_MS);                               // no model in this app, or no first frame of it in time
        draw(stage.view);
        assertThat(gate.still()).isTrue();
        assertThat(stage.model.getVisibility()).isEqualTo(View.INVISIBLE);
        holdGear(menu);
        assertThat(GameMenu.isShowing()).isFalse();
        assertThat(ReflectionHelpers.<Boolean>getField(stage.model, "released")).isTrue();       // nothing of it stays on the GPU

        stage.view.onModelFailed("ps", "no EGL", true);
        holdGear(menu);
        assertThat(GameMenu.isShowing()).isTrue();
        assertThat(find(windows.current().rootView(), GmStage.class)).isNull();
        assertThat(find(windows.current().rootView(), GmView.class)).isNotNull();
    }

    /** CC BY 4.0: the pictures are in the app, so their authors are named, also on a unit that cannot open the game menu. */
    @Test
    public void theAuthorsOfThePicturesAreNamed() throws Exception {
        start("game_menu", GAME, null);
        String works = String.join("\n", LicencesPage.works());
        for (String author : new String[] {"Taohid Animation", "paxillop", "Wille Evensson", "creativecommons.org/licenses/by/4.0"}) {
            assertThat(works).contains(author);
        }
        assertThat(LicencesPage.build(app).rows()).hasSize(LicencesPage.works().length + 1);      // the text above them
    }
}
