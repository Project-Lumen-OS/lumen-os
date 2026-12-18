// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.content.Context;
import android.hardware.hdmi.HdmiControlManager;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.hardware.hdmi.HdmiTvClient;
import android.os.SystemClock;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.lumen.core.CecCap;
import org.lumen.moduleapi.CoreProtocol;

/**
 * Core's capability "cec" (Core API 8, CecCap) on the projector app of every family: Android's HdmiControlService as
 * the projector's TV of the bus (HdmiControlManager and its TV client, HDMI_CEC, which the projector app holds on every
 * family). Installed only where the framework runs a CEC TV ({@code getTvClient()} answers): a family without one simply
 * has no capability "cec" and the module hides what needs it. The history is the framework's dump, read and parsed
 * by the family's HDMI layer where the app has one ({@link #history}: the projector app's HdmiCoreCaps over lumen-hdmi
 * CecDump and CecLog), only when a module asks (CecCap keeps it to one read a second); without it {@code history}
 * answers {@code no_history}. No HAL call of Core's own: the vendor CEC HAL has one client, system_server.
 */
public final class CecCaps {
    static final String TAG = "LumenCoreCec";
    /** deviceSelect answers through a callback: wait this long for it. */
    static final long SELECT_MS = 5_000L;
    private static volatile boolean sInstalled;
    /** The framework's message history, {direction R | S | H, text, when (epoch ms)} oldest first; null where the app
     *  has none. */
    private static volatile Callable<List<String[]>> sHistory;

    private CecCaps() {}

    /** The family's HDMI layer: where the framework's CEC history comes from (the dump's reader and parser). */
    public static void history(Callable<List<String[]>> source) { sHistory = source; }

    /** LumenCore.start: the capability where the framework has a CEC TV. */
    static synchronized void install(Context c) {
        if (sInstalled) return;
        HdmiControlManager m;
        try {
            m = c.getApplicationContext().getSystemService(HdmiControlManager.class);
        } catch (RuntimeException e) {
            m = null;
        }
        if (m == null || m.getTvClient() == null) {
            Log.i(TAG, "no CEC TV in this image: no capability cec");
            return;
        }
        sInstalled = true;
        LumenCore.capability(CoreProtocol.CAP_CEC, new CecCap(new Framework(m), SystemClock::uptimeMillis));
        Log.i(TAG, "cec ready");
    }

    /** The framework's TV of the bus. */
    static final class Framework implements CecCap.Unit {
        private final HdmiControlManager m;

        Framework(HdmiControlManager m) { this.m = m; }

        private HdmiTvClient tv() { return m.getTvClient(); }

        @Override public boolean enabled() {
            try {
                return m.getHdmiCecEnabled() == HdmiControlManager.HDMI_CEC_CONTROL_ENABLED;
            } catch (RuntimeException e) {
                return false;
            }
        }

        @Override public int physicalAddress() {
            try {
                return m.getPhysicalAddress();
            } catch (RuntimeException e) {
                return -1;
            }
        }

        @Override public int activeSource() {
            try {
                HdmiTvClient tv = tv();
                HdmiDeviceInfo d = tv == null ? null : tv.getActiveSource();
                return d != null && d.isCecDevice() ? d.getLogicalAddress() : -1;
            } catch (RuntimeException e) {
                return -1;
            }
        }

        @Override public List<CecCap.Device> devices() {
            List<CecCap.Device> out = new ArrayList<>();
            for (HdmiDeviceInfo d : connected()) {
                out.add(new CecCap.Device(d.getLogicalAddress(), d.getPhysicalAddress(), d.getPortId(), d.getDeviceType(),
                        d.getVendorId(), d.getDevicePowerStatus(), d.getDisplayName()));
            }
            return out;
        }

        private List<HdmiDeviceInfo> connected() {
            List<HdmiDeviceInfo> out = new ArrayList<>();
            try {
                List<HdmiDeviceInfo> all = m.getConnectedDevices();
                if (all != null) for (HdmiDeviceInfo d : all) if (d != null && d.isCecDevice()) out.add(d);
            } catch (RuntimeException e) {
                Log.w(TAG, "devices: " + e);
            }
            return out;
        }

        private HdmiDeviceInfo device(int logical) {
            for (HdmiDeviceInfo d : connected()) if (d.getLogicalAddress() == logical) return d;
            return null;
        }

        @Override public List<String[]> history() throws Exception {
            Callable<List<String[]>> h = sHistory;
            return h == null ? null : h.call();
        }

        @Override public boolean vendorCommand(int logical, byte[] params) {
            HdmiTvClient tv = tv();
            if (tv == null) return false;
            tv.sendVendorCommand(logical, params, false);
            return true;
        }

        @Override public boolean standby(int logical) {
            HdmiDeviceInfo d = device(logical);
            if (d == null) return false;
            m.powerOffRemoteDevice(d);
            return true;
        }

        @Override public boolean select(int logical) throws InterruptedException {
            HdmiTvClient tv = tv();
            if (tv == null) return false;
            CountDownLatch done = new CountDownLatch(1);
            AtomicInteger result = new AtomicInteger(-1);
            tv.deviceSelect(logical, r -> {
                result.set(r);
                done.countDown();
            });
            return done.await(SELECT_MS, TimeUnit.MILLISECONDS) && result.get() == HdmiControlManager.RESULT_SUCCESS;
        }

        @Override public boolean key(int keyCode) {
            HdmiTvClient tv = tv();
            if (tv == null) return false;
            tv.sendKeyEvent(keyCode, true);
            tv.sendKeyEvent(keyCode, false);
            return true;
        }
    }
}
