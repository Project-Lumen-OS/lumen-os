// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.os.UserManager;
import android.view.KeyEvent;

import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.lumen.hal.AidlTransport;
import org.lumen.hal.GmpfHash;
import org.lumen.hal.HashRule;
import org.lumen.menu.ProjectorFeatures.LensSteps;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.projector.hal.AidlFeatures;
import org.lumen.projector.panel.GmpfZoom;
import org.lumen.projector.ui.OverlayHost;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** The zoom screen on a Z9X HB, recorded: the lens, the digital steps behind it, and a dial that loses the place that the lens refuses. */
@Config(shadows = FakeServices.class)
public final class AidlZoomTest extends GmpfSession {
    private final int[] step = {11, 0}, limit = {0, 0};

    @Before public void process() {
        ReflectionHelpers.<Map<?, ?>>getStaticField(AidlTransport.class, "STATES").clear();
        for (AidlFeatures.F f : AidlFeatures.F.values()) ReflectionHelpers.setField(f, "offByModel", false);      // another test may have been a projector without a zoom motor
        FakeServices.hash = GmpfHash.HB;
        prop(HashRule.FIRMWARE_PROP, "v6.16.24");
        shadowOf(app.getSystemService(UserManager.class)).setUserUnlocked(true);
    }

    @Override protected void boot() {
        startProcess();
        prop("init.svc.bootanim", "stopped");
        run(1_000);
        assertThat(hal.isHandshakeDone()).isTrue();
        Vendor.ANSWERS.put("Display 63", 1);
        Vendor.ANSWERS.put("Display 24", 1);
        Vendor.STRUCTS.put("Display 97", new int[] {0, 12, 0, 36});
        Vendor.STRUCTS.put("Display 98", step);
        Vendor.STRUCTS.put("Display 190", limit);
        Vendor.keepsField("Display 95", "Display 98", 0);
        Vendor.keepsField("Display 189", "Display 190", 0);
        Vendor.keepsField("Display 96", "Display 98", 1);
        order();
    }

    @Override protected void report(int type, String value) { FakeServices.event(type, value); }

    @After public void close() {
        OverlayHost.get(app).dismissAll(false);
        if (hal != null) settle();
    }

    private void press(int code) {
        run(300);
        for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
            if (OverlayHost.get(app).current() != null) OverlayHost.get(app).current().rootView().dispatchKeyEvent(new KeyEvent(action, code));
            settle();
        }
    }

    @Test public void aSessionThatMovesTheLens() {
        boot();
        GmpfZoom.open(app, null);
        settle();
        assertThat(order()).containsExactly("Display 77()", "Display 24()", "Display 185(1, 2)", "Display 93(0)", "Display 97()", "Display 63(12, 10)", "Display 63(11, 10)", "Display 63(13, 10)",
                "Display 98()", "Display 98()", "Display 190()").inOrder();
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertThat(order()).containsExactly("Display 98()", "Display 190()", "Display 95(10)", "Display 98()", "Display 190()").inOrder();
        press(KeyEvent.KEYCODE_BACK);
        run(1_000);
        assertThat(order().subList(0, 3)).containsExactly("Display 98()", "Display 94(0)", "Display 185(0, 2)").inOrder();
    }

    /** The Z6X Pro Flagship: digital steps alone, whatever the vendor says about a lens that has no motor, and no call for it. */
    @Test public void aProjectorWithoutAZoomMotorHasTheDigitalStepsAlone() {
        boot();
        ReflectionHelpers.setField(AidlFeatures.F.OPTICAL_ZOOM, "offByModel", true);
        try {
            Vendor.STRUCTS.put("Display 97", new int[] {0, 0, 0, 36});
            step[0] = -1;
            GmpfZoom.open(app, null);
            settle();
            assertThat(order()).containsExactly("Display 77()", "Display 24()", "Display 185(1, 2)", "Display 93(0)", "Display 97()", "Display 98()").inOrder();
            press(KeyEvent.KEYCODE_DPAD_RIGHT);
            assertWithMessage("the whole panel is the biggest picture").that(order()).containsNoneOf("Display 96(-1)", "Display 95(0)", "Display 95(-1)");
            press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertThat(order()).containsExactly("Display 98()", "Display 96(1)", "Display 98()").inOrder();
            press(KeyEvent.KEYCODE_DPAD_LEFT);
            assertThat(order()).containsExactly("Display 98()", "Display 96(2)", "Display 98()").inOrder();
            press(KeyEvent.KEYCODE_BACK);
            run(1_000);
            assertWithMessage("nothing for the lens, and no autofocus after it").that(order()).containsExactly("Display 94(0)", "Display 185(0, 2)").inOrder();
        } finally {
            ReflectionHelpers.setField(AidlFeatures.F.OPTICAL_ZOOM, "offByModel", false);
        }
    }

    /** The list of the stock: no zoom and shift in 3D (and none in a game at top speed). */
    @Test public void aPictureIn3dKeepsItShutAlsoForTheNetwork() throws Exception {
        boot();
        Vendor.ANSWERS.put("Display 24", 2);
        GmpfZoom.open(app, null);
        settle();
        run(1_000);
        assertThat(order()).containsExactly("Display 77()", "Display 24()").inOrder();
        assertThat(OverlayHost.get(app).current()).isNull();
        Result[] got = {null};
        Thread caller = new Thread(() -> got[0] = GmpfZoom.step(app, LensSteps.SMALLER, 1));
        caller.start();
        while (caller.isAlive()) settle();
        assertThat(got[0].kind).isEqualTo(ResultKind.REFUSED);
        assertThat(got[0].reason).isEqualTo("lumen_m_original_3d");
        assertThat(order()).containsExactly("Display 77()", "Display 24()").inOrder();
    }

    /** One unit counted a place that its lens does not reach. Its stock dial shows that place all the same; ours is as long as the lens. */
    @Test public void aRefusedEndLeavesTheDialForThisSession() {
        boot();
        GmpfZoom.open(app, null);
        settle();
        Vendor.ANSWERS.put("Display 95", -1);
        Vendor.keepsField("Display 95", "Display 97", 3);                 // the lens stays where it is
        order();
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertWithMessage("the digital steps begin where this lens ends").that(order()).containsAtLeast("Display 95(12)", "Display 96(1)").inOrder();
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertThat(order()).containsExactly("Display 98()", "Display 190()", "Display 96(2)", "Display 98()", "Display 190()").inOrder();
        press(KeyEvent.KEYCODE_BACK);
        run(1_000);
        order();
        GmpfZoom.open(app, null);
        settle();
        assertWithMessage("opened again, the picture stays as it is").that(order()).containsNoneOf("Display 96(1)", "Display 96(0)");
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertThat(order()).contains("Display 96(1)");
    }

    /** As the stock's dial: one digital step for a press, from the one that was just read, and the lens again below the first. */
    @Test public void behindTheLensThePictureGetsSmallerInThePanel() {
        boot();
        step[0] = 12;
        GmpfZoom.open(app, null);
        settle();
        order();
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertThat(order()).containsExactly("Display 98()", "Display 190()", "Display 96(1)", "Display 98()", "Display 190()").inOrder();
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertThat(order()).containsAtLeast("Display 96(0)", "Display 95(11)").inOrder();
    }

    @Test public void aRangeThatCannotBeOrAnAnswerThatItHasNoneLeavesTheLensAlone() {
        for (int[] range : new int[][] {{0, 12, 0, 0}, {0, 12, 5, 36}, {0, 12, 0, 900}}) {
            boot();
            step[0] = 12;
            Vendor.STRUCTS.put("Display 97", range);
            GmpfZoom.open(app, null);
            settle();
            order();
            press(KeyEvent.KEYCODE_DPAD_LEFT);
            for (String c : order()) assertThat(c).doesNotContain("Display 96");
            OverlayHost.get(app).dismissAll(false);
            settle();
            run(1_000);
        }
    }
}
