// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import android.content.Context;
import android.hardware.hdmi.HdmiControlManager;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.hardware.hdmi.HdmiPortInfo;
import android.hardware.hdmi.HdmiTvClient;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

/**
 * Best-effort HDMI-CEC helpers. Only @SystemApi of HdmiControlManager / HdmiTvClient / HdmiClient
 * (android.permission.HDMI_CEC), i.e. calls into system_server's HdmiControlService; nothing here
 * calls a HAL directly. Every call is wrapped: CEC may be disabled or unavailable on this unit
 * (HdmiControlService reported mIsCecAvailable=false once), and a CEC failure must never break
 * HDMI video or the process.
 */
final class CecHelper {
    private static final String TAG = "LumenHdmiCec";
    /** How old the device list may be for {@link #audioFor}: PortState asks right after sourceFor fetched it. */
    private static final long AUDIO_LIST_AGE_MS = 1000;

    /** How old the device list may be for a key ({@link #sourceKnown}) before it is read again for the next one. */
    private static final long KEY_LIST_AGE_MS = 2000;

    /** One question for the devices at a time. The framework may let it wait for seconds (PortState), so the main thread never takes this lock. */
    private static final Object sLock = new Object();
    private static volatile long sDeviceListTime;
    private static volatile List<HdmiDeviceInfo> sDeviceList;
    private static final AtomicBoolean sAskedForKey = new AtomicBoolean();
    /** The HDMI ports of the projector, which stay the same; null until the framework names them. */
    private static volatile List<HdmiPortInfo> sPorts;

    /** uptimeMillis of our last portSelect(); 0 = never. Lets the watcher ignore self-caused routing. */
    private static volatile long sLastPortSelectAt;

    private CecHelper() {}

    static HdmiControlManager manager(Context c) {
        try {
            return c.getApplicationContext().getSystemService(HdmiControlManager.class);
        } catch (Throwable t) {
            return null;
        }
    }

    /** null when the device has no CEC TV logical device (ro.hdmi.device_type without 0). */
    static HdmiTvClient tvClient(Context c) {
        try {
            HdmiControlManager m = manager(c);
            return m == null ? null : m.getTvClient();
        } catch (Throwable t) {
            Log.w(TAG, "getTvClient failed: " + t);
            return null;
        }
    }

    /** Port info from the HDMI connection HAL via HdmiControlService (ids 1 and 2, on some models 3). May be empty early in boot. */
    static HdmiPortInfo portInfo(Context c, int portId) {
        try {
            List<HdmiPortInfo> ports = sPorts;
            if (ports == null) {
                HdmiControlManager m = manager(c);
                ports = m == null ? null : m.getPortInfo();
                if (ports == null || ports.isEmpty()) return null;
                sPorts = ports;
            }
            for (HdmiPortInfo p : ports) {
                if (p != null && p.getId() == portId) return p;
            }
        } catch (Throwable t) {
            Log.w(TAG, "getPortInfo failed: " + t);
        }
        return null;
    }

    static long lastPortSelectAt() {
        return sLastPortSelectAt;
    }

    /** Routing: make the device on {@code portId} the active path (what stock CecHandler did on setMain(true)). */
    static void portSelect(Context c, int portId) {
        if (portId <= 0) return;
        try {
            HdmiTvClient tv = tvClient(c);
            if (tv == null) return;
            sLastPortSelectAt = SystemClock.uptimeMillis();
            tv.portSelect(portId, result -> Log.i(TAG, "portSelect(" + portId + ") -> " + result));
        } catch (Throwable t) {
            Log.w(TAG, "portSelect failed: " + t);
        }
    }

    /**
     * Routing to one CEC device (a CEC child input): HdmiTvClient.deviceSelect(id) ->
     * &lt;Set Stream Path&gt; to its physical address, which also reaches a source behind an AVR.
     * Falls back to {@link #portSelect} when the framework does not know the device (any more).
     */
    static void deviceSelect(Context c, int deviceId, int portId) {
        try {
            HdmiTvClient tv = tvClient(c);
            if (tv == null) return;
            sLastPortSelectAt = SystemClock.uptimeMillis();
            tv.deviceSelect(deviceId, result -> {
                Log.i(TAG, "deviceSelect(" + deviceId + ") -> " + result);
                if (result != HdmiControlManager.RESULT_SUCCESS) portSelect(c, portId);
            });
        } catch (Throwable t) {
            Log.w(TAG, "deviceSelect failed: " + t);
            portSelect(c, portId);
        }
    }

    /** The routing call of a session that becomes main (Route): deviceId -1 = a port input. Worker thread. */
    static void route(Context c, int deviceId, int portId) {
        HdmiDeviceInfo d = deviceId < 0 ? null : device(c, deviceId);
        HdmiPortInfo p = d == null ? null : portInfo(c, portId);
        boolean on = d != null && d.getDevicePowerStatus() == HdmiControlManager.POWER_STATUS_ON;
        boolean direct = p != null && d.getPhysicalAddress() == p.getAddress();
        if (Route.forMain(deviceId, on, direct) == Route.PORT) {
            portSelect(c, portId);
        } else {
            deviceSelect(c, deviceId, portId);
        }
    }

    /** Make the TV itself (internal source, logical address 0) the active source. Optional, off by default. */
    static void selectInternal(Context c) {
        try {
            HdmiTvClient tv = tvClient(c);
            if (tv == null) return;
            // HdmiClient.selectDevice -> IHdmiControlService.deviceSelect(0) ->
            // HdmiCecLocalDeviceTv.deviceSelect(ADDR_INTERNAL) -> handleSelectInternalSource().
            tv.selectDevice(HdmiDeviceInfo.ADDR_INTERNAL, Runnable::run,
                    (result, la) -> Log.i(TAG, "selectDevice(internal) -> " + result));
        } catch (Throwable t) {
            Log.w(TAG, "selectDevice(internal) failed: " + t);
        }
    }

    /** Not on the main thread. */
    private static List<HdmiDeviceInfo> devices(Context c, long maxAgeMs) {
        synchronized (sLock) {
            long now = SystemClock.uptimeMillis();
            if (sDeviceList == null || now - sDeviceListTime > maxAgeMs) {
                try {
                    HdmiControlManager m = manager(c);
                    sDeviceList = m == null ? null : m.getConnectedDevices();
                } catch (Throwable t) {
                    sDeviceList = null;
                }
                sDeviceListTime = now;
            }
            return sDeviceList;
        }
    }

    /** The CEC device with HdmiDeviceInfo id {@code id} as the framework knows it now (fresh list), or null. */
    static HdmiDeviceInfo device(Context c, int id) {
        List<HdmiDeviceInfo> list = devices(c, 0);
        if (list == null) return null;
        try {
            for (HdmiDeviceInfo d : list) {
                if (d != null && d.getId() == id) return d;
            }
        } catch (Throwable t) {
            Log.w(TAG, "device list scan failed: " + t);
        }
        return null;
    }

    /**
     * The CEC source device seen through an input (banner, PortState): for a CEC child input its own device as the
     * framework knows it now (null once it left the list), else the source behind the port, one that is on first.
     * Null when there is none or CEC is unavailable. One binder call (fresh list: the OSD name or power status may
     * have just changed).
     */
    static HdmiDeviceInfo sourceFor(Context c, int portId, HdmiDeviceInfo child) {
        List<HdmiDeviceInfo> list = devices(c, 0);
        if (list == null) return null;
        try {
            if (child == null) return onPort(list, portId, HdmiDeviceInfo::isSourceType);
            for (HdmiDeviceInfo d : list) {
                if (d != null && d.getId() == child.getId()) return d;
            }
        } catch (Throwable t) {
            Log.w(TAG, "device list scan failed: " + t);
        }
        return null;
    }

    /** The CEC device of {@code kind} on {@code portId} in {@code list}, one that is on first; null without one. */
    private static HdmiDeviceInfo onPort(List<HdmiDeviceInfo> list, int portId, Predicate<HdmiDeviceInfo> kind) {
        HdmiDeviceInfo best = null;
        for (HdmiDeviceInfo d : list) {
            if (d == null || !d.isCecDevice() || d.getPortId() != portId || !kind.test(d)) continue;
            if (best == null || (best.getDevicePowerStatus() != HdmiControlManager.POWER_STATUS_ON
                    && d.getDevicePowerStatus() == HdmiControlManager.POWER_STATUS_ON)) {
                best = d;
            }
        }
        return best;
    }

    /**
     * True if a CEC source device is known behind {@code portId}: for a key on the main thread, at once, from the list as it was read last
     * (PortState reads it at every change). An old one is read again on the thread of the ports, for the next key.
     */
    static boolean sourceKnown(Context c, int portId) {
        if (portId <= 0) return false;
        List<HdmiDeviceInfo> list = sDeviceList;
        if ((list == null || SystemClock.uptimeMillis() - sDeviceListTime > KEY_LIST_AGE_MS) && sAskedForKey.compareAndSet(false, true)) {
            Context app = c.getApplicationContext();
            PortState.ask(() -> devices(app, KEY_LIST_AGE_MS), read -> sAskedForKey.set(false));
        }
        if (list == null) return false;
        try {
            for (HdmiDeviceInfo d : list) {
                if (d != null && d.isCecDevice() && d.isSourceType() && d.getPortId() == portId) {
                    return true;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "device list scan failed: " + t);
        }
        return false;
    }

    /**
     * The audio system (an ARC / eARC soundbar, an AVR) the framework lists on {@code portId}, one that is on first;
     * null when there is none or CEC is unavailable (PortState: it makes the port connected and names it).
     */
    static HdmiDeviceInfo audioFor(Context c, int portId) {
        if (portId <= 0) return null;
        List<HdmiDeviceInfo> list = devices(c, AUDIO_LIST_AGE_MS);
        if (list == null) return null;
        try {
            return onPort(list, portId, d -> d.getDeviceType() == HdmiDeviceInfo.DEVICE_AUDIO_SYSTEM);
        } catch (Throwable t) {
            Log.w(TAG, "device list scan failed: " + t);
            return null;
        }
    }

    /**
     * True if the only CEC device known behind {@code portId} is an audio system (soundbar/AVR on
     * the ARC port). Its HDMI output raises +5V like a player, so a plain hotplug must not switch to it.
     */
    static boolean isAudioSystemOnlyPort(Context c, int portId) {
        List<HdmiDeviceInfo> list = devices(c, 0);
        if (list == null) return false;
        boolean audio = false;
        boolean player = false;
        try {
            for (HdmiDeviceInfo d : list) {
                if (d == null || d.getPortId() != portId) continue;
                int type = d.getDeviceType();
                if (type == HdmiDeviceInfo.DEVICE_AUDIO_SYSTEM) {
                    audio = true;
                } else if (type == HdmiDeviceInfo.DEVICE_PLAYBACK || type == HdmiDeviceInfo.DEVICE_TUNER
                        || type == HdmiDeviceInfo.DEVICE_RECORDER) {
                    player = true;
                }
            }
        } catch (Throwable t) {
            return false;
        }
        return audio && !player;
    }

    /** Sends a remote key to the current CEC active source (User Control Pressed/Released). */
    static boolean sendKey(Context c, int keyCode, boolean pressed) {
        try {
            HdmiTvClient tv = tvClient(c);
            if (tv == null) return false;
            tv.sendKeyEvent(keyCode, pressed);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "sendKeyEvent failed: " + t);
            return false;
        }
    }

    /**
     * Keys that make sense to pass to a CEC playback device. HOME/MENU/TV_INPUT stay local; BACK is the source's
     * while it gives the picture (stock xhplayer; PassthroughActivity decides when it reaches the session).
     */
    static boolean isForwardableKey(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_STOP:
            case KeyEvent.KEYCODE_MEDIA_NEXT:
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
            case KeyEvent.KEYCODE_MEDIA_RECORD:
            case KeyEvent.KEYCODE_CHANNEL_UP:
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
            case KeyEvent.KEYCODE_0:
            case KeyEvent.KEYCODE_1:
            case KeyEvent.KEYCODE_2:
            case KeyEvent.KEYCODE_3:
            case KeyEvent.KEYCODE_4:
            case KeyEvent.KEYCODE_5:
            case KeyEvent.KEYCODE_6:
            case KeyEvent.KEYCODE_7:
            case KeyEvent.KEYCODE_8:
            case KeyEvent.KEYCODE_9:
                return true;
            default:
                return false;
        }
    }

    /**
     * CEC One Touch Play: HdmiControlService keeps a single InputChangeListener slot (normally the
     * TV app's). The listener is invoked on a binder thread; callers must hop to their own thread.
     */
    static boolean setInputChangeListener(Context c, HdmiTvClient.InputChangeListener l) {
        try {
            HdmiTvClient tv = tvClient(c);
            if (tv == null) return false;
            tv.setInputChangeListener(l);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "setInputChangeListener failed: " + t);
            return false;
        }
    }
}
