// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Handler;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.Family;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;

/** The link of eARC: the vendor tells it with an event, and is asked for it after every connection. What it answers late is no news. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = EarcLinkTest.Vendor.class, instrumentedPackages = "org.lumen.projector")
public final class EarcLinkTest {
    private static final int EVENT = 11, ARC_ONLY = 1, LINKED = 3;
    private final Application app = RuntimeEnvironment.getApplication();

    /** A vendor that answers when the test says so. */
    @Implements(Family.class)
    public static final class Vendor {
        static final List<IntConsumer> asked = new ArrayList<>();
        static Runnable connected;

        @Implementation protected static void earcStatus(IntConsumer status) { asked.add(status); }
        @Implementation protected static void whenHalConnected(Runnable r) { connected = r; }
        @Implementation protected static boolean halReady() { return false; }
        @Implementation protected static String bootId() { return "this boot"; }
    }

    @Before public void start() {
        Vendor.asked.clear();
        EarcLink.install(app);
        Vendor.connected.run();
        settle();
        assertThat(Vendor.asked).hasSize(1);
    }

    @After public void end() {
        ReflectionHelpers.<Handler>getStaticField(EarcLink.class, "sH").getLooper().quit();
        for (String field : new String[] {"sH", "sApp"}) ReflectionHelpers.setStaticField(EarcLink.class, field, null);
        ReflectionHelpers.setStaticField(EarcLink.class, "sLastStatus", -1);
        ReflectionHelpers.setStaticField(EarcLink.class, "sOurs", false);
    }

    private static void settle() { shadowOf(ReflectionHelpers.<Handler>getStaticField(EarcLink.class, "sH").getLooper()).idle(); }

    private static void answers(int question, int status) {
        Vendor.asked.get(question).accept(status);
        settle();
    }

    private static void event(String msg) {
        EarcLink.onTvEvent(EVENT, msg);
        settle();
    }

    private int told() { return Settings.Global.getInt(app.getContentResolver(), EarcLink.SETTING, -1); }

    @Test public void theReadAfterTheConnectionTellsTheLink() {
        answers(0, LINKED);
        assertThat(EarcLink.linked()).isTrue();
        assertThat(told()).isEqualTo(1);
    }

    /** The soundbar linked while the read was on its way: the older status would take its sound away until the next event. */
    @Test public void aReadOfBeforeTheEventDoesNotEndTheLink() {
        event("eARCstate:1");
        answers(0, ARC_ONLY);
        assertThat(EarcLink.linked()).isTrue();
        assertThat(told()).isEqualTo(1);
        Vendor.connected.run();
        settle();
        answers(1, ARC_ONLY);
        assertThat(EarcLink.linked()).isFalse();
        assertThat(told()).isEqualTo(0);
    }
}
