// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

import org.lumen.cec.CecWakeFlag;
import org.lumen.projector.Hal;

/**
 * The vendor wake flag of the gmpf families (Z9X and the RS 20 line: HIDL IGmpf 645 / 646; Z9X HB: AIDL GmTvManager
 * 53 / 52), the stock calls of newsettings SignalRepository (isDeviceAutoStart, setDeviceAutoStart, setCEC) through
 * GmDeviceManager.getCecWakeUpState / setCecWakeUp. The vendor HDMI-CEC HAL drops a received {@code <Standby>} while it
 * is off (HB xgimi_hdmi_cec.mt5873.so gmTvEvent, Z9X cec-service.xgimi "CEC_MESSAGE_STANDBY, wake up state false,
 * return"), and libporting PlatformSys::setCecWakeUp sets the CEC bit of the PM wakeup config (MI_PM_SetAttr) at once.
 * Called by lumen-cec CecSettings on the caller's thread (never the main thread), not queued behind the HAL thread's
 * tasks; throws when the HAL is not connected (CecWakeFlag retries or logs).
 */
public final class GmpfCecWake implements CecWakeFlag.Vendor {
    public static final GmpfCecWake INSTANCE = new GmpfCecWake();

    private GmpfCecWake() {}

    @Override public boolean read() throws Exception {
        return Hal.readNow((g, g2) -> g.getCecWakeUp());
    }

    @Override public void write(boolean on) throws Exception {
        Hal.readNow((g, g2) -> {
            g.setCecWakeUp(on);
            return null;
        });
    }

    /**
     * Stock getWakeUpSource (IGmpf 639 / GmTvManager 58): Gmhal_TvCtrl, Msrv_Tv_Control and DevicePm pass it through
     * unchanged from libporting PlatformSys::getWakeupSource, the hex id in /sys/mtk_pm/wakeup_reason/id (the
     * wakeup-source node's id of the dtbo: cec0 = 4 on G0082, the RS 20 line and G0130).
     */
    @Override public Integer wakeSource() throws Exception {
        return Hal.readNow((g, g2) -> g.getWakeUpSource());
    }
}
