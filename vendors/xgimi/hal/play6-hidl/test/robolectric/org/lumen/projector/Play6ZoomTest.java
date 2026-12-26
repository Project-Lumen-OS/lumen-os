// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import android.view.KeyEvent;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.lumen.projector.ui.KeyTools;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.OwedStore;
import org.lumen.projector.panel.Play6AdjustSession;
import org.lumen.projector.panel.Play6Zoom;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.OverlayPanelHost;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;

/** Zoom and shift on a Play 6, recorded: no lens moves, the vendor counts its sizes anew after each move, and the volume keys change the size. */
@Config(shadows = FakeHwBlob.class)
public final class Play6ZoomTest extends Play6Session {
    private static final int BLOB = 326;
    private static final String LEASE = "sys.lumen.volkeys_until";
    private static final String[] LOOK = {"186(0)", "141(1, 1)", "141(2, 1)", "141(3, 1)", "141(4, 1)"};

    /** 116: the step of the lens that this projector does not have, and the digital one. */
    private final int[] step = {0, -5};

    @Override protected void vendor() {
        ReflectionHelpers.setStaticField(OverlayHost.class, "sInstance", null);
        ReflectionHelpers.setStaticField(OwedStore.class, "sCalls", null);
        ReflectionHelpers.setStaticField(Play6Zoom.class, "sUnsupported", false);
        Vendor.second = true;
        Vendor.otherwise = 1;
        for (String none : new String[] {"118", "141"}) Vendor.ANSWERS.put(none, 0);
        Vendor.STRUCTS.put("117", new int[] {0, 0, -5, 15});
        Vendor.STRUCTS.put("116", step);
        Vendor.keepsField("118", "116", 1);
        ByteBuffer b = ByteBuffer.allocate(BLOB).order(ByteOrder.LITTLE_ENDIAN);
        int[] at = {2, 6, 42, 38}, xy = {0, 0, 1919, 0, 1919, 1079, 0, 1079};
        for (int i = 0; i < 4; i++) b.putShort(at[i], (short) xy[2 * i]).putShort(at[i] + 2, (short) xy[2 * i + 1]);
        Vendor.BYTES.put("186", b.array());
        ShadowSystemProperties.override("ro.lumen.volkeys", "1");
    }

    @Override protected void install() { Play6AdjustSession.install(app); }

    @Before public void connected() throws Exception {
        ReflectionHelpers.setStaticField(OverlayPanelHost.class, "sInstance", null);
        connect();
    }

    @After public void close() {
        OverlayHost.get(app).dismissAll(false);
        settle();
    }

    private void open() {
        Play6Zoom.open(app, null);
        settle();
    }

    private void press(int code) {
        run(300);
        for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
            if (OverlayHost.get(app).current() != null) OverlayHost.get(app).current().rootView().dispatchKeyEvent(new KeyEvent(action, code));
            settle();
        }
    }

    private static String[] with(String[] more, String... first) {
        String[] all = Arrays.copyOf(first, first.length + more.length);
        System.arraycopy(more, 0, all, first.length, more.length);
        return all;
    }

    @Test public void theVolumeKeysChangeTheSizeAndTheArrowsMoveThePicture() {
        open();
        assertThat(order()).containsExactlyElementsIn(with(LOOK, "647()", "g2 125(1)", "586()", "573(2, 0)", "121(0)", "117()", "116()")).inOrder();
        press(KeyEvent.KEYCODE_VOLUME_DOWN);
        assertThat(order()).containsExactlyElementsIn(with(LOOK, "116()", "118(-4)", "116()")).inOrder();
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertThat(order()).containsExactlyElementsIn(with(LOOK, "141(4, 1)", "141(4, 0)")).inOrder();
        run(300);
        assertThat(order()).containsExactlyElementsIn(with(LOOK, "120(0)", "121(0)", "117()", "116()")).inOrder();
        OverlayHost.get(app).dismissAll(false);
        settle();
        assertThat(order()).containsExactly("120(0)", "573(2, 1)", "g2 125(0)").inOrder();
        assertThat(GeometryOwner.busy()).isFalse();
    }

    /** As the corners and the auto keystone, by the list of the stock. */
    @Test public void aGameAtTopSpeedKeepsItShut() {
        Vendor.ANSWERS.put("647", 3);
        Vendor.STRUCTS.put("g2 33", new int[] {0, 1, 3});
        open();
        run(1_000);
        assertThat(order()).containsNoneOf("g2 125(1)", "121(0)");
        assertThat(OverlayHost.get(app).current()).isNull();
    }

    /** It decides where the end is: after a move it goes further than its range said. */
    @Test public void theVendorIsAskedAlsoAtTheEndOfItsRange() {
        open();
        order();
        press(KeyEvent.KEYCODE_VOLUME_UP);
        assertThat(order()).containsAtLeast("116()", "118(-6)", "116()").inOrder();
        assertThat(OverlayHost.get(app).current()).isNotNull();
    }

    @Test public void theResetAsksFirstAndBeginsTheDialAnew() {
        open();
        order();
        assertThat(KeyTools.menuKey(true)).isTrue();
        settle();
        assertThat(order()).isEmpty();
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        run(600);
        List<String> sent = order();
        assertThat(sent.get(0)).isEqualTo("207(0)");
        assertThat(sent).containsAtLeast("207(0)", "120(0)", "121(0)", "117()", "116()", "186(0)").inOrder();
    }

    /** There is none: whatever these numbers are, they are not what this screen takes them for. */
    @Test public void aLensThatMovesClosesTheScreen() {
        open();
        order();
        step[0] = 1;
        press(KeyEvent.KEYCODE_VOLUME_DOWN);
        run(1_000);
        assertThat(OverlayHost.get(app).current()).isNull();
        assertThat(order()).doesNotContain("118(-4)");
    }

    @Test public void theVolumeKeysAreOnlyLent() {
        open();
        long until = Long.parseLong(android.os.SystemProperties.get(LEASE));
        assertThat(until).isGreaterThan(android.os.SystemClock.uptimeMillis());
        run(25_000);
        assertThat(Long.parseLong(android.os.SystemProperties.get(LEASE))).isGreaterThan(until);
        OverlayHost.get(app).dismissAll(false);
        settle();
        assertThat(android.os.SystemProperties.get(LEASE)).isEqualTo("0");
        run(60_000);
        assertThat(android.os.SystemProperties.get(LEASE)).isEqualTo("0");
    }
}
