// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;

import org.lumen.cec.CecDriver;
import org.lumen.cec.CecRow;
import org.lumen.cec.CecWakeFlag;
import org.lumen.projector.cec.CecSettings;

import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * The X50 family driver of the shared HDMI-CEC page (apps/core/lumen-cec): the three rows of the stock page
 * signal_setting_control_cec (dianapro, dianamax, athena35ultramax) with their stock tips as notes, in stock order:
 * <ul>
 *   <li>CEC control (signal_control_cec): {@link CecSequences#master}, read = HdmiControlManager getHdmiCecEnabled.</li>
 *   <li>Turn on with an HDMI device (signal_auto_startup): {@link CecSequences#wake}, read = TV 53 as stock
 *       ({@link CecSequences#wakeRead}); nothing is written at a start (stock never does).</li>
 *   <li>Switch to a device when it turns on (signal_one_key_to_play): the page's own row, the HDMI app's
 *       cec_one_touch_play. Stock writes persist.vendor.xgimi.onetouchplay.enable for its XRMService, which is not on a
 *       Lumen image; org.lumen.tvinput switches to the device instead, so its switch is the one shown.</li>
 * </ul>
 * No row greys out while HDMI-CEC is off (stock does not either); the stock setters couple the two power switches.
 * Runs on the menu's HAL thread (X50Menu.halThread). The same TV 52 / 53 is the vendor flag of lumen-cec's power-off
 * hold ({@link #vendorWake}, CecVendorWake.Writer.PAGE): a power off keeps its value and writes it off (no HDMI-CEC
 * cold start; stock has no such step), the next start writes the kept value back.
 */
public final class X50Cec implements CecDriver {
    private static final Set<CecRow> ROWS = EnumSet.of(CecRow.MASTER, CecRow.MASTER_NOTE, CecRow.WAKE, CecRow.WAKE_NOTE,
            CecRow.SWITCH);

    private final Executor worker;
    private final CecHal hal = new Gmpf();

    public X50Cec(Executor worker) {
        this.worker = worker;
    }

    @Override public Set<CecRow> rows() { return ROWS; }

    @Override public Executor worker() { return worker; }

    @Override public void install(Context app) { }

    @Override public Boolean masterOn(Context c) { return CecSettings.masterOn(c); }

    @Override public boolean setMaster(Context c, boolean on) { return CecSequences.master(hal, framework(c), on); }

    @Override public Boolean wakeOn(Context c) { return CecSequences.wakeRead(hal); }

    @Override public boolean setWake(Context c, boolean on) { return CecSequences.wake(hal, framework(c), on); }

    @Override public void afterRead(Context c) { }

    @Override public boolean rowsNeedMaster() { return false; }

    /** lumen-cec CecVendorWake (App start): the flag the wake row reads and writes (CecSequences.vendor). */
    public static CecWakeFlag.Vendor vendorWake() {
        return CecSequences.vendor(new Gmpf());
    }

    private static CecSequences.Framework framework(Context c) {
        return new CecSequences.Framework() {
            @Override public boolean cecSet(boolean on) { return CecSettings.setMaster(c, on); }
            @Override public boolean sendStandbySet(boolean on) { return CecSettings.setSendStandby(c, on); }
            @Override public boolean wakeOnPlaySet(boolean on) { return CecSettings.setWake(c, on); }
        };
    }
}
