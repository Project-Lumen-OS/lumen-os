// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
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
import org.lumen.menu.FeatureId;
import org.lumen.projector.panel.GmpfZoom;
import org.lumen.projector.ui.OverlayHost;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** The zoom screen on a Z9X HB, recorded: the lens alone, and a dial that loses the place that the lens refuses. */
@Config(shadows = FakeServices.class)
public final class AidlZoomTest extends GmpfSession {
    private final int[] step = {11, 0}, limit = {0, 0};

    @Before public void process() {
        ReflectionHelpers.<Map<?, ?>>getStaticField(AidlTransport.class, "STATES").clear();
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
        Vendor.STRUCTS.put("Display 97", new int[] {0, 12, 0, 36});
        Vendor.STRUCTS.put("Display 98", step);
        Vendor.STRUCTS.put("Display 190", limit);
        Vendor.keepsField("Display 95", "Display 98", 0);
        Vendor.keepsField("Display 189", "Display 190", 0);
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
        assertThat(order()).containsExactly("Display 185(1, 2)", "Display 93(0)", "Display 97()", "Display 63(12, 10)", "Display 63(11, 10)", "Display 63(13, 10)",
                "Display 98()", "Display 190()").inOrder();
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        assertThat(order()).containsExactly("Display 98()", "Display 190()", "Display 95(10)", "Display 98()", "Display 190()").inOrder();
        press(KeyEvent.KEYCODE_BACK);
        run(1_000);
        assertThat(order().subList(0, 3)).containsExactly("Display 98()", "Display 94(0)", "Display 185(0, 2)").inOrder();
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
        assertThat(order()).contains("Display 95(12)");
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        assertThat(order()).containsExactly("Display 98()", "Display 190()").inOrder();
    }

    /** The rotation of the picture is no part of this app, so nothing opens, whoever asks. */
    @Test public void theRotationHasNoScreen() {
        boot();
        assertThat(Family.menu().features(app).open(FeatureId.KEYSTONE_ROTATION, null)).isFalse();
        settle();
        assertThat(OverlayHost.get(app).current()).isNull();
    }
}
