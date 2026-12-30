// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.robolectric.Shadows.shadowOf;

import android.content.BroadcastReceiver;
import android.content.Intent;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.Test;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowSystemProperties;

/** The way down of the power: Android waits until the vendor has stopped its parts, and the vendor hears whether it is a restart. */
public final class VendorHaltTest extends Projector {
    /** What Android calls last on its way down. */
    private BroadcastReceiver installed(VendorHalt.Vendor vendor) { return installed(vendor, true); }

    private BroadcastReceiver installed(VendorHalt.Vendor vendor, boolean restarts) {
        VendorHalt.install(app, vendor, restarts);
        List<BroadcastReceiver> down = new ArrayList<>();
        for (ShadowApplication.Wrapper w : shadowOf(app).getRegisteredReceivers()) {
            if (!w.intentFilter.hasAction(Intent.ACTION_SHUTDOWN) || w.intentFilter.getPriority() >= 0) continue;
            assertWithMessage("on a thread of its own").that(w.scheduler).isNotNull();
            down.add(w.broadcastReceiver);
        }
        return down.get(down.size() - 1);
    }

    @Test public void theVendorHearsWhetherItIsARestart() {
        List<Boolean> restarts = new ArrayList<>();
        BroadcastReceiver down = installed((restart, answer) -> {
            restarts.add(restart);
            answer.done(null);
        });
        for (String requested : new String[] {"0userrequested", "1", "1recovery-update", "0", ""}) {
            ShadowSystemProperties.override("sys.shutdown.requested", requested);
            down.onReceive(app, new Intent(Intent.ACTION_SHUTDOWN));
        }
        assertThat(restarts).containsExactly(false, true, true, false, false).inOrder();
        down.onReceive(app, new Intent(Intent.ACTION_SCREEN_OFF));
        assertThat(restarts).hasSize(5);
    }

    /** The MT9681 projectors: their kernel may fall when the vendor switches the USB hub off right before a restart. */
    @Test public void aVendorOfPowerOffsAloneDoesNotHearOfARestart() {
        List<Boolean> told = new ArrayList<>();
        BroadcastReceiver down = installed((restart, answer) -> {
            told.add(restart);
            answer.done(null);
        }, false);
        for (String requested : new String[] {"1userrequested", "1lumen-ota", "1", "0userrequested"}) {
            ShadowSystemProperties.override("sys.shutdown.requested", requested);
            down.onReceive(app, new Intent(Intent.ACTION_SHUTDOWN));
        }
        assertThat(told).containsExactly(false);
    }

    @Test public void thePowerStaysOnUntilTheVendorHasAnswered() {
        AtomicBoolean stopped = new AtomicBoolean();
        BroadcastReceiver down = installed((restart, answer) -> new Thread(() -> {
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                return;                                                          // the test sees that nothing has stopped
            }
            stopped.set(true);
            answer.done("a fault is an answer too");
        }).start());
        down.onReceive(app, new Intent(Intent.ACTION_SHUTDOWN));
        assertThat(stopped.get()).isTrue();
    }
}
