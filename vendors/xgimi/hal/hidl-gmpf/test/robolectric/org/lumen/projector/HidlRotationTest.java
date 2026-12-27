// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import android.view.KeyEvent;

import org.junit.After;
import org.junit.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.OwedStore;
import org.lumen.projector.ui.OverlayHost;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowProcess;

/** The rotation of the picture on a Z9X, from its row of the menu on: a part that only some gmpf projectors have (Parts). */
@Config(shadows = {FakeHwBinder.class, FakeHwParcel.class, FakeHwBlob.class})
public final class HidlRotationTest extends GmpfSession {
    private int led;

    @Override protected void boot() {
        prop("sys.boot_completed", "1");
        prop("vendor.xgimi.ledOn", "true");
        prop("init.svc.bootanim", "stopped");
        ShadowProcess.setPid(4321);
        Vendor.second = true;
        Vendor.otherwise = 1;
        Vendor.ANSWERS.put("193", 0);
        angle(0f);
        startProcess();
        assertThat(hal.isHandshakeDone()).isTrue();
        order();
    }

    /** 199: from -10 to 10 degrees, and where the picture stands. */
    private static void angle(float now) {
        float[] f = {-10f, 10f, now, 0f};
        int[] bits = new int[f.length];
        for (int i = 0; i < f.length; i++) bits[i] = Float.floatToIntBits(f[i]);
        Vendor.STRUCTS.put("g2 199", bits);
    }

    @Override protected void report(int type, String value) { FakeHwBinder.event(type, value); }

    @After public void close() {
        OverlayHost.get(app).dismissAll(false);
        if (hal != null) settle();
    }

    private boolean openRow() {
        ProjectorFeatures menu = Family.menu().features(app);
        settle();
        order();
        boolean there = menu.open(FeatureId.KEYSTONE_ROTATION, () -> led++);
        settle();
        return there;
    }

    private void press(int code) {
        run(300);
        for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
            if (OverlayHost.get(app).current() != null) OverlayHost.get(app).current().rootView().dispatchKeyEvent(new KeyEvent(action, code));
        }
        settle();
    }

    @Test public void theRowOpensTheCard() {
        boot();
        assertThat(openRow()).isTrue();
        assertThat(order()).containsExactly("647()", "192()", "193()", "g2 194(1)", "586()", "573(2, 0)", "g2 199()").inOrder();
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertThat(order()).containsExactly("g2 199()", "g2 207(5, 0.5)", "g2 199()").inOrder();
        press(KeyEvent.KEYCODE_BACK);
        run(1_000);
        assertThat(order()).containsExactly("158(0)", "g2 194(0)", "573(2, 1)").inOrder();
        assertThat(GeometryOwner.busy()).isFalse();
        assertThat(led).isEqualTo(1);
    }

    @Test public void aPictureIn3dIsNotTurned() {
        boot();
        Vendor.ANSWERS.put("192", 2);
        openRow();
        run(1_000);
        assertThat(order()).containsNoneOf("g2 194(1)", "573(2, 0)");
        assertThat(OverlayHost.get(app).current()).isNull();
        assertThat(led).isEqualTo(1);
    }

    /** Else the real-time keystone of the user would stay off until the next restart of the vendor. */
    @Test public void aKeystoneThatDidNotComeBackIsAskedForAgain() {
        boot();
        openRow();
        order();
        Vendor.lose("573(2, 1)", 1);
        press(KeyEvent.KEYCODE_BACK);
        run(6_000);
        assertThat(order()).containsAtLeast("573(2, 1) lost", "573(2, 1)").inOrder();
        assertThat(OwedStore.calls(app).owed("realtime_paused")).isFalse();
    }

    /** The app died under the card, in the words of an older version too: its next start gives the vendor the end of the session. */
    @Test public void aCardThatADeadProcessLeftOpenIsClosed() {
        boot();
        OwedStore.calls(app).owe("rotate_screen");
        OwedStore.calls(app).owe("rotate_ak_paused");
        for (GmpfPart p : Parts.ALL) p.start(app);
        startProcess();
        run(10_000);
        assertThat(order()).containsAtLeast("g2 194(0)", "573(2, 1)").inOrder();
    }
}
