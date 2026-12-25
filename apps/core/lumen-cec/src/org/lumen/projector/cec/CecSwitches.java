// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import android.content.Context;

import org.lumen.cec.CecDriver;
import org.lumen.cec.CecRow;

import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.Executor;

/**
 * The HDMI-CEC page of the projectors whose vendor flag follows the two switches of Android ({@link CecVendorWake.Writer#SWITCHES}:
 * the Z9X, the RS 20 line, the Z9X HB, the Play 6): every row but the two notes of the MT9681 projectors.
 */
public final class CecSwitches implements CecDriver {
    private static final Set<CecRow> ROWS = EnumSet.complementOf(EnumSet.of(CecRow.MASTER_NOTE, CecRow.WAKE_NOTE));

    @Override public Set<CecRow> rows() { return ROWS; }

    @Override public Executor worker() { return CecVendorWake.worker()::post; }

    @Override public Boolean masterOn(Context c) { return CecSettings.masterOn(c); }

    @Override public boolean setMaster(Context c, boolean on) { return CecSettings.setMaster(c, on); }

    @Override public Boolean wakeOn(Context c) { return CecSettings.wakeOn(c); }

    @Override public boolean setWake(Context c, boolean on) { return CecSettings.setWake(c, on); }

    @Override public boolean rowsNeedMaster() { return true; }
}
