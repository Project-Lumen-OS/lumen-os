// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ui;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.WindowManagerGlobal;
import android.widget.FrameLayout;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.menu.KeyTools;
import org.lumen.remote.keys.KeyHook;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/**
 * Which window has the keys of the remote, with the real hosts of the menu (OverlayHost over overlay windows, ActivityPanelHost with
 * PanelActivity) and the real tool screens (ToolWindow, ToolActivity). Two reports began this: with the quick menu open and manual focus in
 * front LEFT moved the menu and not the lens, and the gear on the corners of the keystone opened the quick menu.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = NoVirtualDevices.class)
public final class WindowHostsTest {
    private static final int LEFT = KeyEvent.KEYCODE_DPAD_LEFT, RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT, UP = KeyEvent.KEYCODE_DPAD_UP, DOWN = KeyEvent.KEYCODE_DPAD_DOWN,
            OK = KeyEvent.KEYCODE_DPAD_CENTER, BACK = KeyEvent.KEYCODE_BACK;

    private Application app;
    private OverlayHost host;
    /** What the gear does without a tool: it opens or closes the quick menu. */
    private int toggles;

    @Before
    public void setUp() {
        app = RuntimeEnvironment.getApplication();
        NewProcess.start();
        host = OverlayHost.get(app);
    }

    @After
    public void close() {
        host.onScreenOff();
        later(5_000);
        KeyTools.Tool left = KeyTools.front();
        while (KeyTools.front() != null) KeyTools.gone(KeyTools.front());        // the next test begins without it in any case
        assertThat(left).isNull();
    }

    // ------------------------------------------------------------------ the focus of the windows
    /**
     * Robolectric adds windows and gives none of them the focus. Android's window manager gives it to the topmost window that is seen and
     * takes keys, and every overlay stands above every activity.
     */
    private View focused;

    private void settle() {
        shadowOf(Looper.getMainLooper()).idle();
        View top = null;
        boolean overlay = false;
        for (View v : WindowManagerGlobal.getInstance().getWindowViews()) {
            WindowManager.LayoutParams p = v.getViewRootImpl().mWindowAttributes;            // as the window manager got it last
            if (v.getVisibility() != View.VISIBLE || (p.flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0) continue;
            boolean over = p.type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
            if (over || !overlay) top = v;
            overlay |= over;
        }
        if (top == focused) return;
        View before = focused;
        focused = top;
        if (before != null && before.isAttachedToWindow()) before.getViewRootImpl().windowFocusChanged(false);
        if (top != null) top.getViewRootImpl().windowFocusChanged(true);
        settle();
    }

    private void later(long ms) {
        settle();
        for (long t = 0; t < ms; t += 100) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
            settle();
        }
    }

    /** A key of the remote: down and up, each to the window that has the focus then. */
    private void press(int... keys) {
        settle();
        for (int key : keys) {
            for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
                if (focused != null) focused.dispatchKeyEvent(new KeyEvent(0, 0, action, key, 0));
                settle();
            }
        }
    }

    private boolean hasKeys(Panel p) { settle(); return p.root != null && focused == p.root.getRootView(); }

    /** The gear as KeyReceiver takes it. */
    private void gear() {
        settle();
        if (!KeyTools.menuKey(false)) toggles++;
        settle();
    }

    private void gearHeld() { KeyTools.menuKey(true); settle(); }

    // ------------------------------------------------------------------ what is on screen
    /** A panel of the menu. Its page is a field, so the same place is the same object. */
    private static class TestPanel extends Panel {
        final List<String> keys = new ArrayList<>();
        int created, dismissed;
        String page = "keystone";

        @Override protected View onCreateView(Context c) {
            created++;
            View row = new View(c);
            row.setFocusable(true);
            row.setFocusableInTouchMode(true);
            return row;
        }
        @Override protected WindowManager.LayoutParams onCreateLayoutParams(Context c) { return OverlayHost.params(600, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END); }
        @Override protected boolean onKeyEvent(KeyEvent e) { keys.add(said(e)); return true; }
        @Override protected void onShown(View root) { root.requestFocus(); }
        @Override protected void animateOut(View root, Runnable end) { end.run(); }
        @Override protected void onDismissed() { dismissed++; }
    }

    private static String said(KeyEvent e) { return (e.getAction() == KeyEvent.ACTION_DOWN ? "DOWN " : "UP ") + e.getKeyCode(); }

    /** The corners of the keystone: a panel that is a tool. MENU switches its view, the held gear its steps. */
    private static final class CornerPanel extends TestPanel {
        int view, held;

        @Override protected boolean takesMenuKey() { return true; }
        @Override protected void onMenuHeld() { held++; }
        @Override protected boolean onKeyEvent(KeyEvent e) {
            if (e.getKeyCode() == KeyEvent.KEYCODE_MENU && e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) view = (view + 1) % 3;
            return super.onKeyEvent(e);
        }
    }

    /** Manual focus as a screen of its own, as the MT9681 family has it. */
    public static class FocusScreen extends ToolActivity {
        final List<String> keys = new ArrayList<>();
        final List<Boolean> menuKeys = new ArrayList<>();

        @Override public boolean dispatchKeyEvent(KeyEvent e) { keys.add(said(e)); return true; }
        @Override public void onMenuKey(boolean held) { menuKeys.add(held); }
    }

    /** The editor of the subtitle mask: the stock shows it without its menu. */
    public static final class MaskScreen extends FocusScreen {
        @Override public void onMenuKey(boolean held) { finish(); }
        @Override public boolean hidesMenu() { return true; }
    }

    /** The app in front, a player: it must not be paused by what the projector shows over it. */
    public static final class Player extends Activity {
        final List<String> keys = new ArrayList<>();
        int paused;

        @Override public boolean dispatchKeyEvent(KeyEvent e) { keys.add(said(e)); return true; }
        @Override protected void onPause() { super.onPause(); paused++; }
    }

    /** Manual focus as a window over the app in front, as the overlay hosts have it. */
    private static final class FocusWindow extends ToolWindow {
        final List<String> keys = new ArrayList<>();
        final List<Boolean> menuKeys = new ArrayList<>(), focus = new ArrayList<>();
        int opened, closed;
        /** The projector says no once the window is there. */
        boolean refused;

        @Override protected View onCreateView(Context c) { return new FrameLayout(c); }
        @Override protected boolean onOpened() { opened++; return !refused; }
        @Override protected void onClosed() { closed++; }
        @Override protected boolean onKey(KeyEvent e) {
            keys.add(said(e));
            int k = e.getKeyCode();
            if (k != LEFT && k != RIGHT && k != OK && e.getAction() == KeyEvent.ACTION_DOWN) close();
            return true;
        }
        @Override protected void onFocus(boolean has) { focus.add(has); }
        @Override public void onMenuKey(boolean held) { menuKeys.add(held); close(); }
        boolean hasFocus() { return !focus.isEmpty() && focus.get(focus.size() - 1); }
    }

    private <T extends Activity> ActivityController<T> front(Class<T> screen) {
        ActivityController<T> c = Robolectric.buildActivity(screen).create().start().resume().visible();
        settle();
        return c;
    }

    private void gone(ActivityController<?> screen) {
        screen.pause().stop().destroy();
        settle();
    }

    private TestPanel show(TestPanel p) {
        assertThat(host.show(p)).isTrue();
        later(100);
        return p;
    }

    // ------------------------------------------------------------------ overlay windows: a tool screen in front of the menu
    @Test
    public void manualFocusHasTheKeysAndTheMenuWaitsUnderIt() {
        TestPanel menu = show(new TestPanel());
        assertThat(hasKeys(menu)).isTrue();
        press(DOWN);
        assertThat(menu.keys).hasSize(2);
        menu.page = "focus";
        menu.keys.clear();

        ActivityController<FocusScreen> screen = front(FocusScreen.class);
        FocusScreen tool = screen.get();
        assertThat(hasKeys(menu)).isFalse();
        assertThat(menu.root.getVisibility()).isEqualTo(View.INVISIBLE);
        press(LEFT, OK, BACK);
        assertThat(tool.keys).hasSize(6);
        assertThat(menu.keys).isEmpty();
        later(120_000);                                        // neither the lost focus nor the time closes the menu
        assertThat(menu.isShowing()).isTrue();
        assertThat(menu.dismissed).isEqualTo(0);
        assertThat(host.panelOnScreen()).isFalse();
        gear();
        gearHeld();
        assertThat(toggles).isEqualTo(0);
        assertThat(tool.menuKeys).containsExactly(false, true).inOrder();

        gone(screen);
        assertThat(hasKeys(menu)).isTrue();
        assertThat(menu.root.getVisibility()).isEqualTo(View.VISIBLE);
        press(LEFT);
        later(OverlayHost.BACK_FOCUS_MS + 100);
        assertThat(menu.isShowing()).isTrue();
        assertThat(menu.keys).hasSize(2);
        assertThat(menu.created).isEqualTo(1);                 // the same panel on the same page
        assertThat(menu.page).isEqualTo("focus");
    }

    @Test
    public void theTimeOfTheMenuBeginsAnewWhenItIsBack() {
        TestPanel menu = show(new TestPanel());
        ActivityController<FocusScreen> tool = front(FocusScreen.class);
        later(5_000);
        gone(tool);
        later(Panel.DEFAULT_AUTO_HIDE_MS - 1_000);
        assertThat(menu.isShowing()).isTrue();
        later(1_200);
        assertThat(menu.isShowing()).isFalse();
    }

    @Test
    public void aMenuThatDoesNotGetTheKeysBackCloses() {
        TestPanel menu = show(new TestPanel());
        ActivityController<FocusScreen> tool = front(FocusScreen.class);
        View card = new FrameLayout(app);
        host.addStatic(card, OverlayHost.fullscreenParams());
        later(1_000);
        assertThat(menu.isShowing()).isTrue();
        gone(tool);
        later(OverlayHost.BACK_FOCUS_MS + 100);
        assertThat(menu.isShowing()).isFalse();
        host.removeStatic(card);
    }

    @Test
    public void aMenuOpenedOverTheToolKeepsTheGear() {
        ActivityController<FocusScreen> tool = front(FocusScreen.class);
        TestPanel over = show(new TestPanel());
        gear();
        assertThat(hasKeys(over)).isTrue();
        assertThat(toggles).isEqualTo(1);
        assertThat(tool.get().menuKeys).isEmpty();
        host.dismissAll(false);
        gone(tool);
    }

    @Test
    public void theGearIsTheMenuKeyOfTheCornerPanel() {
        CornerPanel corner = (CornerPanel) show(new CornerPanel());
        gear();
        assertThat(corner.keys).containsExactly("DOWN 82", "UP 82").inOrder();
        assertThat(corner.view).isEqualTo(1);
        gear();
        gear();
        assertThat(corner.view).isEqualTo(0);
        corner.keys.clear();
        gearHeld();
        gearHeld();
        assertThat(corner.held).isEqualTo(2);
        assertThat(corner.keys).isEmpty();
        assertThat(host.current()).isSameInstanceAs(corner);
        assertThat(toggles).isEqualTo(0);
        host.dismissAll(false);
        gear();
        assertThat(toggles).isEqualTo(1);
        TestPanel plain = show(new TestPanel());
        gear();
        assertThat(toggles).isEqualTo(2);
        assertThat(plain.keys).isEmpty();
    }

    /** The sheet of the signal lies over all windows, so it can only know from the panels themselves that the keys are theirs (CardKeysTest: what it does then). */
    @Test
    public void aPanelAndAToolSayThatTheKeysAreTheirs() {
        for (String of : new String[] {"FRONT", "FOCUSED"}) ReflectionHelpers.<Collection<?>>getStaticField(KeyHook.class, of).clear();
        TestPanel menu = show(new TestPanel());
        assertThat(KeyHook.appHasKeys()).isTrue();
        host.dismissAll(true);
        later(1_000);
        assertThat(menu.dismissed).isEqualTo(1);
        assertThat(KeyHook.appHasKeys()).isFalse();
        FocusWindow tool = new FocusWindow();
        assertThat(tool.show(app)).isTrue();
        assertThat(KeyHook.appHasKeys()).isTrue();
        settle();
        press(BACK);
        later(1_000);
        assertThat(tool.isOpen()).isFalse();
        assertThat(KeyHook.appHasKeys()).isFalse();
    }

    // ------------------------------------------------------------------ overlay windows: the tool as a window
    /** As a screen it paused the player, which began its film anew when manual focus was closed. */
    @Test
    public void aToolWindowNeverPausesThePlayer() {
        ActivityController<Player> film = front(Player.class);
        Player player = film.get();
        FocusWindow tool = new FocusWindow();
        assertThat(tool.show(app)).isTrue();
        settle();
        View window = tool.rootView();
        assertThat(focused).isSameInstanceAs(window);
        assertThat(KeyTools.front()).isSameInstanceAs(tool);
        assertThat(host.tool()).isSameInstanceAs(tool);
        assertThat(player.hasWindowFocus()).isFalse();
        int windows = WindowManagerGlobal.getInstance().getWindowViews().size();
        assertThat(tool.show(app)).isTrue();                   // it is open: nothing is added
        assertThat(tool.opened).isEqualTo(1);
        assertThat(WindowManagerGlobal.getInstance().getWindowViews()).hasSize(windows);
        press(LEFT, OK);
        assertThat(tool.keys).hasSize(4);
        assertThat(player.keys).isEmpty();
        gear();
        later(100);
        assertThat(toggles).isEqualTo(0);
        assertThat(tool.menuKeys).containsExactly(false);
        assertThat(tool.isOpen()).isFalse();
        assertThat(tool.closed).isEqualTo(1);
        assertThat(window.isAttachedToWindow()).isFalse();
        assertThat(host.tool()).isNull();
        assertThat(player.hasWindowFocus()).isTrue();
        assertThat(player.paused).isEqualTo(0);
        assertThat(shadowOf(app).getNextStartedActivity()).isNull();
        gone(film);
    }

    @Test
    public void theMenuWaitsUnderAToolWindowAndIsBackOnItsPage() {
        TestPanel menu = show(new TestPanel());
        menu.page = "focus";
        FocusWindow tool = new FocusWindow();
        tool.show(app);
        settle();
        assertThat(focused).isSameInstanceAs(tool.rootView());
        assertThat(menu.root.getVisibility()).isEqualTo(View.INVISIBLE);
        press(LEFT);
        later(120_000);
        assertThat(tool.keys).hasSize(2);
        assertThat(menu.keys).isEmpty();
        assertThat(tool.isOpen()).isTrue();
        assertThat(menu.isShowing()).isTrue();
        assertThat(host.panelOnScreen()).isFalse();
        tool.keys.clear();
        press(BACK);
        later(100);
        assertThat(tool.keys).containsExactly("DOWN 4");       // the UP finds it closed
        assertThat(tool.isOpen()).isFalse();
        assertThat(hasKeys(menu)).isTrue();
        later(OverlayHost.BACK_FOCUS_MS + 100);
        assertThat(menu.isShowing()).isTrue();
        assertThat(menu.created).isEqualTo(1);
        assertThat(menu.page).isEqualTo("focus");
    }

    @Test
    public void aPanelOverAToolWindowGivesTheKeysBack() {
        FocusWindow tool = new FocusWindow();
        tool.show(app);
        settle();
        TestPanel over = show(new TestPanel());
        assertThat(hasKeys(over)).isTrue();
        assertThat(tool.isOpen()).isTrue();
        assertThat(tool.hasFocus()).isFalse();
        host.dismissAll(false);
        later(400);
        assertThat(focused).isSameInstanceAs(tool.rootView());
        assertThat(tool.hasFocus()).isTrue();
        tool.close();
        later(100);
    }

    /** HOME, the recent apps, the assistant and the standby close it, as they paused the screen it was before. */
    @Test
    public void homeAndTheStandbyCloseAToolWindow() {
        FocusWindow home = new FocusWindow();
        home.show(app);
        host.onCloseSystemDialogs("homekey");
        later(100);
        assertThat(home.isOpen()).isFalse();
        assertThat(home.closed).isEqualTo(1);
        FocusWindow sleep = new FocusWindow();
        sleep.show(app);
        host.onScreenOff();
        later(100);
        assertThat(sleep.isOpen()).isFalse();
        assertThat(KeyTools.front()).isNull();
    }

    @Test
    public void aRefusedToolWindowLeavesNothingAndASecondOneClosesTheFirst() {
        FocusWindow refused = new FocusWindow();
        refused.refused = true;
        assertThat(refused.show(app)).isFalse();
        later(100);
        assertThat(refused.isOpen()).isFalse();
        assertThat(refused.closed).isEqualTo(1);
        assertThat(host.tool()).isNull();
        assertThat(KeyTools.front()).isNull();
        FocusWindow first = new FocusWindow(), second = new FocusWindow();
        first.show(app);
        second.show(app);
        later(100);
        assertThat(first.isOpen()).isFalse();
        assertThat(host.tool()).isSameInstanceAs(second);
        assertThat(KeyTools.front()).isSameInstanceAs(second);
        second.close();
        later(100);
    }

    // ------------------------------------------------------------------ the menu as an activity (MT9681)
    private ActivityController<PanelActivity> menuScreen() { return front(PanelActivity.class); }

    @Test
    public void overActivitiesTheMenuWaitsUnderTheToolToo() {
        ActivityPanelHost panels = ActivityPanelHost.install(app, (c, t) -> { });
        TestPanel menu = new TestPanel();
        panels.show(menu);
        ActivityController<PanelActivity> window = menuScreen();
        assertThat(hasKeys(menu)).isTrue();
        menu.page = "focus";
        window.pause();
        ActivityController<FocusScreen> screen = front(FocusScreen.class);
        press(LEFT);
        later(120_000);
        assertThat(screen.get().keys).hasSize(2);
        assertThat(menu.keys).isEmpty();
        assertThat(menu.isShowing()).isTrue();
        assertThat(menu.root.getAlpha()).isEqualTo(1f);        // the stock leaves its menu under the focus bar
        gear();
        assertThat(toggles).isEqualTo(0);
        assertThat(screen.get().menuKeys).containsExactly(false);
        gone(screen);
        window.resume();
        press(LEFT);
        later(ActivityPanelHost.BACK_FOCUS_MS + 100);
        assertThat(hasKeys(menu)).isTrue();
        assertThat(menu.created).isEqualTo(1);
        assertThat(menu.keys).hasSize(2);

        window.pause();
        ActivityController<MaskScreen> mask = front(MaskScreen.class);
        press(UP);
        later(120_000);
        assertThat(mask.get().keys).hasSize(2);
        assertThat(menu.isShowing()).isTrue();
        assertThat(menu.root.getAlpha()).isEqualTo(0f);        // not seen, and still there, so its row keeps the focus
        assertThat(menu.root.getVisibility()).isEqualTo(View.VISIBLE);
        gear();
        assertThat(toggles).isEqualTo(0);
        assertThat(mask.get().isFinishing()).isTrue();
        gone(mask);
        window.resume();
        later(ActivityPanelHost.BACK_FOCUS_MS + 100);
        assertThat(menu.root.getAlpha()).isEqualTo(1f);
        assertThat(menu.isShowing()).isTrue();
        assertThat(menu.page).isEqualTo("focus");
        panels.dismissAll();
        later(100);
        gone(window);
    }

    /**
     * A panel that waits for its activity and never gets a window closes for its owner too. The quick menu once was closed while it waited, kept
     * that window as its own, and its tiles did nothing until a restart.
     */
    @Test
    public void aPanelThatNeverGotItsWindowClosesForItsOwner() {
        ActivityPanelHost panels = ActivityPanelHost.install(app, (c, t) -> { });
        TestPanel closed = new TestPanel();
        assertThat(panels.show(closed)).isTrue();
        assertThat(closed.isShowing()).isTrue();
        panels.dismiss(closed);
        assertThat(closed.isShowing()).isFalse();
        assertThat(closed.dismissed).isEqualTo(1);
        later(ActivityPanelHost.ATTACH_TIMEOUT_MS + 100);
        assertThat(closed.dismissed).isEqualTo(1);

        TestPanel late = new TestPanel();
        panels.show(late);
        later(ActivityPanelHost.ATTACH_TIMEOUT_MS + 100);
        assertThat(late.isShowing()).isFalse();
        assertThat(late.dismissed).isEqualTo(1);
        assertThat(late.created).isEqualTo(0);

        TestPanel first = new TestPanel(), second = new TestPanel();
        panels.show(first);
        panels.show(second);
        assertThat(first.dismissed).isEqualTo(1);
        assertThat(panels.current()).isSameInstanceAs(second);
        panels.dismissAll();
        assertThat(second.dismissed).isEqualTo(1);
        assertThat(panels.current()).isNull();
    }

    // ------------------------------------------------------------------ the sounds of the keys
    /** Two rows. DOWN moves the focus in our code, UP is left to Android. */
    private static final class SoundPanel extends TestPanel {
        final List<String> sounds = new ArrayList<>();
        private View a, b;

        private final class Line extends View {
            private final String name;

            Line(Context c, String name) {
                super(c);
                this.name = name;
                setFocusable(true);
                setFocusableInTouchMode(true);
                setOnClickListener(v -> { });                  // OK on it clicks by itself
            }

            @Override public void playSoundEffect(int sound) { if (isSoundEffectsEnabled()) sounds.add(sound + " " + name); }
        }

        @Override protected View onCreateView(Context c) {
            FrameLayout f = new FrameLayout(c);
            f.addView(a = new Line(c, "a"), new FrameLayout.LayoutParams(100, 50));
            f.addView(b = new Line(c, "b"), new FrameLayout.LayoutParams(100, 50));
            return f;
        }

        @Override protected boolean onKeyEvent(KeyEvent e) {
            if (e.getKeyCode() == DOWN) {
                if (e.getAction() == KeyEvent.ACTION_DOWN) b.requestFocus();
                return true;
            }
            return e.getKeyCode() == RIGHT;                    // a step of a slider: the focus stays
        }
    }

    @Test
    public void aKeyIsHeardOnce() {
        SoundPanel p = (SoundPanel) show(new SoundPanel());
        assertThat(p.a.requestFocus()).isTrue();
        press(DOWN);
        assertThat(p.sounds).containsExactly(SoundEffectConstants.NAVIGATION_DOWN + " b");
        p.sounds.clear();
        press(RIGHT);
        assertThat(p.sounds).isEmpty();
        press(OK);
        assertThat(p.sounds).containsExactly(SoundEffectConstants.CLICK + " b");
        assertThat(p.b.isSoundEffectsEnabled()).isTrue();
        p.sounds.clear();
        focused.dispatchKeyEvent(new KeyEvent(0, 0, KeyEvent.ACTION_UP, OK, 0));       // the press began in another window
        assertThat(p.sounds).isEmpty();
    }
}
