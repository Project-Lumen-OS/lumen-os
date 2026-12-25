// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static com.google.common.truth.Truth.assertThat;

import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.lumen.projector.SafeHandler;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowPowerManager;
import org.robolectric.util.ReflectionHelpers;

/** Sleep, power off and restart: one at a time, black first where there is a curtain, and a way back when one fails. */
@Config(shadows = PowerActionsTest.System.class)
public final class PowerActionsTest extends Projector {
    /** Android's shutdown and restart. */
    @Implements(PowerManager.class)
    public static class System extends ShadowPowerManager {
        static final List<String> CALLS = Collections.synchronizedList(new ArrayList<>());
        static boolean refuses;

        @Implementation
        protected void shutdown(boolean confirm, String reason, boolean wait) { call("shutdown " + reason + (confirm || wait ? " asks" : "")); }

        @Implementation
        protected void reboot(String reason) { call("reboot " + reason); }

        private static void call(String what) {
            if (refuses) throw new SecurityException(what);
            CALLS.add(what);
        }
    }

    @Before
    public void system() {
        System.CALLS.clear();
        System.refuses = false;
        ReflectionHelpers.setStaticField(PowerActions.class, "sHaltInFlight", false);
    }

    /** The thread that asks Android to shut down has done its work. */
    private static void halted() {
        SafeHandler worker = ReflectionHelpers.getStaticField(PowerActions.class, "sWorker");
        Looper looper = worker.getLooper();
        assertThat(looper.getThread()).isInstanceOf(HandlerThread.class);
        Shadows.shadowOf(looper).idle();
    }

    @Test
    public void theSleepBeginsWhenThePictureIsBlack() {
        path.curtain = true;
        PowerActions.sleep("power key");
        assertThat(did).containsExactly("black");
        pass(400);
        assertThat(did).containsExactly("black", "sleep: power key").inOrder();
    }

    @Test
    public void withoutACurtainTheSleepBeginsAtOnce() {
        PowerActions.sleep("power key");
        assertThat(did).containsExactly("sleep: power key");
    }

    @Test
    public void oneActionAtATime() {
        PowerActions.sleep("power key");
        PowerActions.sleep("power key");
        PowerActions.sleepNow("sleep timer");
        PowerActions.powerOff("power menu");
        PowerActions.restart("power menu");
        pass(1_000);
        assertThat(did).containsExactly("sleep: power key");
        screenOff();
        screenOn();
        assertThat(PowerActions.isBusy()).isFalse();
    }

    @Test
    public void aSleepThatNeverCameFreesTheKeyAndGivesThePictureBack() {
        path.curtain = path.fadeLost = true;
        PowerActions.sleep("power key");
        pass(5_000);
        assertThat(PowerActions.isBusy()).isTrue();
        pass(1_000);
        assertThat(PowerActions.isBusy()).isFalse();
        assertThat(did).containsExactly("black", "picture back").inOrder();
    }

    @Test
    public void anAndroidThatStaysAwakeAfterGoToSleepIsNoticed() {
        PowerActions.sleep("power key");
        PowerActions.sleepSent(() -> did.add("still awake"));
        pass(2_000);
        assertThat(did).contains("still awake");
        assertThat(PowerActions.isBusy()).isFalse();
        did.clear();
        PowerActions.sleepSent(() -> did.add("still awake"));
        screenOff();
        pass(2_000);
        assertThat(did).isEmpty();
    }

    @Test
    public void powerOffIsAndroidsShutdownAfterTheFamilysMark() {
        path.curtain = true;
        PowerActions.powerOff("power menu");
        assertThat(did).containsExactly("black with the mark");
        pass(400);
        halted();
        assertThat(did).containsExactly("black with the mark", "mark off").inOrder();
        assertThat(System.CALLS).containsExactly("shutdown userrequested");
        pass(200_000);
        assertThat(PowerActions.isBusy()).isTrue();
    }

    @Test
    public void restartIsAndroidsReboot() {
        PowerActions.restart("power menu");
        halted();
        assertThat(did).containsExactly("mark restart");
        assertThat(System.CALLS).containsExactly("reboot userrequested");
    }

    @Test
    public void aShutdownThatAndroidRefusesGivesEverythingBack() {
        System.refuses = true;
        PowerActions.powerOff("power menu");
        halted();
        pass(0);
        assertThat(did).containsExactly("mark off", "mark back", "picture back", "toast lumen_m_toast_failed").inOrder();
        assertThat(PowerActions.isBusy()).isFalse();
    }
}
