// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.os.UserManager;
import android.view.KeyEvent;

import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Test;
import org.lumen.hal.AidlTransport;
import org.lumen.hal.GmpfHash;
import org.lumen.hal.HashRule;
import org.lumen.menu.FeatureId;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.testkit.WordParcel;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** The rotation of the picture on a Z9X HB, from its row of the menu on: the calls of its stock in a session that is always closed. */
@Config(shadows = {FakeServices.class, WordParcel.class})
public final class AidlRotationTest extends GmpfSession {
    private static final String[] OPENS = {"System 147(1)", "MotionDetection 7()", "MotionDetection 15(2, 0)", "System 142()"}, CLOSES = {"System 147(0)", "MotionDetection 15(2, 1)"};
    private int led;

    @Override protected void boot() {
        ReflectionHelpers.<Map<?, ?>>getStaticField(AidlTransport.class, "STATES").clear();
        FakeServices.hash = GmpfHash.HB;
        prop(HashRule.FIRMWARE_PROP, "v6.16.24");
        prop("init.svc.bootanim", "stopped");
        shadowOf(app.getSystemService(UserManager.class)).setUserUnlocked(true);
        Vendor.otherwise = 1;
        startProcess();
        run(1_000);
        assertThat(hal.isHandshakeDone()).isTrue();
        order();
    }

    @Override protected void report(int type, String value) { FakeServices.event(type, value); }

    @After public void close() {
        OverlayHost.get(app).dismissAll(false);
        if (hal != null) settle();
    }

    /** 142: the least and the greatest angle, and where the picture stands. */
    private static void angles(float min, float max) {
        float[] f = {min, max, 0f, 0f};
        int[] bits = new int[f.length];
        for (int i = 0; i < f.length; i++) bits[i] = Float.floatToIntBits(f[i]);
        Vendor.STRUCTS.put("System 142", bits);
    }

    private void openRow() {
        assertThat(Family.menu().features(app).open(FeatureId.KEYSTONE_ROTATION, () -> led++)).isTrue();
        settle();
    }

    /** What went out of the card; the menu reads beside it. */
    private List<String> turns() {
        List<String> out = order();
        out.removeIf(c -> !c.startsWith("System 147(") && !c.startsWith("System 142(") && !c.startsWith("System 134(") && !c.startsWith("MotionDetection "));
        return out;
    }

    private void press(int code) {
        run(300);
        for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
            if (OverlayHost.get(app).current() != null) OverlayHost.get(app).current().rootView().dispatchKeyEvent(new KeyEvent(action, code));
        }
        settle();
    }

    @Test public void aTurnAndTheWayOut() {
        boot();
        angles(-10f, 10f);
        openRow();
        assertThat(turns()).containsExactlyElementsIn(OPENS).inOrder();
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertThat(turns()).containsExactly("System 142()", "System 134(5, " + Float.floatToIntBits(0.5f) + ")", "System 142()").inOrder();
        press(KeyEvent.KEYCODE_BACK);
        run(1_000);
        assertThat(turns()).containsExactlyElementsIn(CLOSES).inOrder();
        assertThat(GeometryOwner.busy()).isFalse();
        assertThat(led).isEqualTo(1);
    }

    /** An answer that is no range of angles: the card goes, and nothing turns. */
    @Test public void withoutPlausibleAnglesNothingTurns() {
        boot();
        angles(0f, 0f);
        openRow();
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        run(1_000);
        List<String> all = turns();
        assertThat(all.subList(0, OPENS.length)).containsExactlyElementsIn(OPENS).inOrder();
        assertThat(all.subList(OPENS.length, all.size())).containsExactlyElementsIn(CLOSES).inOrder();
    }
}
