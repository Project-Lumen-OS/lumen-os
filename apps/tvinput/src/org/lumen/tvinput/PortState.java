// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import android.content.Context;
import android.hardware.hdmi.HdmiControlManager;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * One state per HDMI port and the device behind it, for the viewer and for other apps (HdmiStateProvider
 * "hdmi_state"). Device-neutral: it only gathers what the framework and our own sessions report and hands it to the
 * one rule, {@link PortRule} (states, when a port is connected, what the port is called).
 *
 * <p>Inputs: the port input's TIF state (TvInputHardwareManager: CONNECTED when the HDMI hotplug event says +5V,
 * CONNECTED_STANDBY when it does not; the vendor HAL reports cable status unknown or connected, and no vendor node
 * exposes +5V at runtime, so there is no other cable signal), the CEC device list of HdmiControlService (fresh on every
 * computation) with the source and the audio system (ARC / eARC soundbar, AVR) on the port and their power status,
 * and our sessions (HdmiStateProvider counts: stream open, no signal).
 *
 * <p>Why "no +5V while listed" is asleep for a source: a source going to sleep drops +5V at once, but its CEC power
 * status can stay "on" for a while. On Android 14 a TV-side app cannot send &lt;Give Device Power Status&gt; on its own
 * (IHdmiControlService has no raw send; powerOn/OffRemoteDevice need a playback or audio local device;
 * deviceSelect also routes and wakes), so the framework refreshes it: devices report changes (CEC 2.0), the TV
 * asks on a timer, and deviceSelect asks before it wakes a device. A device whose cable is pulled stays listed
 * until the framework's hotplug poll drops it (a few seconds), then the port is DISCONNECTED. An audio system is on
 * no TV input (the framework gives only sources one), so it never routes, wakes or takes keys here: it only makes the
 * port connected and names it.
 *
 * <p>Changes: {@link #changed} is called on every event the state depends on (port and child input states,
 * CEC device added / updated / removed, session video, an ARC / eARC audio device added or removed). It runs the
 * in-process listeners and notifies {@link #URI} for other apps, coalesced to one pass, and logs each
 * port's transitions. Nothing polls in the background.
 *
 * <p>Threads: the framework holds the lock of its HDMI-CEC service while it waits for the vendor's HAL, which may be busy sending for
 * seconds, and whoever asks for the devices waits as long. So the ports are read on a thread of their own ({@link #ask}, {@link #read}), never
 * on the main thread, where Android stops an app that lets a key wait for 5 s, and never on the one of the streams.
 */
final class PortState {
    private static final String TAG = "LumenHdmiPortState";

    static final int UNKNOWN = PortRule.UNKNOWN;
    static final int ON = PortRule.ON;
    static final int ASLEEP = PortRule.ASLEEP;
    static final int NO_SIGNAL = PortRule.NO_SIGNAL;
    static final int DISCONNECTED = PortRule.DISCONNECTED;

    /** Notified (ContentResolver.notifyChange) when a port state may have changed. */
    static final String URI = "content://org.lumen.tvinput.hdmistate/ports";

    private static final long COALESCE_MS = 250;

    /** One port as seen now. */
    static final class Snapshot {
        int port = -1;
        String portInputId;
        String portLabel;
        /** The CEC child input of the device (open it to route to the device), or null. */
        String childInputId;
        /** The CEC source on the port (fresh), or null. */
        HdmiDeviceInfo device;
        /** The audio system on the port (an ARC / eARC soundbar, an AVR; fresh), or null. */
        HdmiDeviceInfo audio;
        Brands.Brand brand;
        /** What to call the device (PortRule.title): the child's custom label, the source's brand or own name, else the
         *  audio system's own name; null without a name. */
        String title;
        int inputState = TvInputManager.INPUT_STATE_DISCONNECTED;
        boolean picture;
        int state = UNKNOWN;

        int power() {
            return power(device);
        }

        int audioPower() {
            return power(audio);
        }

        private static int power(HdmiDeviceInfo d) {
            return d == null ? HdmiControlManager.POWER_STATUS_UNKNOWN : d.getDevicePowerStatus();
        }
    }

    private PortState() {}

    static String name(int state) {
        return PortRule.name(state);
    }

    /** The port of {@code inputId} (a port input or a CEC child input). Not on the main thread (it may wait); never throws. */
    static Snapshot of(Context c, String inputId) {
        Snapshot s = new Snapshot();
        try {
            TvInputInfo info = HdmiInputs.info(c, inputId);
            if (info == null) return s;
            boolean child = info.getParentId() != null;
            TvInputInfo port = child ? HdmiInputs.info(c, info.getParentId()) : info;
            s.port = HdmiInputs.portOf(port != null ? port : info);
            s.portInputId = port != null ? port.getId() : null;
            s.portLabel = port != null ? HdmiInputs.labelOf(c, port) : HdmiInputs.defaultLabel(c, s.port);
            s.device = CecHelper.sourceFor(c, s.port, child ? info.getHdmiDeviceInfo() : null);
            s.audio = CecHelper.audioFor(c, s.port);
            s.childInputId = child ? info.getId()
                    : s.device != null ? HdmiInputs.findChildInputId(c, s.device.getId()) : null;
            s.brand = Brands.of(s.device);
            TvInputInfo childInfo = child ? info : HdmiInputs.info(c, s.childInputId);
            CharSequence custom = null;
            try {
                if (childInfo != null) custom = childInfo.loadCustomLabel(c);
            } catch (Throwable ignored) {
                // the device keeps the name that it says itself
            }
            s.title = PortRule.title(custom == null ? null : custom.toString(), s.device != null,
                    s.brand != null ? s.brand.name : Brands.realName(s.device), Brands.realName(s.audio));
            s.inputState = HdmiInputs.stateOf(c, s.portInputId);
            boolean stream = HdmiStateProvider.streaming(s.port), noSignal = HdmiStateProvider.noSignal(s.port);
            s.picture = stream && !noSignal;
            s.state = PortRule.classify(s.portInputId != null, s.inputState, s.device != null, s.power(),
                    s.audio != null, s.audioPower(), stream, noSignal);
        } catch (Throwable t) {
            Log.w(TAG, "of(" + inputId + "): " + t);
        }
        return s;
    }

    /** Every HDMI port input of ours, by port id. Not on the main thread. */
    static List<Snapshot> all(Context c) {
        List<Snapshot> out = new ArrayList<>();
        for (TvInputInfo i : HdmiInputs.portInputs(c)) out.add(of(c, i.getId()));
        return out;
    }

    // ------------------------------------------------------------------ questions

    /** Made with the first question (the rule table above stays usable without a Looper). */
    private static final class Threads {
        static final Handler MAIN = new Handler(Looper.getMainLooper());
        static final Handler PORTS;

        static {
            HandlerThread t = new HandlerThread("lumen-hdmi-ports");
            t.start();
            PORTS = new Handler(t.getLooper());
        }
    }

    /** {@code question} on the thread of the ports, then {@code answer} on the main thread. Whoever asks may be gone by then (Newest). */
    static <T> void ask(Supplier<T> question, Consumer<T> answer) {
        Threads.PORTS.post(Safe.wrap(TAG, "question", () -> {
            T now = question.get();
            Threads.MAIN.post(Safe.wrap(TAG, "answer", () -> answer.accept(now)));
        }));
    }

    /** {@link #of}, for the main thread. */
    static void read(Context c, String inputId, Consumer<Snapshot> to) {
        Context app = c.getApplicationContext();
        ask(() -> of(app, inputId), to);
    }

    // ------------------------------------------------------------------ change notification

    /** Main thread only. */
    private static final List<Runnable> sListeners = new ArrayList<>();
    /** The thread of the ports only: last logged state per port. */
    private static final Map<Integer, Integer> sLast = new HashMap<>();
    private static volatile Context sApp;

    private static final Runnable sNotify = Safe.wrap(TAG, "notify", () -> {
        Context c = sApp;
        if (c == null) return;
        for (Snapshot s : all(c)) {
            Waking.seen(s.port, s.power());
            Integer last = sLast.get(s.port);
            int prev = last == null ? -1 : last;
            if (prev != s.state) {
                sLast.put(s.port, s.state);
                Log.i(TAG, "HDMI " + s.port + ": " + (prev < 0 ? "-" : name(prev)) + " -> " + name(s.state)
                        + " (input state " + s.inputState + ", " + (s.device == null ? "no CEC source"
                        : "CEC power " + s.power()) + (s.audio == null ? "" : ", audio system power " + s.audioPower())
                        + (s.picture ? ", picture" : "") + ")");
            }
        }
        Threads.MAIN.post(Safe.wrap(TAG, "listeners", () -> { for (Runnable r : new ArrayList<>(sListeners)) r.run(); }));
        try {
            c.getContentResolver().notifyChange(Uri.parse(URI), null);
        } catch (Throwable t) {
            Log.w(TAG, "notifyChange: " + t);
        }
    });

    /** Any thread: something a port state depends on changed ({@code why} for the log only). */
    static void changed(Context c, String why) {
        try {
            if (sApp == null) sApp = c.getApplicationContext();
            Threads.PORTS.removeCallbacks(sNotify);
            Threads.PORTS.postDelayed(sNotify, COALESCE_MS);
        } catch (Throwable t) {
            Log.w(TAG, "changed (" + why + "): " + t);
        }
    }

    /** Main thread. Runs on the main thread after each coalesced change. */
    static void addListener(Runnable r) {
        if (!sListeners.contains(r)) sListeners.add(r);
    }

    static void removeListener(Runnable r) {
        sListeners.remove(r);
    }
}
