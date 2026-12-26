// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;
import android.view.KeyEvent;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.ui.KeyTools;
import org.lumen.projector.R;
import org.lumen.projector.geometry.CardVendor;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.OverlayPanelHost;
import org.lumen.projector.ui.Panel;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** The picture rotation: how keys become turns, on a projector that turns at once and on one that takes its time. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class RotatePanelTest {
    private final Application app = RuntimeEnvironment.getApplication();
    private final List<String> turns = new ArrayList<>();
    private final Deque<CardVendor.Job<RotateIo>> queue = new ArrayDeque<>();
    private float now = 1;
    private int closed, led, rule;

    private final RotateIo io = new RotateIo() {
        @Override public int refusal() { return rule; }

        @Override public boolean open(String who) { return true; }

        @Override public float[] rotation() { return new float[] {-5, 5, now}; }

        @Override public boolean rotate(boolean clockwise, float deg) {
            turns.add((clockwise ? "+" : "-") + deg);
            now += clockwise ? deg : -deg;
            return true;
        }

        @Override public boolean close(String who, boolean moved) {
            closed++;
            return true;
        }

        @Override public boolean badReply(Throwable t) { return false; }
    };

    private final CardVendor<RotateIo> vendor = new CardVendor<RotateIo>() {
        @Override public boolean ready() { return true; }

        @Override public boolean run(Job<RotateIo> job) { return queue.add(job); }
    };

    @Before public void aProjector() {
        NamedResources.use(R.class);
        ReflectionHelpers.setStaticField(OverlayHost.class, "sInstance", null);
        ReflectionHelpers.setStaticField(OverlayPanelHost.class, "sInstance", null);
    }

    @After public void free() {
        OverlayHost.get(app).dismissAll(false);
        work();
        assertThat(GeometryOwner.busy()).isFalse();
    }

    private void work() {
        shadowOf(Looper.getMainLooper()).idle();
        for (CardVendor.Job<RotateIo> j; (j = queue.poll()) != null; ) {
            try {
                j.run(io);
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            shadowOf(Looper.getMainLooper()).idle();
        }
    }

    private void open(boolean slow) {
        assertThat(RotatePanel.open(app, OverlayPanelHost.get(app), vendor, slow, () -> led++)).isTrue();
        work();
        pass(1_000);
    }

    private static void pass(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    private Panel card() { return OverlayHost.get(app).current(); }

    private void press(int code) {
        for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) card().rootView().dispatchKeyEvent(new KeyEvent(action, code));
    }

    @Test public void aKeyDuringATurnIsLostWhereTheVendorIsReadAroundEveryStep() {
        open(false);
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        work();
        pass(200);
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        work();
        assertThat(turns).containsExactly("+0.5", "-0.5").inOrder();
    }

    @Test public void onASlowVendorTheKeysAddUp() {
        open(true);
        for (int i = 0; i < 5; i++) press(KeyEvent.KEYCODE_DPAD_RIGHT);
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        work();
        assertThat(turns).containsExactly("+2.0");
    }

    @Test public void aHeldGearGoesBackToWhereTheCardOpenedAndAShortOneDoesNothing() {
        for (boolean slow : new boolean[] {false, true}) {
            now = 1;
            open(slow);
            for (int i = 0; i < 3; i++) {
                press(KeyEvent.KEYCODE_DPAD_RIGHT);
                work();
                pass(200);
            }
            turns.clear();
            assertThat(KeyTools.menuKey(false)).isTrue();
            work();
            assertThat(turns).isEmpty();
            assertThat(KeyTools.menuKey(true)).isTrue();
            work();
            assertThat(turns).containsExactly("-1.5");
            OverlayHost.get(app).dismissAll(false);
            work();
            turns.clear();
        }
    }

    @Test public void atTheLargestAngleNothingIsSent() {
        for (boolean slow : new boolean[] {false, true}) {
            now = 5;
            open(slow);
            press(KeyEvent.KEYCODE_DPAD_RIGHT);
            work();
            assertThat(turns).isEmpty();
            OverlayHost.get(app).dismissAll(false);
            work();
        }
    }

    @Test public void backClosesTheSessionOnceAndLeads() {
        open(true);
        press(KeyEvent.KEYCODE_BACK);
        pass(1_000);
        work();
        assertThat(card()).isNull();
        assertThat(closed).isEqualTo(1);
        assertThat(led).isEqualTo(1);
    }

    @Test public void aRuleOfTheStockClosesTheCardBeforeAnythingIsSent() {
        rule = R.string.panel_kst_game_mode;
        open(true);
        assertThat(card()).isNull();
        work();
        assertThat(closed).isEqualTo(0);
        assertThat(led).isEqualTo(1);
    }
}
