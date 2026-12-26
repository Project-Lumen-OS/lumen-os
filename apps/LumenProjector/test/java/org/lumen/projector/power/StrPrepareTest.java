// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * The deep sleep of a gmpf projector, one after the other, over a vendor and a kernel as a Z9X HB has them (GitHub issue 5): the vendor holds
 * a wake lock from each wake to its own step for the sleep, and the kernel sleeps only while nobody holds one.
 */
public final class StrPrepareTest {
    /** The HB vendor and kernel as the issue's log shows them. */
    static final class Unit implements StrPrepare.Vendor {
        final List<String> log = new ArrayList<>();
        boolean gmpfLock;       // gmpf_wake_lock (native, xgimi.hardware.gmpf-service)
        boolean screen = true;  // DisplayManager 28
        int success;            // /sys/power/suspend_stats/success

        @Override public void vendorSleep() { goToSleep(StrPrepare.MODE_STR, StrPrepare.TYPE_PREPARE); }
        @Override public boolean screenOn() { log.add("DM28=" + screen); return screen; }
        @Override public void setScreen(boolean on) { log.add("DM27(" + on + ")"); screen = on; }

        void goToSleep(int mode, int type) {
            log.add("goToSleep: in_mode=" + mode + ",in_type=" + type);
            if (type == 0) {
                gmpfLock = false;
                log.add("goToSleep: in_type 0  end !!! release_wake_lock:0");
            }
        }

        void wakeUp(int reserve) {
            gmpfLock = true;
            log.add("reserve:" + reserve + ", acquire_wake_lock:0");
            log.add("wakeUp[215] Wait DisplayResumeThread Finished!");
            screen = true;
        }

        /** Android asleep, our wake locks gone: the power HAL's step, then the kernel suspends when nothing holds it. */
        boolean kernelTries() {
            if (gmpfLock) return false;
            goToSleep(2, 1);            // APM_USER_SUSPEND -> gmpf_suspend_start
            success++;
            return true;
        }
    }

    /** Cycles sleeps from a cold boot: Lumen's sleep (with or without the prepare), the kernel, the remote's wake. */
    static Unit replay(int cycles, boolean prepare) throws Exception {
        Unit u = new Unit();
        StrPrepare.Once once = new StrPrepare.Once();
        for (int i = 0; i < cycles; i++) {
            // Z9xStandby "sleep: STR allowed" (onSleepGate), our lamp-off already confirmed
            if (prepare && once.take(true, true, false)) StrPrepare.prepare(u);
            if (u.kernelTries()) u.wakeUp(0);   // the power HAL resumes the vendor on the wake
            once.woke();
        }
        return u;
    }

    @Test void withoutItOnlyTheFirstSleepReachesTheSuspend() throws Exception {
        Unit old = replay(3, false);
        assertWithMessage("sleeps").that(old.success).isEqualTo(1);
        assertWithMessage("the wake lock of the vendor").that(old.gmpfLock).isTrue();
    }

    /** And the vendor hears nothing that the stock does not send. */
    @Test void withItEverySleepDoes() throws Exception {
        Unit u = replay(3, true);
        assertWithMessage("sleeps").that(u.success).isEqualTo(3);
        int sleeps = 0, releases = 0;
        for (String l : u.log) {
            if (l.equals("goToSleep: in_mode=0,in_type=0")) sleeps++;
            if (l.startsWith("goToSleep: in_type 0  end !!! release_wake_lock")) releases++;
            assertWithMessage("only stock vendor values sent: " + l)
                    .that(!l.startsWith("goToSleep") || l.contains("in_mode=0,in_type=0")
                    || l.contains("in_mode=2,in_type=1") || l.contains("in_type 0  end")).isTrue();
        }
        assertWithMessage("steps of the vendor").that(sleeps).isEqualTo(3);
        assertWithMessage("releases of its wake lock").that(releases).isEqualTo(3);
    }

    /** A light that is off already is left alone. */
    @Test void theLightGoesOffAfterTheVendorsStep() throws Exception {
        Unit p = new Unit();
        StrPrepare.prepare(p);
        assertWithMessage("prepare order " + p.log)
                .that(p.log.size() == 4 && p.log.get(0).equals("goToSleep: in_mode=0,in_type=0")
                && p.log.get(2).equals("DM28=true") && p.log.get(3).equals("DM27(false)")).isTrue();
        Unit off = new Unit();
        off.screen = false;
        StrPrepare.prepare(off);
        assertWithMessage("light already off: no 27 " + off.log).that(!off.log.contains("DM27(false)")).isTrue();
    }

    /** Not awake, not while something keeps the projector awake, and again when it did not go out. */
    @Test void itGoesOutOnceForEachSleep() {
        StrPrepare.Once o = new StrPrepare.Once();
        assertWithMessage("awake: nothing").that(o.take(false, true, false)).isFalse();
        assertWithMessage("STR blocked: nothing").that(o.take(true, false, false)).isFalse();
        assertWithMessage("our lamp-off still running: nothing").that(o.take(true, true, true)).isFalse();
        assertWithMessage("nothing has gone out yet").that(o.sent()).isFalse();
        assertWithMessage("asleep, STR allowed: sent").that(o.take(true, true, false)).isTrue();
        assertWithMessage("it has gone out").that(o.sent()).isTrue();
        assertWithMessage("second chance of the same sleep: nothing").that(o.take(true, true, false)).isFalse();
        o.failed();
        assertWithMessage("after a failed send: sent again").that(o.take(true, true, false)).isTrue();
        o.woke();
        assertWithMessage("next sleep: sent").that(o.take(true, true, false)).isTrue();
    }

    /** The end of the screen then sends it only when it did not go out. */
    @Test void aSleepOfLumenSendsItBefore() {
        StrPrepare.Once b = new StrPrepare.Once();
        assertWithMessage("before the sleep, STR blocked: nothing").that(b.takeBefore(false, false)).isFalse();
        assertWithMessage("before the sleep, our lamp-off running: nothing").that(b.takeBefore(true, true)).isFalse();
        assertWithMessage("before the sleep, STR allowed: sent").that(b.takeBefore(true, false)).isTrue();
        assertWithMessage("SCREEN_OFF of that sleep: not again").that(b.take(true, true, false)).isFalse();
        b.failed();
        assertWithMessage("before-sleep send failed (HAL not connected): SCREEN_OFF sends it").that(b.take(true, true, false)).isTrue();
        b.woke();
        assertWithMessage("next sleep: before the sleep again").that(b.takeBefore(true, false)).isTrue();
    }
}
