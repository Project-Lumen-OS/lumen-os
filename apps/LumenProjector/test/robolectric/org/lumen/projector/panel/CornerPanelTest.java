// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.ui.KeyTools;
import org.lumen.projector.R;
import org.lumen.projector.geometry.CardVendor;
import org.lumen.projector.geometry.Corners;
import org.lumen.projector.geometry.CornersIo;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.Panel;
import org.lumen.projector.ui.PanelHost;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** The keys of the four corners, the same on every projector, and what the card says and leaves behind. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class CornerPanelTest {
    private static final int W = 3840, H = 2160;
    private static final long HELD_MS = 900;

    private final Application app = RuntimeEnvironment.getApplication();
    private final List<String> did = new ArrayList<>(), notes = new ArrayList<>();
    private Corners holds = whole();
    private boolean ready = true, answers = true, taken = true, closesIdle = true;
    private int led;

    private static Corners whole() {
        return new Corners(W, H, W - 1, H - 1).set(Corners.TR, W - 1, 0).set(Corners.BR, W - 1, H - 1).set(Corners.BL, 0, H - 1);
    }

    private final CornersIo io = new CornersIo() {
        @Override public boolean open(String who) { return true; }

        @Override public Corners read() { return holds.copy(); }

        @Override public boolean check(Corners c) { return taken; }

        @Override public int apply(Corners c) {
            for (int i = 0; i < 4; i++) {
                if (c.x(i) != holds.x(i) || c.y(i) != holds.y(i)) did.add("corner " + i + " by " + (c.x(i) - holds.x(i)) + "," + (c.y(i) - holds.y(i)));
            }
            holds = c.copy();
            return 0;
        }

        @Override public String reset() {
            did.add("reset");
            holds = whole();
            return "reset";
        }

        @Override public Corners full() { return whole(); }

        @Override public boolean close(String who, boolean moved) {
            did.add("closed");
            return true;
        }

        @Override public boolean badReply(Throwable t) { return false; }
    };

    private final CardVendor<CornersIo> vendor = new CardVendor<CornersIo>() {
        @Override public boolean ready() { return ready; }

        @Override public boolean run(Job<CornersIo> job) {
            try {
                if (answers) job.run(io);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            return true;
        }

        @Override public boolean closesIdle() { return closesIdle; }
    };

    /** The overlay windows, with the notes written down. */
    private final class Windows implements PanelHost {
        private final PanelHost real = OverlayPanelHost.get(app);

        @Override public boolean show(Panel p) { return real.show(p); }

        @Override public void dismiss(Panel p) { real.dismiss(p); }

        @Override public void dismissAll() { real.dismissAll(); }

        @Override public Panel current() { return real.current(); }

        @Override public boolean addStatic(View v, WindowManager.LayoutParams lp) { return false; }

        @Override public void removeStatic(View v) { }

        @Override public void note(CharSequence text) { notes.add(text.toString()); }

        @Override public void note(CharSequence title, CharSequence text) { notes.add(title + ": " + text); }

        @Override public void toast(int res) { }
    }

    private String text(int id) { return app.getString(id); }

    @Before public void aProjector() {
        NamedResources.use(R.class);
        ReflectionHelpers.setStaticField(OverlayHost.class, "sInstance", null);
        ReflectionHelpers.setStaticField(OverlayPanelHost.class, "sInstance", null);
    }

    @After public void free() {
        GeometryOwner.keystone(() -> false);
        GeometryOwner.closed(this);
        OverlayHost.get(app).dismissAll(false);
        pass(20_000);
        assertThat(GeometryOwner.busy()).isFalse();
    }

    private static void pass(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    private boolean open() {
        boolean on = CornerPanel.open(app, new Windows(), vendor, R.string.lumen_manual_keystone, () -> led++);
        pass(100);
        return on;
    }

    private Panel card() { return OverlayHost.get(app).current(); }

    private void key(int action, int code, int repeat, long heldMs) {
        card().rootView().dispatchKeyEvent(new KeyEvent(1_000, 1_000 + heldMs, action, code, repeat));
        pass(0);
    }

    private void press(int code) {
        key(KeyEvent.ACTION_DOWN, code, 0, 0);
        if (card() != null) key(KeyEvent.ACTION_UP, code, 0, 50);
    }

    @Test public void okTakesTheNextCornerAndAHeldOkSinglePixels() {
        open();
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertThat(did).containsExactly("corner 0 by 6,0", "corner 1 by -6,0").inOrder();
        did.clear();
        key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0, 0);
        key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 1, HELD_MS);
        key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0, HELD_MS);
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        assertThat(did).containsExactly("corner 1 by -1,0", "corner 1 by 0,1").inOrder();
    }

    /** A single press of any key must not throw the corners away. */
    @Test public void onlyAHeldGearResets() {
        open();
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        did.clear();
        for (int i = 0; i < 4; i++) {
            assertThat(KeyTools.menuKey(false)).isTrue();
            pass(0);
            View v = card().rootView();
            v.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY));
            v.layout(0, 0, 1920, 1080);
            v.draw(new Canvas(Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)));      // each of the four views
        }
        assertThat(did).isEmpty();
        assertThat(KeyTools.menuKey(true)).isTrue();
        pass(0);
        assertThat(did).containsExactly("reset");
        assertThat(notes).containsExactly(text(R.string.lumen_keystone_reset_done));
    }

    @Test public void backSavesAndLeads() {
        open();
        assertThat(GeometryOwner.isOpen(GeometryOwner.Tool.CORNERS)).isTrue();
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        press(KeyEvent.KEYCODE_BACK);
        pass(1_000);
        assertThat(card()).isNull();
        assertThat(did).containsExactly("corner 0 by 0,3", "closed").inOrder();
        assertThat(notes).containsExactly(text(R.string.corners_saved));
        assertThat(led).isEqualTo(1);
        assertThat(GeometryOwner.busy()).isFalse();
    }

    @Test public void aLongWhileWithoutAKeyClosesItAndLeadsNowhere() {
        open();
        pass(121_000);
        assertThat(card()).isNull();
        assertThat(did).containsExactly("closed");
        assertThat(led).isEqualTo(0);
    }

    @Test public void whereTheStockStaysItStays() {
        closesIdle = false;
        open();
        pass(600_000);
        assertThat(card()).isNotNull();
    }

    @Test public void theEndOfAWayIsSaidOnceInAWhile() {
        open();
        for (int i = 0; i < 5; i++) press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertThat(notes).containsExactly(text(R.string.corners_limit));
        assertThat(did).isEmpty();
    }

    @Test public void whoCannotOpenSaysWhy() {
        ready = false;
        assertThat(open()).isFalse();
        ready = true;
        GeometryOwner.keystone(() -> true);
        assertThat(open()).isFalse();
        GeometryOwner.keystone(() -> false);
        GeometryOwner.take(GeometryOwner.Tool.STEPS, this);
        assertThat(open()).isFalse();
        String title = text(R.string.corners_unavailable) + ": ";
        assertThat(notes).containsExactly(title + text(R.string.corners_not_ready), title + text(R.string.lumen_auto_keystone_is_running_try),
                title + text(R.string.lumen_the_lens_is_moving)).inOrder();
        assertThat(card()).isNull();
    }

    /** The HAL drops the jobs of a vendor that went away: the card must neither wait for ever nor keep the motors. */
    @Test public void aVendorThatNeverAnswersClosesTheCard() {
        answers = false;
        assertThat(open()).isTrue();
        pass(7_000);
        assertThat(card()).isNull();
        assertThat(notes).containsExactly(text(R.string.corners_unavailable) + ": " + text(R.string.corners_not_ready));
        assertThat(led).isEqualTo(1);
        pass(11_000);
        assertThat(GeometryOwner.busy()).isFalse();
    }

    @Test public void cornersOutOfReachAskForTheReset() {
        taken = false;
        holds = whole().set(Corners.TL, 2_000, 0);
        open();                                                                   // the check refuses the whole picture too
        assertThat(notes).containsExactly(text(R.string.corners_unavailable) + ": " + text(R.string.corners_check_refuses));
    }
}
