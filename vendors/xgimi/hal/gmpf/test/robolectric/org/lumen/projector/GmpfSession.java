// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.os.Looper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.geometry.OwedStore;
import org.lumen.projector.setup.SetupEvents;
import org.lumen.projector.setup.SetupState;
import org.lumen.projector.ui.Notify;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;

/**
 * The app's process with its HAL session (HalController) in virtual time, on a projector whose {@link Vendor} the test plays,
 * and what the session does the same on every gmpf projector: the focus events, also as Lumen Setup hears of them.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public abstract class GmpfSession {
    /** Every wait of the session is a multiple of it. */
    private static final long STEP_MS = 100;

    protected Application app;
    protected HalController hal;

    @Before public final void projector() {
        app = RuntimeEnvironment.getApplication();
        NamedResources.use(R.class);
        ReflectionHelpers.setStaticField(OverlayHost.class, "sInstance", null);
        Hal.CONNECT_LISTENERS.clear();
        Hal.LISTENERS.clear();
        ReflectionHelpers.setStaticField(SetupEvents.class, "sApp", null);
        ReflectionHelpers.setStaticField(SetupState.class, "sWorker", null);
        prop("sys.boot_completed", "");
        prop("vendor.xgimi.ledOn", "");
        prop("init.svc.bootanim", "running");
        Vendor.reset();
        TestWindow.close();
    }

    /** A boot up to the last call of the handshake. */
    protected abstract void boot();

    /** The vendor reports a focus event. */
    protected abstract void report(int type, String value);

    private void reported(int type, String value) {
        report(type, value);
        settle();
    }

    @Test public final void anAutofocusThatCannotStartGivesTheFocusKeyBack() {
        boot();
        reported(335, "");
        assertThat(hal.isAfBusy()).isTrue();
        assertThat(hal.requestAutofocus()).isEqualTo(HalController.REQ_BUSY);
        reported(7, "");
        assertThat(hal.isAfBusy()).isFalse();
        run(1_000);
        assertThat(hal.requestAutofocus()).isEqualTo(HalController.REQ_OK);
    }

    @Test public final void theEndOfAnAutofocusIsTold() {
        boot();
        assertThat(notice(7, "")).isEqualTo("af_init_failed");
        assertThat(notice(2, "")).isEqualTo("toast_af_failed");
        assertThat(notice(18, "AF_Success_Into_Adjust")).isEqualTo("af_done_fine_tune");
        assertThat(notice(18, "")).isNull();
        assertThat(notice(5, "")).isNull();
    }

    @Test public final void setupHearsOfTheConnectionAndOfAnAutofocusOnceItsStateIsTrue() {
        SetupEvents.install(app);
        boot();
        assertThat(setupEvents()).containsExactly("org.lumen.setup hal", "org.lumen.home hal").inOrder();
        reported(335, "");
        run(100);
        assertThat(setupEvents()).isEmpty();
        run(100);
        assertThat(setupEvents()).containsExactly("org.lumen.setup af busy", "org.lumen.home af busy").inOrder();
        reported(5, "");
        run(200);
        assertThat(setupEvents()).containsExactly("org.lumen.setup af", "org.lumen.home af").inOrder();
        reported(330, "{}");
        run(1_000);
        assertThat(setupEvents()).isEmpty();
    }

    /** What Lumen Setup and Lumen Home were sent since the last look. */
    private List<String> setupEvents() {
        SafeHandler worker = ReflectionHelpers.callStaticMethod(SetupState.class, "worker");
        shadowOf(worker.getLooper()).idle();
        List<String> out = new ArrayList<>();
        for (Intent i : shadowOf(app).getBroadcastIntents()) {
            if (!SetupState.ACTION.equals(i.getAction())) continue;
            assertThat(i.getFlags() & Intent.FLAG_RECEIVER_REGISTERED_ONLY).isNotEqualTo(0);
            out.add(i.getPackage() + " " + i.getStringExtra("what") + (i.getBooleanExtra("afBusy", false) ? " busy" : ""));
        }
        shadowOf(app).clearBroadcastIntents();
        return out;
    }

    /** The text of the notice that follows a focus event, null without one. */
    private String notice(int type, String value) {
        Notify.setHeld(true);
        ReflectionHelpers.setStaticField(Notify.class, "sHeldTitle", null);
        reported(type, value);
        CharSequence title = ReflectionHelpers.getStaticField(Notify.class, "sHeldTitle");
        ReflectionHelpers.setStaticField(Notify.class, "sHeldTitle", null);
        Notify.setHeld(false);
        return title == null ? null : title.toString();
    }

    static void prop(String key, String value) { ShadowSystemProperties.override(key, value); }

    /** The app's process starts, also a second time within a boot (nothing is left of the process before). */
    protected final void startProcess() {
        ReflectionHelpers.setStaticField(HalController.class, "sInstance", null);
        ReflectionHelpers.setStaticField(OwedStore.class, "sCalls", null);
        Vendor.DEATHS.clear();
        Vendor.CALLS.clear();
        Vendor.began();
        hal = HalController.get(app);
        hal.start();
        settle();
    }

    /** {@code ms} go by. */
    protected final void run(long ms) {
        for (long t = 0; t < ms; t += STEP_MS) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(STEP_MS));
            settle();
        }
    }

    /** Every thread of the session does what is due now, and what follows from it. */
    protected final void settle() {
        SafeHandler kst = ReflectionHelpers.getField(hal, "kst");
        for (int i = 0; i < 4; i++) {
            shadowOf(Looper.getMainLooper()).idle();
            shadowOf(hal.halHandler().getLooper()).idle();
            shadowOf(kst.getLooper()).idle();
        }
    }

    /** The calls since the last look, without their times. */
    protected static List<String> order() {
        List<String> out = new ArrayList<>();
        for (String c : Vendor.calls()) out.add(c.substring(c.indexOf(' ') + 1));
        return out;
    }

    protected final String diagnostics() {
        String[] out = new String[1];
        hal.readDiagnostics(t -> out[0] = t);
        settle();
        return out[0];
    }

    protected final String toggles() {
        String[] out = new String[1];
        hal.readToggles(m -> out[0] = m.toString());
        settle();
        return out[0];
    }
}
