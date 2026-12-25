// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.lumen.testkit.FakeCec.CEC;
import static org.lumen.testkit.FakeCec.STANDBY;
import static org.lumen.testkit.FakeCec.WAKE;

import android.app.Application;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.cec.CecWakeFlag;
import org.lumen.projector.hal.FakeVendor;
import org.lumen.projector.hal.FakeVendor.Stock;
import org.lumen.testkit.FakeCec;
import org.lumen.testkit.WordParcel;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemProperties;

/** The two switches of the HDMI-CEC page on an MT9681 projector: the flag of the vendor and the settings of Android, set together as the stock sets them. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {FakeVendor.class, WordParcel.class})
public final class Mt9681CecTest {
    private static final String FLAG = "setCecWakeUp", READ = "getCecWakeUpState";

    private final Application app = RuntimeEnvironment.getApplication();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final FakeCec android = new FakeCec(app);
    private Mt9681Cec cec;

    @Before public void aProjector() {
        ShadowSystemProperties.override("ro.boot.xgimi.modelname", "G0111");
        FakeVendor.start(Stock.X50_V1338);
        FakeVendor.isWilling();
        cec = new Mt9681Cec(worker);
        for (String s : new String[] {CEC, STANDBY, WAKE}) android.settings.put(s, 0);
    }

    @After public void over() {
        worker.shutdownNow();
        FakeVendor.gone();
    }

    /** The vendor takes no call of the main thread. */
    private <T> T away(Callable<T> work) throws Exception { return worker.submit(work).get(); }

    @Test public void turnOnWithADeviceIsOneSwitchForFourSettings() throws Exception {
        assertThat(away(() -> cec.setWake(app, true))).isTrue();
        assertThat(FakeVendor.asked()).containsExactly(FLAG + " 1");
        assertThat(android.taken()).containsExactly(STANDBY + "=1", WAKE + "=1", CEC + "=1").inOrder();
        assertThat(away(() -> cec.setWake(app, false))).isTrue();
        assertThat(FakeVendor.asked()).containsExactly(FLAG + " 0");
        assertWithMessage("HDMI-CEC itself stays").that(android.taken()).containsExactly(STANDBY + "=0", WAKE + "=0").inOrder();
    }

    @Test public void withoutHdmiCecNothingMayWakeTheProjector() throws Exception {
        assertThat(away(() -> cec.setMaster(app, true))).isTrue();
        assertThat(FakeVendor.asked()).isEmpty();
        assertThat(android.taken()).containsExactly(CEC + "=1");
        assertThat(away(() -> cec.setMaster(app, false))).isTrue();
        assertThat(FakeVendor.asked()).containsExactly(FLAG + " 0");
        assertThat(android.taken()).containsExactly(CEC + "=0", STANDBY + "=0", WAKE + "=0").inOrder();
    }

    /** One that fails does not hold up the others, and the page hears of it. */
    @Test public void aStepThatFailsStopsNone() throws Exception {
        FakeVendor.loses(FLAG, true);
        assertThat(away(() -> cec.setWake(app, true))).isFalse();
        assertThat(android.taken()).hasSize(3);
        assertThat(away(() -> cec.setMaster(app, false))).isFalse();
        assertThat(android.taken()).hasSize(3);
        FakeVendor.loses(FLAG, false);
        FakeVendor.answers(FLAG, 0);
        assertWithMessage("the stock does not look at its answer either").that(away(() -> cec.setWake(app, true))).isTrue();
        android.writable = false;
        FakeVendor.asked();
        assertThat(away(() -> cec.setWake(app, true))).isFalse();
        assertThat(FakeVendor.asked()).containsExactly(FLAG + " 1");
    }

    /** As the stock: the switch is the flag of the vendor, whatever Android has, and looking at it changes nothing. */
    @Test public void theSwitchShowsTheFlagOfTheVendor() throws Exception {
        for (int flag : new int[] {1, 0}) {
            for (String s : new String[] {STANDBY, WAKE}) android.settings.put(s, 1 - flag);
            FakeVendor.answers(READ, flag);
            assertThat(away(() -> cec.wakeOn(app))).isEqualTo(flag == 1);
        }
        FakeVendor.loses(READ, true);
        assertWithMessage("not known is not off").that(away(() -> cec.wakeOn(app))).isNull();
        assertThat(android.taken()).isEmpty();
        assertThat(FakeVendor.asked()).containsExactly(READ, READ, READ);
    }

    /** What the power off holds back and gives back, and what ended a sleep. */
    @Test public void thePowerOffHasOnlyTheFlag() throws Exception {
        CecWakeFlag.Vendor flag = Mt9681Cec.vendorWake();
        FakeVendor.answers(READ, 1);
        FakeVendor.answers("getWakeUpSource", 4);
        assertThat(away(flag::read)).isTrue();
        away(() -> {
            flag.write(false);
            return null;
        });
        assertThat(away(flag::wakeSource)).isEqualTo(4);
        assertThat(FakeVendor.asked()).containsExactly(READ, FLAG + " 0", "getWakeUpSource").inOrder();
        assertThat(android.taken()).isEmpty();
    }
}
