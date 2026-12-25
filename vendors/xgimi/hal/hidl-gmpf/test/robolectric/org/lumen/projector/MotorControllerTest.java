// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.projector.geometry.HeldMotor.Written;
import org.lumen.projector.geometry.OwedStore;
import org.lumen.projector.hal.ManualFocus;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

/** The focus motor of the gmpf families and of the Play 6 against a vendor that takes calls, loses them or is gone. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {NamedResources.class, NoVirtualDevices.class})
public final class MotorControllerTest {
    private static final int LEFT = 1, RIGHT = 0;

    private final Application app = RuntimeEnvironment.getApplication();
    /** Every call, with * when the stop was owed on disk at that moment. */
    private final List<String> sent = new ArrayList<>();
    private boolean up = true, keystone, loses;

    private final MotorController.Vendor vendor = new MotorController.Vendor() {
        @Override public boolean ready() { return up; }

        @Override public boolean keystoneRuns() { return keystone; }

        @Override public void send(ManualFocus value) throws Exception {
            sent.add(value + (onDisk() ? "*" : ""));
            if (loses || !up) throw new IOException("lost");
        }
    };

    private boolean onDisk() {
        return app.createDeviceProtectedStorageContext().getSharedPreferences("lumen_geometry", Context.MODE_PRIVATE)
                .getBoolean("focus_moving", false);
    }

    private static void pass(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

    /** The motor in a process that has just started. */
    private MotorController process(Written written, boolean leaves) {
        ReflectionHelpers.setStaticField(OwedStore.class, "sCalls", null);
        return new MotorController(app, new SafeHandler(Looper.getMainLooper(), "motor"), written, leaves, vendor);
    }

    private MotorController gmpf() { return process(Written.BEFORE_THE_START, true); }

    private MotorController play6() { return process(Written.AFTER_THE_START, false); }

    @Before public void resources() { NamedResources.use(R.class); }

    @Test public void theStopIsOwedBeforeTheMotorStartsAndPaidAfterIt() {
        MotorController m = gmpf();
        m.start(LEFT);
        pass(500);
        m.feed();
        pass(600);
        assertThat(m.isMoving()).isTrue();
        m.stop();
        pass(0);
        assertThat(sent).containsExactly("STOCK_LEFT*", "STOP*").inOrder();
        assertThat(m.isIdleConfirmed()).isTrue();
        assertThat(onDisk()).isFalse();
    }

    /** On the Play 6 the disk write held back the first step of every key press. */
    @Test public void onThePlay6TheMotorStartsBeforeTheDiskWrite() {
        MotorController m = play6();
        m.start(RIGHT);
        pass(0);
        assertThat(sent).containsExactly("STOCK_RIGHT");
        assertThat(onDisk()).isTrue();
    }

    @Test public void theOtherWayWaitsForTheStop() {
        MotorController m = gmpf();
        m.start(LEFT);
        m.start(RIGHT);
        pass(0);
        assertThat(sent).containsExactly("STOCK_LEFT*", "STOP*", "STOCK_RIGHT*").inOrder();
    }

    @Test public void aRemoteThatFallsSilentStopsTheMotor() {
        MotorController m = play6();
        m.start(LEFT);
        pass(699);
        assertThat(m.isMoving()).isTrue();
        pass(1);
        assertThat(sent).containsExactly("STOCK_LEFT", "STOP*").inOrder();
        pass(60_000);
        assertThat(sent).hasSize(2);
    }

    @Test public void aStartThatGotLostIsStoppedAtOnce() {
        MotorController m = play6();
        loses = true;
        m.start(LEFT);
        pass(0);
        assertThat(sent).containsExactly("STOCK_LEFT", "STOP*").inOrder();
        loses = false;
        pass(200);
        assertThat(sent).containsExactly("STOCK_LEFT", "STOP*", "STOP*").inOrder();
        assertThat(m.isIdleConfirmed()).isTrue();
    }

    @Test public void nothingStartsOnTopOfALostStop() {
        MotorController m = gmpf();
        m.start(LEFT);
        pass(0);
        loses = true;
        m.stop();
        m.start(RIGHT);
        pass(0);
        assertThat(sent).containsExactly("STOCK_LEFT*", "STOP*", "STOP*").inOrder();
        assertThat(m.isIdleConfirmed()).isFalse();
        loses = false;
        pass(200);
        assertThat(m.isIdleConfirmed()).isTrue();
    }

    @Test public void aVendorThatIsGoneGetsTheStopWithTheNextConnection() {
        MotorController m = gmpf();
        m.start(LEFT);
        pass(0);
        up = false;
        m.stop();
        pass(10_000);
        assertThat(sent).containsExactly("STOCK_LEFT*", "STOP*").inOrder();
        assertThat(m.isMoving()).isFalse();
        assertThat(m.isIdleConfirmed()).isFalse();
        up = true;
        assertThat(m.stopAndWait(1_000)).isTrue();
        assertThat(sent).containsExactly("STOCK_LEFT*", "STOP*", "STOP*").inOrder();
        assertThat(m.isIdleConfirmed()).isTrue();
    }

    @Test public void aMoveOfADeadProcessIsStopped() {
        play6().start(LEFT);
        pass(0);
        sent.clear();
        MotorController next = play6();
        assertThat(next.isMoving()).isFalse();
        next.stop();
        pass(0);
        assertThat(sent).containsExactly("STOP*");
        assertThat(onDisk()).isFalse();
    }

    @Test public void aMoveThatAnOlderVersionLeftIsStoppedToo() {
        SharedPreferences old = app.getSharedPreferences("hal_state", Context.MODE_PRIVATE);
        old.edit().putBoolean("manual_moving", true).commit();
        ReflectionHelpers.setStaticField(OwedStore.class, "sCalls", null);
        MotorController.takeOver(app, old);
        assertThat(MotorController.stopOwed(app)).isTrue();
        assertThat(old.contains("manual_moving")).isFalse();
    }

    /** A stop would cut into an autofocus, so an idle window sends it only to a vendor with a manual mode to leave. */
    @Test public void anIdleWindowLeavesTheManualModeWhereThereIsOne() {
        MotorController z9x = gmpf(), play6 = play6();
        z9x.enter();
        z9x.exit();
        pass(0);
        assertThat(sent).containsExactly("ENTER", "STOP").inOrder();
        sent.clear();
        play6.enter();
        play6.exit();
        pass(0);
        assertThat(sent).containsExactly("ENTER");
        sent.clear();
        z9x.enter();
        z9x.exitForAutofocus();
        pass(0);
        assertThat(sent).containsExactly("ENTER");
    }

    @Test public void noMoveWhileAnAutoKeystoneRuns() {
        MotorController m = gmpf();
        keystone = true;
        m.enter();
        m.start(LEFT);
        pass(0);
        assertThat(sent).isEmpty();
    }
}
