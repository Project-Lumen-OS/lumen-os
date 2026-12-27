// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import static com.google.common.truth.Truth.assertThat;
import static org.lumen.projector.cec.CecVendorWake.Writer.PAGE;

import java.time.Duration;

import org.junit.Before;
import org.junit.Test;
import org.lumen.testkit.AppProcess;
import org.robolectric.shadows.ShadowSystemClock;

/** Whether an HDMI device turned the projector on, from the sleep to the first key. */
public final class HdmiWakeTest extends CecSession {
    @Before public void running() { start(PAGE); }

    /** Android sleeps, the chip with it for {@code suspendedMs}, and wakes. */
    private void sleep(long suspendedMs) {
        HdmiWake.onScreenOff();
        run(3_000);
        ShadowSystemClock.simulateDeepSleep(Duration.ofMillis(suspendedMs));
        HdmiWake.onScreenOn();
        AppProcess.settle();
    }

    @Test public void theVendorNamesTheHdmiDevice() {
        vendor.source = 4;
        sleep(60_000);
        assertThat(HdmiWake.active()).isTrue();
        run(1_000);
        HdmiWake.onUserKey();
        assertThat(HdmiWake.active()).isFalse();
    }

    @Test public void anotherSourceIsTheUser() {
        vendor.source = 0x2C;
        sleep(60_000);
        assertThat(HdmiWake.active()).isFalse();
        vendor.source = null;
        sleep(60_000);
        assertThat(HdmiWake.active()).isFalse();
        vendor.up = false;
        sleep(60_000);
        assertThat(HdmiWake.active()).isFalse();
    }

    @Test public void withoutASuspendTheVendorNamesAnEarlierWake() {
        vendor.source = 4;
        sleep(0);
        assertThat(HdmiWake.active()).isFalse();
    }

    /** The vendor's answer comes when the light is off again: it is about the wake before, and the next one is the user's. */
    @Test public void aLateAnswerIsNotAboutTheNextWake() {
        vendor.source = 4;
        HdmiWake.onScreenOff();
        run(3_000);
        ShadowSystemClock.simulateDeepSleep(Duration.ofMinutes(1));
        HdmiWake.onScreenOn();
        ShadowSystemClock.advanceBy(Duration.ofMillis(500));
        HdmiWake.onDark();
        AppProcess.settle();
        assertThat(HdmiWake.active()).isFalse();
    }

    @Test public void theNextDarkEndsIt() {
        vendor.source = 4;
        sleep(60_000);
        vendor.source = 1;
        sleep(60_000);
        assertThat(HdmiWake.active()).isFalse();
        HdmiWake.by("PS5");
        assertThat(HdmiWake.active()).isTrue();
        HdmiWake.onDark();
        assertThat(HdmiWake.active()).isFalse();
    }
}
