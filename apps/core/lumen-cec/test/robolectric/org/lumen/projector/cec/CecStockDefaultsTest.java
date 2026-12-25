// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import static com.google.common.truth.Truth.assertThat;
import static org.lumen.testkit.FakeCec.CEC;
import static org.lumen.testkit.FakeCec.STANDBY;
import static org.lumen.testkit.FakeCec.SWITCH;
import static org.lumen.testkit.FakeCec.WAKE;

import org.junit.Test;
import org.lumen.cec.CecDefaults;
import org.lumen.cec.CecRow;
import org.lumen.cec.CecSetting;

/** The steps that a unit runs once after an update, over the service of Android and the app's own preferences. */
public final class CecStockDefaultsTest extends CecSession {
    private static CecDefaults table(String lines) {
        StringBuilder b = new StringBuilder();
        for (CecSetting s : CecSetting.values()) b.append("default ").append(s.key).append(s.writable() ? " 0\n" : " x\n");
        return CecDefaults.parse(b + "owner tv_send_standby_on_sleep 1\nowner tv_wake_on_one_touch_play 1\n" + lines);
    }

    private void update(String lines) { CecStockDefaults.applyOnce(app, table(lines), "unit"); }

    @Test public void everySwitchGoesOnOnce() {
        for (String s : new String[] {CEC, WAKE, STANDBY, SWITCH}) cec.settings.put(s, 0);
        CecSettings.setAvrOn(app, false);
        update("");
        for (String s : new String[] {CEC, WAKE, STANDBY, SWITCH}) assertThat(cec.on(s)).isTrue();
        assertThat(CecSettings.avrOn(app)).isTrue();
        cec.settings.put(WAKE, 0);
        update("");
        assertThat(cec.on(WAKE)).isFalse();
    }

    @Test public void theDevicesStayOnAgainOnce() {
        update("stock_again tv_send_standby_on_sleep 1\n");
        assertThat(cec.on(STANDBY)).isFalse();
        cec.settings.put(STANDBY, 1);
        update("stock_again tv_send_standby_on_sleep 1\n");
        assertThat(cec.on(STANDBY)).isTrue();
    }

    @Test public void aSwitchOfTheUserIsNotReset() {
        CecSettings.prefs(app).edit().putBoolean(CecStockDefaults.K_ALL_ON, true).commit();
        CecSettings.setUserChose(app, CecRow.WAKE);
        update("reset unit tv_wake_on_one_touch_play\n");
        assertThat(cec.on(WAKE)).isTrue();
    }

    @Test public void aResetDropsWhatAPowerOffHolds() {
        CecSettings.prefs(app).edit().putBoolean(CecStockDefaults.K_ALL_ON, true).commit();
        cec.settings.put(WAKE, 0);
        CecVendorWake.holdSwitch(app, true);
        update("reset unit tv_wake_on_one_touch_play\n");
        assertThat(CecVendorWake.switchHeld(app)).isFalse();
        assertThat(cec.on(WAKE)).isFalse();
    }

    @Test public void withoutTheServiceItWaitsForTheNextStart() {
        cec.up = false;
        update("reset unit tv_wake_on_one_touch_play\n");
        cec.up = true;
        CecSettings.prefs(app).edit().putBoolean(CecStockDefaults.K_ALL_ON, true).commit();
        update("reset unit tv_wake_on_one_touch_play\n");
        assertThat(cec.on(WAKE)).isFalse();
    }
}
