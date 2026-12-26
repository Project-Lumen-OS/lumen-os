// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.app.ActivityManager;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ResolveInfo;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.WindowManagerGlobal;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.ui.KeyFocus;
import org.lumen.remote.keys.KeyHook;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/**
 * Who gets the keys of the remote while a card of the developer rows is on screen: a panel of Lumen before the card, the app in front
 * before the small card, and the full sheet only while nothing of Lumen is over it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = NoVirtualDevices.class)
public final class CardKeysTest {
    private static final int OK = KeyEvent.KEYCODE_DPAD_CENTER, BACK = KeyEvent.KEYCODE_BACK, LEFT = KeyEvent.KEYCODE_DPAD_LEFT;
    private final Application app = RuntimeEnvironment.getApplication();
    private final List<String> did = new ArrayList<>();
    private final Object menu = new Object();
    private OverlayWindow window;
    private PanelMode mode = PanelMode.HIDDEN;

    /** The card on screen, as the signal panel is one. */
    private final CardHold.Card card = new CardHold.Card() {
        @Override public PanelMode mode() { return mode; }
        @Override public void expand() { did.add("expand"); }
        @Override public void collapse() { did.add("collapse"); }
        @Override public void sheetOk() { did.add("ok"); }
        @Override public boolean hasKeys() { return window.hasKeys(); }
        @Override public void dismiss() { did.add("dismiss"); }
        @Override public void close() { did.add("close"); }
    };

    @Before
    public void setUp() {
        window = new OverlayWindow(app, "card", 200, new OverlayWindow.Keys() {
            @Override public void back() { did.add("sheet back"); }
            @Override public void ok() { did.add("sheet ok"); }
            @Override public void collapse() { did.add("sheet collapse"); }
        });
        front("org.lumen.play", "org.lumen.play.Player");
    }

    @After
    public void close() {
        KeyFocus.front(menu, false);
        window.hide();
        CardHold.shown(app, card, PanelMode.HIDDEN);
        later(5_000);
    }

    private void show(PanelMode m) {
        mode = m;
        window.show(m, () -> new View(app), () -> { });
        CardHold.shown(app, card, m);
        later(1_000);
    }

    private static void later(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    /** The home screen is Lumen Home; {@code pkg}/{@code cls} is what the user looks at. */
    @SuppressWarnings("deprecation")
    private void front(String pkg, String cls) {
        ResolveInfo home = new ResolveInfo();
        home.activityInfo = new ActivityInfo();
        home.activityInfo.packageName = "org.lumen.home";
        home.activityInfo.name = "org.lumen.home.HomeActivity";
        home.match = 0x108000;
        shadowOf(app.getPackageManager()).addResolveInfoForIntent(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), home);
        ActivityManager.RunningTaskInfo t = new ActivityManager.RunningTaskInfo();
        t.topActivity = new ComponentName(pkg, cls);
        shadowOf(app.getSystemService(ActivityManager.class)).setTasks(List.of(t));
    }

    private View root() {
        List<View> all = WindowManagerGlobal.getInstance().getWindowViews();
        return all.get(all.size() - 1);
    }

    /** Whether Android gives the window of the card the keys. */
    private boolean takesKeys() { return (((WindowManager.LayoutParams) root().getLayoutParams()).flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) == 0; }

    private static KeyEvent key(int action, int code, long down) { return new KeyEvent(down, SystemClock.uptimeMillis(), action, code, 0); }

    /** A press as the filter in front of every app sees it: what of it the app never gets. */
    private String press(int code, long held) {
        long at = SystemClock.uptimeMillis();
        boolean down = filter(key(KeyEvent.ACTION_DOWN, code, at));
        later(held);
        boolean up = filter(key(KeyEvent.ACTION_UP, code, at));
        later(50);
        return (down ? "taken" : "passed") + " " + (up ? "taken" : "passed");
    }

    private static boolean filter(KeyEvent e) { return ReflectionHelpers.callStaticMethod(KeyHook.class, "take", ClassParameter.from(KeyEvent.class, e)); }

    @Test
    public void theSmallCardNeverTakesTheFocus() {
        for (PanelMode m : new PanelMode[] {PanelMode.POPUP, PanelMode.COMPACT}) {
            show(m);
            assertWithMessage(m.name()).that(takesKeys()).isFalse();
        }
    }

    @Test
    public void theSheetGivesTheKeysToAPanelOfLumenAndTakesThemBack() {
        show(PanelMode.DETAIL);
        assertThat(takesKeys()).isTrue();
        KeyFocus.front(menu, true);                               // the quick menu opens over it
        assertThat(takesKeys()).isFalse();
        assertThat(window.hasKeys()).isFalse();
        KeyFocus.front(menu, false);
        assertThat(takesKeys()).isTrue();
    }

    @Test
    public void aSheetThatOpensUnderAPanelWaits() {
        KeyFocus.front(menu, true);
        show(PanelMode.DETAIL);
        assertThat(takesKeys()).isFalse();
        KeyFocus.front(menu, false);
        assertThat(takesKeys()).isTrue();
    }

    @Test
    public void theKeysOfTheSheet() {
        show(PanelMode.DETAIL);
        View sheet = root();
        long now = SystemClock.uptimeMillis();
        sheet.dispatchKeyEvent(key(KeyEvent.ACTION_UP, OK, now));  // the end of the press that opened it
        assertThat(did).isEmpty();
        assertThat(sheet.dispatchKeyEvent(key(KeyEvent.ACTION_DOWN, OK, now))).isTrue();
        assertThat(sheet.dispatchKeyEvent(key(KeyEvent.ACTION_UP, OK, now))).isTrue();
        assertThat(did).containsExactly("sheet ok");
        assertThat(sheet.dispatchKeyEvent(key(KeyEvent.ACTION_DOWN, LEFT, now))).isTrue();      // never to the film behind it
        sheet.dispatchKeyEvent(key(KeyEvent.ACTION_DOWN, BACK, now));
        sheet.dispatchKeyEvent(key(KeyEvent.ACTION_UP, BACK, now));
        assertThat(did).containsExactly("sheet ok", "sheet back").inOrder();
    }

    @Test
    public void overAFilmAShortPressIsTheFilmsAndAHeldOneTheCards() {
        show(PanelMode.COMPACT);
        assertThat(press(BACK, 50)).isEqualTo("passed passed");
        assertThat(press(OK, 50)).isEqualTo("passed passed");
        assertThat(did).isEmpty();
        press(OK, 1_500);
        assertThat(did).containsExactly("expand");
        press(BACK, 1_500);
        assertThat(did).containsExactly("expand", "dismiss").inOrder();
    }

    @Test
    public void overHomeAnyBackClosesTheCard() {
        front("org.lumen.home", "org.lumen.home.HomeActivity");
        show(PanelMode.COMPACT);
        assertThat(press(BACK, 50)).isEqualTo("taken taken");
        assertThat(did).containsExactly("close");
    }

    @Test
    public void underAPanelOfLumenTheCardHearsNothing() {
        front("org.lumen.home", "org.lumen.home.HomeActivity");
        show(PanelMode.COMPACT);
        KeyFocus.front(menu, true);
        assertThat(press(BACK, 50)).isEqualTo("passed passed");
        assertThat(press(OK, 1_500)).isEqualTo("passed passed");
        assertThat(press(BACK, 1_500)).isEqualTo("passed passed");
        assertThat(did).isEmpty();
    }

    @Test
    public void aCardThatIsGoneHearsNothing() {
        show(PanelMode.COMPACT);
        CardHold.shown(app, card, PanelMode.HIDDEN);
        assertThat(press(OK, 1_500)).isEqualTo("passed passed");
        assertThat(did).isEmpty();
    }
}
