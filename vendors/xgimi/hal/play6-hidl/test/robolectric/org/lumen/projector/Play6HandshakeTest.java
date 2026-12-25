// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.play6.VendorStart;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowProcess;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;

/**
 * The first calls of a boot on the Play 6. Its vendor turns the projector off when they do not come, so they wait for nothing of the app, and
 * their order is that of the stock. No call of the focus, the keystone or the light is among them.
 */
@RunWith(RobolectricTestRunner.class)
@Config(shadows = {FakeHwBinder.class, FakeHwParcel.class})
public final class Play6HandshakeTest {
    private final Context app = RuntimeEnvironment.getApplication();

    @Before public void aBoot() {
        ShadowProcess.setPid(4321);
        ShadowSystemProperties.override("init.svc.bootanim", "stopped");
        Vendor.reset();
    }

    /** The process starts and says what it has to say. Its waits pass at once. */
    private void start() throws Exception {
        ReflectionHelpers.setStaticField(Class.forName("org.lumen.play6.BootHandshake"), "started", false);
        Vendor.began();
        VendorStart.run(app);
        for (Thread t : Thread.getAllStackTraces().keySet()) if ("lumen-boot".equals(t.getName())) t.join(60_000);
    }

    @Test public void theSixCallsComeInTheOrderOfTheStock() throws Exception {
        start();
        assertThat(Vendor.calls()).containsExactly("0 391(1)", "0 237(0)", "0 395(2)", "0 237(1)", "0 394()").inOrder();
    }

    @Test public void theSecondHalfWaitsForTheEndOfTheBootAnimation() throws Exception {
        ShadowSystemProperties.override("init.svc.bootanim", "running");
        Vendor.during("237(0)", () -> {
            ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(20));
            ShadowSystemProperties.override("init.svc.bootanim", "stopped");
        });
        start();
        assertThat(Vendor.calls()).containsExactly("0 391(1)", "0 237(0)", "20000 395(2)", "20000 237(1)", "20000 394()").inOrder();
    }

    @Test public void anAnimationThatNeverEndsHoldsItForThreeMinutes() throws Exception {
        ShadowSystemProperties.override("init.svc.bootanim", "running");
        start();
        assertThat(Vendor.calls()).containsExactly("0 391(1)", "0 237(0)", "180000 395(2)", "180000 237(1)", "180000 394()").inOrder();
    }

    /** The two calls that begin and end the boot of the vendor are sent once for each boot, whatever happens to the app. */
    @Test public void aProcessThatStartsAgainRepeatsNothing() throws Exception {
        start();
        Vendor.calls();
        start();
        assertThat(Vendor.calls()).containsExactly("0 394()");
    }

    @Test public void aCallThatGotLostIsSentAgainAndOneWithABadAnswerIsNot() throws Exception {
        Vendor.lose("391(1)", 2);
        Vendor.refuse("237(0)");
        start();
        assertThat(Vendor.calls()).containsExactly("0 391(1) lost", "500 391(1) lost", "1000 391(1)", "1000 237(0) refused", "1000 395(2)", "1000 237(1)", "1000 394()").inOrder();
    }

    @Test public void aCallThatNeverArrivesIsTriedInTheNextProcess() throws Exception {
        Vendor.lose("237(0)", 5);
        start();
        assertThat(Vendor.calls()).containsAtLeast("0 391(1)", "2500 395(2)", "2500 237(1)").inOrder();
        start();
        assertThat(Vendor.calls()).containsExactly("0 391(1)", "0 237(0)", "0 394()").inOrder();
    }

    @Test public void withoutAVendorItGivesUpAfterTwoMinutes() throws Exception {
        Vendor.up = false;
        long before = android.os.SystemClock.uptimeMillis();
        start();
        assertThat(android.os.SystemClock.uptimeMillis() - before).isIn(com.google.common.collect.Range.closed(120_000L, 121_000L));
        assertThat(Vendor.CALLS).isEmpty();
    }
}
