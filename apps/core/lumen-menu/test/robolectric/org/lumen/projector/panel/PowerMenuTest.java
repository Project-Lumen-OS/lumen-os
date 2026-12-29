// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.FutureTask;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.control.Projector.Outcome;
import org.lumen.projector.R;
import org.lumen.projector.ui.CheckRow;
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.Page;
import org.lumen.projector.ui.Panel;
import org.lumen.projector.ui.PanelHost;
import org.lumen.projector.ui.Row;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** The power menu and the sleep timer's page with the keys of the remote, on a projector that has every item. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class PowerMenuTest {
    private static final int BACK = KeyEvent.KEYCODE_BACK, LEFT = KeyEvent.KEYCODE_DPAD_LEFT, RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT,
            UP = KeyEvent.KEYCODE_DPAD_UP, DOWN = KeyEvent.KEYCODE_DPAD_DOWN, OK = KeyEvent.KEYCODE_DPAD_CENTER;
    private static final String POWER_OFF = "lumen_m_power_off", TIMER = "lumen_m_sleep_timer", CUSTOM = "lumen_m_timer_custom", SLEEP = "lumen_m_power_sleep";

    /** What the projector did. */
    private final List<String> did = new ArrayList<>();
    private final Timer timer = new Timer();
    private String blocked;
    private boolean covers = true;
    private Application app;
    private PanelHost host;
    private PowerMenu menu;

    private final class Projector implements PowerMenu.Power {
        @Override public String blocked() { return blocked; }
        @Override public boolean covers() { return covers; }
        @Override public void screenOff() { did.add("screen off"); }
        @Override public void sleep() { did.add("sleep" + (host.current() == null ? "" : " over the menu")); }
        @Override public void powerOff() { did.add("power off"); }
        @Override public void restart() { did.add("restart"); }
    }

    private static final class Timer implements SleepTimerPage.Timer {
        int minutes, custom = 45, shown;
        @Override public long leftMs() { return minutes * 60_000L; }
        @Override public int chosen() { return minutes; }
        @Override public void start(int m) { minutes = m; }
        @Override public void stop() { minutes = 0; }
        @Override public int custom() { return custom; }
        @Override public void saveCustom(int m) { custom = m; }
        @Override public int hint() { return R.string.lumen_m_timer_hint_fade; }
        @Override public void show() { shown++; }
    }

    /** The overlay windows, with the notes written down. */
    private final class Host implements PanelHost {
        private final PanelHost real = OverlayPanelHost.get(app);
        @Override public boolean show(Panel p) { return real.show(p); }
        @Override public void dismiss(Panel p) { real.dismiss(p); }
        @Override public void dismissAll() { real.dismissAll(); }
        @Override public Panel current() { return real.current(); }
        @Override public boolean addStatic(View v, WindowManager.LayoutParams lp) { return real.addStatic(v, lp); }
        @Override public void removeStatic(View v) { real.removeStatic(v); }
        @Override public void note(CharSequence text) { did.add("note " + text); }
        @Override public void note(CharSequence title, CharSequence text) { did.add("note " + title + " / " + text); }
        @Override public void toast(int res) { did.add("toast " + app.getString(res)); }
    }

    @Before
    public void setUp() throws Exception {
        NamedResources.use(R.class);
        NamedResources.texts(Map.of("lumen_1_d_min", "%1$d min", "lumen_1_d_h", "%1$d h", "lumen_m_timer_hours_min", "%1$d h %2$d min",
                "lumen_m_timer_left", "%1$s left", "lumen_m_timer_started", "Sleep timer: %1$s", "lumen_m_timer_warn_seconds", "%1$d s"));
        app = RuntimeEnvironment.getApplication();
        // the windows belong to the app of this test
        ReflectionHelpers.setStaticField(OverlayHost.class, "sInstance", null);
        ReflectionHelpers.setStaticField(OverlayPanelHost.class, "sInstance", null);
        String profile = "{\"schema\": 1, \"device\": \"t\", \"model\": \"T\", \"features\": {"
                + "\"lamp.off\": {}, \"settings.sleep_timer\": {}}, \"keys\": {\"gear_short\": \"picture\", \"gear_long\": \"none\"},"
                + " \"game_menu\": {\"enabled\": false}}";
        File assets = File.createTempFile("profile", ".zip", app.getCacheDir());
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(assets))) {
            z.putNextEntry(new ZipEntry("assets/" + MenuController.PROFILE_ASSET));
            z.write(profile.getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        assertThat(app.getAssets().addAssetPath(assets.getPath())).isGreaterThan(0);
        assertThat(MenuController.profile(app).problems()).isEmpty();
        SleepTimerPage.install(timer);
        host = new Host();
        menu = new PowerMenu(app, host, new Projector());
        idle(0);
    }

    @After
    public void close() {
        host.dismissAll();
        idle(2_000);
    }

    private static void idle(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    private void open() {
        assertThat(menu.show()).isTrue();
        idle(1_000);
    }

    private void press(int... keys) {
        for (int k : keys) {
            View window = host.current().rootView().getRootView();
            if (!window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, k))) moveFocus(window, k);
            window.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, k));
            idle(500);
        }
    }

    /** What Android does with an arrow that no view took. */
    private static void moveFocus(View window, int key) {
        int to = key == LEFT ? View.FOCUS_LEFT : key == RIGHT ? View.FOCUS_RIGHT : key == UP ? View.FOCUS_UP : key == DOWN ? View.FOCUS_DOWN : 0;
        View from = window.findFocus(), next = to == 0 || from == null ? null : from.focusSearch(to);
        if (next != null) next.requestFocus(to);
    }

    /** The tile or the row with the focus. */
    private String focus() {
        View f = host.current().rootView().findFocus();
        return f instanceof Row ? ((Row) f).getTitle().toString() : f instanceof RoundTile ? f.getContentDescription().toString() : null;
    }

    private String timerTile() {
        for (int i = 0; i < 5 && !TIMER.equals(focus()); i++) press(RIGHT);
        assertThat(focus()).isEqualTo(TIMER);
        return ((RoundTile) host.current().rootView().findFocus()).value;
    }

    // ------------------------------------------------------------------ the tiles
    @Test
    public void itPowersOffAfterFifteenSecondsOnItsFirstTile() {
        open();
        assertThat(focus()).isEqualTo(POWER_OFF);
        idle(13_000);
        assertThat(did).isEmpty();
        idle(5_000);
        assertThat(did).containsExactly("power off");
    }

    @Test
    public void theFocusThatLeavesPowerOffStopsTheCount() {
        open();
        press(LEFT);
        assertThat(focus()).isEqualTo(SLEEP);
        press(RIGHT);
        idle(18_000);
        assertThat(did).isEmpty();
    }

    @Test
    public void thePowerKeyAgainIsSleepAndNeverPowerOff() {
        open();
        assertThat(menu.sleepNow("again")).isTrue();
        idle(20_000);
        assertThat(did).containsExactly("sleep over the menu");
    }

    /** No menu is there to sleep from: the key's own setting decides. */
    @Test
    public void withoutAnOpenMenuThePowerKeyAgainIsNothing() {
        assertThat(menu.sleepNow("again")).isFalse();
        open();
        press(BACK);
        assertThat(menu.isShowing()).isFalse();
        assertThat(menu.sleepNow("again")).isFalse();
        assertThat(did).isEmpty();
    }

    /** A projector without a curtain closes its menu before it acts. */
    @Test
    public void withoutACurtainTheMenuIsGoneBeforeTheSleep() {
        covers = false;
        open();
        press(LEFT, OK);
        assertThat(did).containsExactly("sleep");
    }

    @Test
    public void turnOffScreenWaitsUntilTheMenuIsGone() {
        open();
        press(LEFT, LEFT);
        host.current().rootView().getRootView().dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, OK));
        host.current().rootView().getRootView().dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, OK));
        assertThat(did).isEmpty();
        idle(1_000);
        assertThat(did).containsExactly("screen off");
        assertThat(host.current()).isNull();
    }

    // ------------------------------------------------------------------ a curtain over the picture
    @Test
    public void nothingShowsUnderACurtain() {
        blocked = "a curtain is up";
        assertThat(menu.show()).isFalse();
        assertThat(menu.showTimer()).isFalse();
        idle(1_000);
        assertThat(host.current()).isNull();
    }

    @Test
    public void nothingActsUnderACurtain() {
        open();
        blocked = "a curtain is up";
        press(OK);
        idle(18_000);
        assertThat(did).isEmpty();
        assertThat(timer.minutes).isEqualTo(0);
    }

    // ------------------------------------------------------------------ the sleep timer
    @Test
    public void aRunningTimerHasTheFocusAndStopsTheCount() {
        timer.minutes = 90;
        open();
        assertThat(focus()).isEqualTo(TIMER);
        assertThat(timerTile()).isEqualTo("1 h 30 min left");
        idle(18_000);
        assertThat(did).isEmpty();
    }

    @Test
    public void aChoiceStartsTheTimerClosesTheCardAndSaysSo() {
        open();
        assertThat(timerTile()).isNull();
        press(OK);
        assertThat(focus()).isEqualTo("lumen_m_panel_off");
        press(DOWN, DOWN, DOWN);
        assertThat(focus()).isEqualTo("1 h");
        press(OK);
        assertThat(timer.minutes).isEqualTo(60);
        assertThat(host.current()).isNull();
        assertThat(did).containsExactly("note Sleep timer: 1 h / lumen_m_timer_ends");
    }

    @Test
    public void offStopsTheTimer() {
        timer.minutes = 15;
        open();
        press(OK, OK);
        assertThat(timer.minutes).isEqualTo(0);
        assertThat(did).containsExactly("note lumen_sleep_timer_off");
    }

    @Test
    public void aTimeOfOnesOwnGoesInStepsOfFiveMinutesAndStays() {
        menu.showTimer();
        idle(1_000);
        press(DOWN, DOWN, DOWN, DOWN, DOWN, DOWN);
        assertThat(focus()).isEqualTo(CUSTOM);
        press(RIGHT, RIGHT, LEFT, OK);
        assertThat(timer.minutes).isEqualTo(50);
        assertThat(timer.custom).isEqualTo(50);
    }

    @Test
    public void aTimeOfOnesOwnStaysBetweenFiveMinutesAndFourHours() {
        timer.custom = 235;
        menu.showTimer();
        idle(1_000);
        press(UP, DOWN, DOWN, DOWN, DOWN, DOWN, DOWN, RIGHT, RIGHT, OK);
        assertThat(timer.minutes).isEqualTo(240);
        timer.custom = 5;
        menu.showTimer();
        idle(1_000);
        press(DOWN, DOWN, DOWN, DOWN, DOWN, DOWN, LEFT, OK);
        assertThat(timer.minutes).isEqualTo(5);
    }

    @Test
    public void backGoesFromTheTimerToItsTileWithoutACount() {
        open();
        timerTile();
        press(OK, BACK);
        assertThat(focus()).isEqualTo(TIMER);
        idle(18_000);
        assertThat(did).isEmpty();
    }

    @Test
    public void thePowerKeyInTheTimerOfTheMenuIsSleepToo() {
        open();
        timerTile();
        press(OK);
        assertThat(menu.sleepNow("again")).isTrue();
        assertThat(did).containsExactly("sleep over the menu");
    }

    /** Asked from outside: the timer and no power menu. */
    @Test
    public void theTimerAloneClosesOnBack() {
        menu.showTimer();
        idle(1_000);
        assertThat(menu.isShowing()).isFalse();
        press(BACK);
        assertThat(host.current()).isNull();
    }

    // ------------------------------------------------------------------ the same page in the menu
    private static final class Device implements ProjectorFeatures {
        @Override public Set<FeatureId> implemented() { return EnumSet.of(FeatureId.LAMP_OFF); }
        @Override public boolean ready() { return true; }
        @Override public void read(Consumer<MenuState> cb) { cb.accept(MenuState.builder().build()); }
        @Override public void set(FeatureId f, String value, Consumer<Result> cb) { throw new AssertionError("nothing is changed"); }
        @Override public void run(FeatureId action, Consumer<Result> cb) { throw new AssertionError("no action is pressed"); }
        @Override public boolean open(FeatureId screen, Runnable onClosed) { throw new AssertionError("no screen is opened"); }
    }

    /** Every projector's menu has this page for its Sleep timer row, whatever pages its family adds. */
    @Test
    public void inTheMenuThePageStaysAndMarksTheChoice() {
        MenuController quick = new MenuController(app, AppStore.of(app, new Device(), new OneThread()), null, host);
        SleepTimerPage page = (SleepTimerPage) quick.pages.devicePage(FeatureId.SETTINGS_SLEEP_TIMER);
        CheckRow off = (CheckRow) page.rows().get(1), half = (CheckRow) page.rows().get(3);
        assertThat(off.isChecked()).isTrue();
        half.onKeyDown(OK, new KeyEvent(KeyEvent.ACTION_DOWN, OK));
        half.onKeyUp(OK, new KeyEvent(KeyEvent.ACTION_UP, OK));
        assertThat(timer.minutes).isEqualTo(30);
        assertThat(half.isChecked()).isTrue();
        assertThat(off.isChecked()).isFalse();
        assertThat(did).isEmpty();
    }

    /** The device has no part in the row: it throws when a screen of its own is asked for. */
    @Test
    public void theRowOfAllSettingsOpensThePageInsideTheMenu() {
        MenuController quick = new MenuController(app, AppStore.of(app, new Device(), new OneThread()), null, host);
        quick.show(MenuRequest.place(MenuRequest.SHOW_PANEL, "general"));
        idle(1_000);
        MenuView panel = (MenuView) host.current();
        Page general = panel.currentPage();
        press(RIGHT);                                            // from the categories to the rows
        for (int i = 0; i < 20 && !TIMER.equals(focus()); i++) press(DOWN);
        assertThat(focus()).isEqualTo(TIMER);
        press(OK);
        assertThat(panel.isShowing()).isTrue();
        assertThat(panel.currentPage()).isInstanceOf(SleepTimerPage.class);
        press(BACK);
        assertThat(panel.currentPage()).isSameInstanceAs(general);
        assertThat(focus()).isEqualTo(TIMER);
    }

    /** The page of the timer in the menu, with the focus on the time of one's own. */
    private MenuView customInTheMenu() {
        MenuController quick = new MenuController(app, AppStore.of(app, new Device(), new OneThread()), null, host);
        quick.show(MenuRequest.place(MenuRequest.SHOW_PANEL, "general"));
        idle(1_000);
        press(RIGHT);
        for (int i = 0; i < 20 && !TIMER.equals(focus()); i++) press(DOWN);
        press(OK);
        toCustom();
        return (MenuView) host.current();
    }

    private void toCustom() {
        for (int i = 0; i < 10 && !CUSTOM.equals(focus()); i++) press(DOWN);
        assertThat(focus()).isEqualTo(CUSTOM);
    }

    private ChoiceRow custom() { return (ChoiceRow) host.current().rootView().findFocus(); }

    /** The menu used to keep the arrows for itself: RIGHT did nothing and LEFT left the page. */
    @Test
    public void inTheMenuTheArrowsChangeTheTimeOfOnesOwn() {
        MenuView panel = customInTheMenu();
        press(RIGHT, RIGHT, LEFT);
        assertThat(panel.currentPage()).isInstanceOf(SleepTimerPage.class);
        assertThat(focus()).isEqualTo(CUSTOM);
        assertThat(custom().getSelectedText().toString()).isEqualTo("50 min");
        custom().step(1, 7);                                     // held: longer steps
        assertThat(custom().getSelectedText().toString()).isEqualTo("1 h 5 min");
        assertThat(timer.minutes).isEqualTo(0);
        press(OK);
        assertThat(timer.minutes).isEqualTo(65);
        assertThat(timer.custom).isEqualTo(65);
        assertThat(panel.currentPage()).isInstanceOf(SleepTimerPage.class);
    }

    /** With the arrows after OK the first OK takes the row and starts nothing, the next one starts what it shows. */
    @Test
    public void afterOkTheTimeOfOnesOwnIsTakenFirstAndStartsWithTheNextOk() {
        assertThat(MenuLookPrefs.set(app, FeatureId.SETTINGS_MENU_ARROWS, "after_ok")).isTrue();
        MenuView panel = customInTheMenu();
        press(RIGHT);
        assertThat(custom().getSelectedText().toString()).isEqualTo("45 min");
        press(LEFT);
        assertThat(panel.currentPage()).isNotInstanceOf(SleepTimerPage.class);
        press(OK);
        toCustom();
        press(OK, RIGHT);
        assertThat(custom().isActivated()).isTrue();
        assertThat(custom().getSelectedText().toString()).isEqualTo("50 min");
        press(BACK);                                             // let go without a start
        assertThat(custom().isActivated()).isFalse();
        assertThat(timer.minutes).isEqualTo(0);
        press(OK, RIGHT, OK);
        assertThat(custom().isActivated()).isFalse();
        assertThat(timer.minutes).isEqualTo(55);
        assertThat(timer.custom).isEqualTo(55);
        assertThat(panel.currentPage()).isInstanceOf(SleepTimerPage.class);
    }

    /** Network control and add-ons ask for the screen: the timer alone. */
    @Test
    public void aRequestFromOutsideShowsTheTimerAlone() throws Exception {
        MenuRemote remote = new MenuRemote(app, AppStore.of(app, new Device(), new OneThread()), f -> false);
        FutureTask<Outcome> asked = new FutureTask<>(() -> remote.open(FeatureId.SETTINGS_SLEEP_TIMER.id));
        new Thread(asked).start();
        for (int i = 0; i < 6_000 && !asked.isDone(); i++) {
            Thread.sleep(10);
            idle(10);
        }
        assertThat(asked.get().kind).isEqualTo(Outcome.Kind.DONE);
        assertThat(timer.shown).isEqualTo(1);
    }

    // ------------------------------------------------------------------ the notices
    @Test
    public void okOnAStockNoticeStopsTheTimerAndBackDoesNot() {
        SleepTimerNotice.fiveMinutes(app, host, () -> did.add("stop"));
        idle(500);
        press(BACK);
        assertThat(did).isEmpty();
        SleepTimerNotice.fiveMinutes(app, host, () -> did.add("stop"));
        idle(500);
        press(OK);
        assertThat(did).containsExactly("stop");
    }

    @Test
    public void theFiveMinuteNoticeGoesAfterTenSeconds() {
        SleepTimerNotice.fiveMinutes(app, host, () -> did.add("stop"));
        idle(9_500);
        assertThat(host.current()).isNotNull();
        idle(1_500);
        assertThat(host.current()).isNull();
        assertThat(did).isEmpty();
    }

    @Test
    public void theCountdownReadsWholeSecondsRoundedUp() {
        assertThat(SleepTimerNotice.secondsLeft(10_000, 0)).isEqualTo(10);
        assertThat(SleepTimerNotice.secondsLeft(10_000, 999)).isEqualTo(10);
        assertThat(SleepTimerNotice.secondsLeft(10_000, 1_000)).isEqualTo(9);
        assertThat(SleepTimerNotice.secondsLeft(10_000, 10_500)).isEqualTo(0);
    }

    /** The note names the press that opens the menu; with the stock setting that press is no hold. */
    @Test
    public void theNoteNamesTheHoldOnlyWhereTheHoldOpensTheMenu() {
        SleepTimerNotice.oneMinute(app, host);
        assertThat(PowerKeyPrefs.set(app, "sleep")).isTrue();
        SleepTimerNotice.oneMinute(app, host);
        assertThat(did).containsExactly("note lumen_m_timer_warn", "note lumen_m_timer_warn / lumen_m_timer_warn_hold").inOrder();
    }
}
