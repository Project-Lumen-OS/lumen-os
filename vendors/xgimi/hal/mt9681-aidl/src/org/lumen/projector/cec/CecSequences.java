// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import org.lumen.cec.CecWakeFlag;
import org.lumen.projector.hal.HdmiGmpf;

/**
 * The stock HDMI-CEC switches (plain Java, host-tested by Mt9681CecTest), exactly as stock newsettings
 * signal/SignalRepository sends them on every tree of the family (dianapro, dianamax, athena35ultramax: node
 * signal_setting_control_cec). Its framework calls go through XgimiService GimiCommonService to HdmiControlManager; Lumen
 * makes the same HdmiControlManager calls itself ({@link Framework}). Worker thread only. A step that fails does not stop
 * the next one (stock simpleCatch); the result is false then, and the page reads every value back.
 */
final class CecSequences {
    private CecSequences() {}

    /** The framework side: HdmiControlManager on the device (lumen-cec CecSettings), a log in the tests. */
    interface Framework {
        /** setHdmiCecEnabled (stock SignalManager.setCecSwitch -> GimiCommonService.setHdmiCecControlEnabled). */
        boolean cecSet(boolean on);

        /** setTvSendStandbyOnSleep (stock GimiCommonService.setHdmiCecAutoDeviceOffEnabled). */
        boolean sendStandbySet(boolean on);

        /** setTvWakeOnOneTouchPlay (stock GimiCommonService.setHdmiCecAutoWakeupEnabled). */
        boolean wakeOnPlaySet(boolean on);
    }

    /**
     * Node signal_control_cec, stock setCEC(z): HDMI-CEC z; off also turns the wake by HDMI devices off: TV 52
     * setCecWakeUp(false), then setHdmiAutoDeviceOffEnabled(false) = send standby off, wake on play off.
     */
    static boolean master(HdmiGmpf h, Framework f, boolean on) {
        boolean ok = f.cecSet(on);
        if (!on) {
            ok &= wakeUpSet(h, false);
            ok &= f.sendStandbySet(false);
            ok &= f.wakeOnPlaySet(false);
        }
        return ok;
    }

    /**
     * Node signal_auto_startup, stock setDeviceAutoStart(z): TV 52 setCecWakeUp(z), setHdmiAutoDeviceOffEnabled(z) =
     * send standby z and wake on play z, then on also HDMI-CEC on.
     */
    static boolean wake(HdmiGmpf h, Framework f, boolean on) {
        boolean ok = wakeUpSet(h, on);
        ok &= f.sendStandbySet(on);
        ok &= f.wakeOnPlaySet(on);
        if (on) ok &= f.cecSet(true);
        return ok;
    }

    /**
     * The switch's state as stock shows it (SignalRepository.isDeviceAutoStart = TV 53 getCecWakeUpState); null = no
     * answer. Stock never writes the framework halves outside the two setters, not at a start either.
     */
    static Boolean wakeRead(HdmiGmpf h) {
        try {
            return h.cecWakeUp();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * The same flag for lumen-cec's power-off hold (CecVendorWake.Writer.PAGE; stock has no such step): read =
     * TV 53, write = TV 52, nothing else, and TV 58 for who woke the projector. A failed call throws (the start step retries).
     */
    static CecWakeFlag.Vendor vendor(HdmiGmpf h) {
        return new CecWakeFlag.Vendor() {
            @Override public boolean read() throws Exception { return h.cecWakeUp(); }
            @Override public void write(boolean on) throws Exception { h.cecWakeUpSet(on); }
            @Override public Integer wakeSource() throws Exception { return h.wakeUpSource(); }
        };
    }

    /** TV 52; its boolean is not a result (stock ignores it, the page reads 53 back): only a failed call counts. */
    private static boolean wakeUpSet(HdmiGmpf h, boolean on) {
        try {
            h.cecWakeUpSet(on);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
