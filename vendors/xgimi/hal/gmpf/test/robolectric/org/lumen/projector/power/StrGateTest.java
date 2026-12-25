// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import static com.google.common.truth.Truth.assertThat;

import android.app.Application;
import android.content.Intent;
import android.os.SystemClock;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.shadows.ShadowSystemProperties;

/** What keeps a gmpf projector out of the deep sleep, in its order, with the properties of the Z9X HB image, and what the user hears of it. */
@RunWith(RobolectricTestRunner.class)
public final class StrGateTest {
    private static final String USB = "android.hardware.usb.action.USB_STATE", CONFIG = "persist.sys.usb.config", OTA = "sys.lumen.ota";

    private final Application app = RuntimeEnvironment.getApplication();

    @Before public void theImageOfTheZ9xHb() throws Exception {
        for (String line : Files.readAllLines(Path.of(System.getProperty("lumen.gsi"), "devices/g0130/image/hb_lumen_prop.txt"))) {
            int eq = line.indexOf('=');
            if (eq > 0 && !line.startsWith("#")) ShadowSystemProperties.override(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
        }
        for (String none : new String[] {"sys.usb.config", CONFIG, OTA}) ShadowSystemProperties.override(none, "");
        UpdateBusy.tell(false);
        cable(false, false);
    }

    @After public void theUpdateIsOver() { UpdateBusy.tell(false); }

    private void cable(boolean in, boolean configured) {
        app.sendStickyBroadcast(new Intent(USB).putExtra("connected", in).putExtra("configured", configured));
    }

    private StrNoticeKind notice() { return StrNoticeRules.kind(StrGate.blocker(app)); }

    @Test public void theImageSleepsDeeply() {
        assertThat(StrGate.blocker(app)).isNull();
        assertThat(notice()).isNull();
        ShadowSystemProperties.override(StrGate.PROP_ALLOW_STR, "");
        assertThat(StrGate.blocker(app)).isNull();
    }

    /** A computer that debugs would lose the projector. */
    @Test public void aComputerOnTheCableKeepsItAwake() {
        cable(true, true);
        assertThat(StrGate.isUsb(StrGate.blocker(app))).isTrue();
        assertThat(notice()).isEqualTo(StrNoticeKind.USB);
        cable(true, false);
        ShadowSystemProperties.override(CONFIG, "adb");
        assertThat(notice()).isEqualTo(StrNoticeKind.USB);
        ShadowSystemProperties.override(CONFIG, "mtp");
        assertThat(StrGate.blocker(app)).isNull();
    }

    @Test public void anUpdateComesBeforeTheCable() {
        cable(true, true);
        UpdateBusy.tell(true);
        assertThat(notice()).isEqualTo(StrNoticeKind.UPDATE);
        UpdateBusy.tell(false);
        ShadowSystemProperties.override(OTA, "pending");
        assertThat(notice()).isEqualTo(StrNoticeKind.UPDATE_CHECK);
    }

    /** The check of an updated system is over a quarter of an hour after the start, whatever became of it. */
    @Test public void theCheckOfAnUpdateDoesNotKeepItAwakeForEver() {
        ShadowSystemProperties.override(OTA, "pending");
        assertThat(notice()).isEqualTo(StrNoticeKind.UPDATE_CHECK);
        ShadowSystemClock.advanceBy(Duration.ofMillis(StrGate.OTA_UNMARKED_MAX_MS + 1 - SystemClock.elapsedRealtime()));
        assertThat(StrGate.blocker(app)).isNull();
    }

    @Test public void theKillSwitchComesFirst() {
        ShadowSystemProperties.override(StrGate.PROP_ALLOW_STR, "0");
        cable(true, true);
        UpdateBusy.tell(true);
        assertThat(notice()).isEqualTo(StrNoticeKind.OFF);
    }

    @Test public void theCableIsNamedOnceForEachConnection() {
        assertThat(StrNoticeRules.usbNoticeDue(StrNoticeKind.USB, false)).isTrue();
        assertThat(StrNoticeRules.usbNoticeDue(StrNoticeKind.USB, true)).isFalse();
        assertThat(StrNoticeRules.usbNoticeDue(StrNoticeKind.UPDATE, false)).isFalse();
        assertThat(StrNoticeRules.usbNoticeDue(null, false)).isFalse();
        assertThat(StrNoticeRules.kind("something else")).isNull();
    }
}
