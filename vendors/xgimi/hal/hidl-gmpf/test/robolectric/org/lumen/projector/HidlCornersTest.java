// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.KeyEvent;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import org.junit.After;
import org.junit.Test;
import org.lumen.control.Projector;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ResultKind;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.OwedStore;
import org.lumen.projector.panel.GmpfCorners;
import org.lumen.projector.ui.OverlayHost;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowProcess;
import org.robolectric.util.ReflectionHelpers;

/** The card of the four corners on a Z9X, recorded: its calls and their order are proven on these projectors. */
@Config(shadows = {FakeHwBinder.class, FakeHwParcel.class, FakeHwBlob.class})
public final class HidlCornersTest extends GmpfSession {
    private static final int BLOB = 326, TOP_SPEED = 3;
    /** 192: no 3D. */
    private static final int FLAT = 1;

    @Override protected void boot() {
        prop("sys.boot_completed", "1");
        prop("vendor.xgimi.ledOn", "true");
        prop("init.svc.bootanim", "stopped");
        ShadowProcess.setPid(4321);
        Vendor.second = true;
        Vendor.otherwise = 1;
        Vendor.ANSWERS.put("192", FLAT);
        Vendor.ANSWERS.put("193", 0);
        Vendor.ANSWERS.put("647", 0);
        corners(0, 0, 3839, 0, 3839, 2159, 0, 2159);
        startProcess();
        assertThat(hal.isHandshakeDone()).isTrue();
        order();
    }

    @Override protected void report(int type, String value) { FakeHwBinder.event(type, value); }

    /** What 186 answers: the mode, then the points of a 9 x 9 grid, whose first two rows have the corners. */
    private static void corners(int... xy) {
        ByteBuffer b = ByteBuffer.allocate(BLOB).order(ByteOrder.LITTLE_ENDIAN);
        int[] at = {2, 6, 42, 38};
        for (int i = 0; i < 4; i++) b.putShort(at[i], (short) xy[2 * i]).putShort(at[i] + 2, (short) xy[2 * i + 1]);
        Vendor.BYTES.put("186", b.array());
    }

    @After public void close() {
        OverlayHost.get(app).dismissAll(false);
        if (hal != null) settle();
    }

    private void open() {
        GmpfCorners.open(app, null);
        settle();
    }

    private void press(int code) {
        for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
            if (OverlayHost.get(app).current() != null) OverlayHost.get(app).current().rootView().dispatchKeyEvent(new KeyEvent(action, code));
        }
        settle();
    }

    @Test public void aSessionThatMovesACorner() {
        boot();
        open();
        assertThat(order()).containsExactly("647()", "192()", "193()", "g2 194(1)", "586()", "573(2, 0)", "186(0)", "150(buffer)").inOrder();
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertThat(order()).containsExactly("150(buffer)", "g2 18(1, 0)", "185(buffer)", "186(0)").inOrder();
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertThat(order()).containsExactly("150(buffer)", "185(buffer)").inOrder();
        press(KeyEvent.KEYCODE_BACK);
        run(1_000);
        assertThat(order()).containsExactly("g2 18(0, 0)", "158(0)", "186(0)", "573(2, 1)", "g2 194(0)").inOrder();
        assertThat(GeometryOwner.busy()).isFalse();
    }

    /** The network API waits on a thread of its own. The calls are those of the card. */
    @Test public void aStepOfTheNetworkApiIsASessionWithoutACard() throws Exception {
        boot();
        Object[] got = new Object[3];
        Thread caller = new Thread(() -> {
            got[0] = GmpfCorners.steps(app).corners();
            got[1] = GmpfCorners.steps(app).cornerStep("top_left", "right", 1);
            got[2] = GmpfCorners.steps(app).corners();
        });
        caller.start();
        while (caller.isAlive()) {
            settle();
            caller.join(5);
        }
        assertThat(((Projector.Corners) got[0]).x).isEqualTo(new int[] {0, 3839, 3839, 0});
        assertThat(((ProjectorFeatures.Result) got[1]).kind).isEqualTo(ResultKind.DONE);
        assertThat(((Projector.Corners) got[2]).x).isEqualTo(new int[] {1, 3839, 3839, 0});
        assertThat(order()).containsExactly("186(0)", "647()", "192()", "193()", "g2 194(1)", "586()", "573(2, 0)", "186(0)", "150(buffer)",
                "150(buffer)", "g2 18(1, 0)", "185(buffer)", "186(0)", "186(0)",
                "g2 18(0, 0)", "158(0)", "186(0)", "573(2, 1)", "g2 194(0)", "186(0)").inOrder();
        assertThat(OverlayHost.get(app).current()).isNull();
        assertThat(GeometryOwner.busy()).isFalse();
    }

    /** 18(false) without a 18(true) took the correction away, and 573(true) would switch on what the user switched off. */
    @Test public void aSessionThatMovesNothingClosesOnlyWhatItOpened() {
        boot();
        Vendor.ANSWERS.put("586", 0);
        open();
        order();
        press(KeyEvent.KEYCODE_BACK);
        run(1_000);
        assertThat(order()).containsExactly("g2 194(0)");
    }

    @Test public void aTopSpeedGameKeepsItShut() {
        boot();
        TestWindow.open();
        Vendor.ANSWERS.put("647", TOP_SPEED);
        Vendor.ANSWERS.put("696", 1);
        Vendor.STRUCTS.put("g2 55", new int[] {0, 1, TOP_SPEED});
        open();
        assertThat(order()).containsExactly("647()", "696()", "g2 55()").inOrder();
        run(1_000);
        assertThat(OverlayHost.get(app).current()).isNull();
    }

    private SharedPreferences file(String name) { return app.createDeviceProtectedStorageContext().getSharedPreferences(name, Context.MODE_PRIVATE); }

    /** A new version comes from the Store without a restart of the projector, so what the old one left is still true. */
    @Test public void whatAnOldVersionLeftIsSentOnce() {
        file("lumen_kst").edit().putBoolean("rt_paused", true).putBoolean("kst_prepared", true).commit();
        ReflectionHelpers.setStaticField(OwedStore.class, "sCalls", null);
        GmpfCorners.install(app);
        boot();
        run(5_100);
        assertThat(order()).containsExactly("g2 18(0, 0)", "573(2, 1)").inOrder();
        assertThat(file("lumen_kst").getAll()).isEmpty();
        run(60_000);
        assertThat(order()).isEmpty();
    }

    @Test public void aResumeThatTheVendorRefusesIsTriedThreeTimesMore() {
        boot();
        open();
        order();
        Vendor.ANSWERS.put("573", 0);
        press(KeyEvent.KEYCODE_BACK);
        run(60_000);
        assertThat(order()).containsExactly("573(2, 1)", "g2 194(0)", "573(2, 1)", "573(2, 1)", "573(2, 1)").inOrder();
    }
}
