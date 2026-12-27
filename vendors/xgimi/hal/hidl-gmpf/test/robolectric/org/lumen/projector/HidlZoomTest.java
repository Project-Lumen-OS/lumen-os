// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.KeyEvent;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

import org.junit.After;
import org.junit.Test;
import org.lumen.projector.ui.KeyTools;
import org.lumen.menu.ProjectorFeatures.LensSteps;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.OwedStore;
import org.lumen.projector.panel.GmpfZoom;
import org.lumen.projector.ui.OverlayHost;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowProcess;
import org.robolectric.util.ReflectionHelpers;

/** The zoom screen on a Z9X, recorded: its calls and their order are proven on these projectors. */
@Config(shadows = {FakeHwBinder.class, FakeHwParcel.class, FakeHwBlob.class})
public final class HidlZoomTest extends GmpfSession {
    private static final int BLOB = 326, TOP_SPEED = 3, FLAT = 1, AUTOFOCUS = 44;
    private static final String[] LOOK = {"186(0)", "141(1, 1)", "141(2, 1)", "141(3, 1)", "141(4, 1)"};

    /** 116: the step of the lens and the digital one; "g2 13": the limit position. */
    private final int[] step = {3, 0}, limit = {0, 0};
    private int led;

    @Override protected void boot() {
        prop("sys.boot_completed", "1");
        prop("vendor.xgimi.ledOn", "true");
        prop("init.svc.bootanim", "stopped");
        ShadowProcess.setPid(4321);
        Vendor.second = true;
        Vendor.otherwise = 1;
        Vendor.ANSWERS.put("192", FLAT);
        for (String none : new String[] {"193", "647", "119", "118", "141", "g2 14"}) Vendor.ANSWERS.put(none, 0);
        Vendor.STRUCTS.put("117", new int[] {0, 12, 0, 36});
        Vendor.STRUCTS.put("116", step);
        Vendor.STRUCTS.put("g2 13", limit);
        Vendor.keepsField("119", "116", 0);
        Vendor.keepsField("118", "116", 1);
        Vendor.keepsField("g2 14", "g2 13", 0);
        ByteBuffer b = ByteBuffer.allocate(BLOB).order(ByteOrder.LITTLE_ENDIAN);
        int[] at = {2, 6, 42, 38}, xy = {0, 0, 3839, 0, 3839, 2159, 0, 2159};
        for (int i = 0; i < 4; i++) b.putShort(at[i], (short) xy[2 * i]).putShort(at[i] + 2, (short) xy[2 * i + 1]);
        Vendor.BYTES.put("186", b.array());
        startProcess();
        assertThat(hal.isHandshakeDone()).isTrue();
        order();
    }

    @Override protected void report(int type, String value) { FakeHwBinder.event(type, value); }

    @After public void close() {
        OverlayHost.get(app).dismissAll(false);
        if (hal != null) settle();
    }

    private void open() {
        GmpfZoom.open(app, () -> led++);
        settle();
    }

    private void press(int code) {
        run(300);
        OverlayHost.get(app).current().rootView().dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        settle();
        if (OverlayHost.get(app).current() != null) OverlayHost.get(app).current().rootView().dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
        settle();
    }

    private void holdOk() {
        for (int repeat = 0; repeat < 2; repeat++) {
            OverlayHost.get(app).current().rootView().dispatchKeyEvent(new KeyEvent(1_000, 1_000 + repeat * 900, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, repeat));
        }
        OverlayHost.get(app).current().rootView().dispatchKeyEvent(new KeyEvent(1_000, 1_950, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0));
        settle();
    }

    private static String[] with(String[] more, String... first) {
        String[] all = java.util.Arrays.copyOf(first, first.length + more.length);
        System.arraycopy(more, 0, all, first.length, more.length);
        return all;
    }

    @Test public void aSessionThatMovesTheLens() {
        boot();
        open();
        assertThat(order()).containsExactlyElementsIn(with(LOOK, "647()", "192()", "193()", "g2 194(1)", "g2 18(1, 2)", "121(0)", "117()", "153(12, 10)",
                "153(11, 10)", "153(13, 10)", "116()", "116()", "g2 13()")).inOrder();
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertThat(order()).containsExactly("116()", "g2 13()", "119(4)", "116()", "g2 13()").inOrder();
        press(KeyEvent.KEYCODE_BACK);
        assertThat(led).isEqualTo(0);
        run(1_000);
        List<String> end = order();
        assertThat(end.subList(0, 4)).containsExactly("116()", "120(0)", "g2 18(0, 2)", "g2 194(0)").inOrder();
        assertThat(end.toString()).contains("(" + AUTOFOCUS + ")");       // the stock focuses after another step of the lens
        assertThat(GeometryOwner.busy()).isFalse();
        run(6_000);
        assertThat(led).isEqualTo(1);                                     // no card of the autofocus came, so the menu waits no longer
    }

    /** The first position beyond the lens has a call of its own, and it is no reason to focus. */
    @Test public void theBiggestPictureIsBeyondTheLens() {
        boot();
        step[0] = 0;
        open();
        order();
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertThat(order()).containsExactly("116()", "g2 13()", "g2 14(-1)", "116()", "g2 13()", "116()", "g2 13()", "116()", "g2 13()", "g2 14(0)", "116()",
                "g2 13()").inOrder();
        press(KeyEvent.KEYCODE_BACK);
        run(1_000);
        assertThat(order()).containsExactly("116()", "120(0)", "g2 18(0, 2)", "g2 194(0)").inOrder();
        assertThat(led).isEqualTo(1);
    }

    @Test public void pastTheLensThePictureGetsSmallerInThePanelAndCanBeMoved() {
        boot();
        step[0] = 12;
        open();
        order();
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertThat(order()).containsExactlyElementsIn(with(LOOK, "116()", "g2 13()", "118(1)", "116()", "g2 13()")).inOrder();
        holdOk();
        assertThat(order()).containsExactlyElementsIn(LOOK).inOrder();
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertThat(order()).containsExactlyElementsIn(with(LOOK, "586()", "573(2, 0)", "141(4, 1)", "141(4, 0)")).inOrder();
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertThat(order()).containsExactlyElementsIn(with(LOOK, "141(4, 1)", "141(4, 0)")).inOrder();
        press(KeyEvent.KEYCODE_BACK);
        run(1_000);
        assertThat(order()).containsExactly("116()", "158(0)", "573(2, 1)", "120(0)", "g2 18(0, 2)", "g2 194(0)").inOrder();
    }

    @Test public void theHeldGearTakesTheZoomBackAndNoKeystone() {
        boot();
        step[0] = 12;
        step[1] = 2;
        open();
        order();
        assertThat(KeyTools.menuKey(false)).isTrue();
        settle();
        assertThat(order()).isEmpty();
        assertThat(KeyTools.menuKey(true)).isTrue();
        settle();
        List<String> sent = order();
        assertThat(sent).containsAtLeast("116()", "118(1)", "118(0)", "153(5, 10)").inOrder();
        assertThat(sent).containsNoneOf("207(0)", "185(buffer)");
    }

    /** The count of the vendor is not ours: a second step could drive the lens anywhere. */
    @Test public void aLensThatJumpsClosesTheScreen() {
        boot();
        open();
        order();
        Vendor.jumps("119", 3);
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        run(1_000);
        assertThat(OverlayHost.get(app).current()).isNull();
        List<String> sent = order();
        assertThat(sent).containsAtLeast("119(4)", "120(0)", "g2 194(0)").inOrder();
        assertThat(sent.toString()).doesNotContain("(" + AUTOFOCUS + ")");
        assertThat(led).isEqualTo(1);
    }

    @Test public void aTopSpeedGameKeepsItShut() {
        boot();
        TestWindow.open();
        Vendor.ANSWERS.put("647", TOP_SPEED);
        Vendor.ANSWERS.put("696", 1);
        Vendor.STRUCTS.put("g2 55", new int[] {0, 1, TOP_SPEED});
        open();
        run(1_000);
        assertThat(order()).containsNoneOf("g2 194(1)", "121(0)");
        assertThat(OverlayHost.get(app).current()).isNull();
        assertThat(led).isEqualTo(1);
    }

    /** The network API waits on a thread of its own, and the HAL thread is free between two steps. */
    @Test public void aStepOfTheNetworkApiIsAPressWithoutAScreen() throws Exception {
        boot();
        Result[] got = {null};
        Thread caller = new Thread(() -> got[0] = GmpfZoom.step(app, LensSteps.SMALLER, 1));
        caller.start();
        while (caller.isAlive()) {
            settle();
            caller.join(5);
        }
        assertThat(got[0].kind).isEqualTo(ResultKind.DONE);
        List<String> sent = order();
        assertThat(sent).containsAtLeast("g2 194(1)", "g2 18(1, 2)", "121(0)", "117()", "119(4)", "120(0)", "g2 18(0, 2)", "g2 194(0)").inOrder();
        assertThat(sent).doesNotContain("186(0)");
        assertThat(OverlayHost.get(app).current()).isNull();
        assertThat(GeometryOwner.busy()).isFalse();
    }

    private SharedPreferences file(String name) { return app.createDeviceProtectedStorageContext().getSharedPreferences(name, Context.MODE_PRIVATE); }

    /** The vendor would think for ever that somebody adjusts the picture. */
    @Test public void aCloseThatLosesItsLastCallIsMadeAgain() {
        file("lumen_zoom").edit().putBoolean("session_open", true).commit();
        ReflectionHelpers.setStaticField(OwedStore.class, "sCalls", null);
        GmpfZoom.install(app);
        Vendor.lose("g2 194(0)", 1);
        boot();
        run(6_100);
        assertThat(OwedStore.calls(app).owed("zoom_session")).isTrue();
        startProcess();
        run(10_000);
        assertThat(order()).contains("g2 194(0)");
        assertThat(OwedStore.calls(app).owed("zoom_session")).isFalse();
    }

    @Test public void aSessionOfAnOldVersionIsClosedOnce() {
        file("lumen_zoom").edit().putBoolean("session_open", true).commit();
        ReflectionHelpers.setStaticField(OwedStore.class, "sCalls", null);
        GmpfZoom.install(app);
        boot();
        run(6_100);
        assertThat(order()).containsExactly("120(0)", "g2 18(0, 2)", "g2 194(0)").inOrder();
        assertThat(file("lumen_zoom").getAll()).isEmpty();
        run(60_000);
        assertThat(order()).isEmpty();
    }
}
