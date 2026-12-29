// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import android.content.Context;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

import org.lumen.system.CallProvider;

/**
 * Tells org.lumen.projector whether one of our HdmiSessions holds an HDMI hardware right now
 * (= a TvView plays HDMI 1/2 through this TIS). The projector's quick panel needs it because
 * IGmpf 696 getCurrentInputSource() is UNVERIFIED during TIF playback: HDMI-only settings
 * (game mode, aspect ratio) and the Ultra 120 Hz refusal use both signals.
 *
 * Only {@link #call}: method "hdmi_state" -> Bundle {active: boolean, ports: int[] of open ports,
 * streams: int[] of ports whose session streams a picture (Lumen OS 1.0), announces_sessions: true, a change of "ports"
 * is announced on {@link #SHOWN_URI} at once}, plus per HDMI port (PortState):
 * port_ids: int[] of our port inputs' ports, and for each such port n a Bundle "port_n" with, always:
 * device_state ("on" | "asleep" | "no_signal" | "disconnected" | "unknown"), input_id (the port input), label
 * (the port's label), input_state (int, TIF state of the port input), picture (boolean, a session shows a
 * picture), kind ("console" | "player" | "other"), accent (int ARGB); with a CEC source on the port also power
 * (int, its CEC power status), vendor_id (int) and child_input_id (its CEC child input, when there is one);
 * when known title (what to call the device), brand and name (its own OSD name, never a placeholder). An absent
 * key means "not known". Changes are announced on {@link PortState#URI} (ContentResolver.notifyChange; a
 * ContentObserver needs this provider's permission).
 * The CEC settings of the projector's menu:
 * "get_cec_prefs" -> {cec_one_touch_play, cec_control, cec_internal_on_exit}; "set_cec_pref", arg = one
 * of those keys, extras {value: boolean} -> {ok}.
 * The HDMI options (the menu's HDMI page, lumen-hdmiports): "get_hdmi_prefs" -> {auto_switch_on_plug,
 * return_home_on_unplug, back_leaves_input: boolean, boot_source: int (0 home, else the HDMI port)}; "set_hdmi_pref", arg = one of those
 * keys, extras {value: boolean or int} -> {ok}.
 * The signal of the port on screen, by the vendor (HdmiPorts.tellSignal): "set_signal", extras {port: int, none: boolean} -> {ok}.
 * Authority org.lumen.tvinput.hdmistate, exported, guarded by the signature permission
 * org.lumen.tvinput.permission.HDMI_STATE (checked by hand in call(): the framework enforces the
 * provider's read/write permissions only for query/insert/update/delete, not for call()).
 * The state lives in this (persistent) process: if it dies, every session died with it.
 */
public final class HdmiStateProvider extends CallProvider {
    private static final String TAG = "LumenHdmiState";
    static final String PERMISSION = "org.lumen.tvinput.permission.HDMI_STATE";
    /** Notified (ContentResolver.notifyChange) when "ports" changed (lumen-hdmiports HdmiPorts.watchShown). */
    private static final Uri SHOWN_URI = Uri.parse(PortState.URI + "/shown");
    private static final Set<String> HDMI_KEYS = Set.of(Prefs.AUTO_SWITCH, Prefs.RETURN_HOME, Prefs.BACK_LEAVES), CEC_KEYS = Set.of(Prefs.CEC_ONE_TOUCH_PLAY, Prefs.CEC_CONTROL, Prefs.CEC_INTERNAL_ON_EXIT);
    private static final Set<String> METHODS = Set.of("hdmi_state", "get_cec_prefs", "set_cec_pref", "get_hdmi_prefs", "set_hdmi_pref", "set_signal");

    /** How many sessions of each HDMI port are in one state. Any thread; one lock for all, so an answer has all of them as they were at one time. */
    private static final class Count {
        private final int[] of = new int[8];

        /** A session came into the state ({@code one}) or left it; false for a port that is none. */
        boolean add(int port, boolean one) {
            synchronized (Count.class) {
                if (port < 0 || port >= of.length) return false;
                of[port] = Math.max(0, of[port] + (one ? 1 : -1));
                return true;
            }
        }

        int at(int port) {
            synchronized (Count.class) {
                return port < 0 || port >= of.length ? 0 : of[port];
            }
        }

        int[] ports() {
            synchronized (Count.class) {
                return IntStream.range(0, of.length).filter(p -> of[p] > 0).toArray();
            }
        }
    }

    /** The sessions that hold their hardware. */
    private static final Count OPEN = new Count();
    /** Those whose stream is open. One that is in {@link #NO_SIGNAL} too has no picture: nothing comes from its source. */
    private static final Count STREAMING = new Count();
    /** Those that hold the hardware, are tuned and have no video (no signal). */
    private static final Count NO_SIGNAL = new Count();

    /** HdmiSession worker thread: a session started (true) or stopped (false) streaming. */
    static void onSessionStreaming(int port, boolean on) { STREAMING.add(port, on); }

    /** HdmiSession worker thread: a session started (true) or stopped (false) reporting no signal. */
    static void onSessionNoSignal(int port, boolean on) { NO_SIGNAL.add(port, on); }

    /** A session on {@code port} has its stream open. Any thread. */
    static boolean streaming(int port) { return STREAMING.at(port) > 0; }

    /** A session on {@code port} reports no signal. Any thread. */
    static boolean noSignal(int port) { return NO_SIGNAL.at(port) > 0; }

    /** HdmiSession worker thread: a session got (true) or lost (false) its hardware. */
    static void onSessionHardware(Context c, int port, boolean holds) {
        if (!OPEN.add(port, holds)) return;
        Log.i(TAG, "HDMI " + port + " sessions " + OPEN.at(port));
        announceShown(c);
    }

    /**
     * The open ports changed, also when this process starts: the sessions of the one before it are gone. The projector's
     * input switch waits for this, so it does not wait with the port states of PortState.
     */
    static void announceShown(Context c) {
        try {
            c.getContentResolver().notifyChange(SHOWN_URI, null);
        } catch (Throwable t) {
            Log.w(TAG, "announce: " + t);
        }
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (method == null || !METHODS.contains(method)) return null;
        if (getContext() == null
                || getContext().checkCallingPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            throw new SecurityException("needs " + PERMISSION);
        }
        Bundle b = new Bundle();
        switch (method) {
            case "get_cec_prefs" -> putSwitches(b, CEC_KEYS);
            case "get_hdmi_prefs" -> {
                putSwitches(b, HDMI_KEYS);
                b.putInt(BootSource.KEY, BootSource.get(getContext()));
            }
            case "set_cec_pref" -> b.putBoolean("ok", set(CEC_KEYS, arg, extras));
            case "set_hdmi_pref" -> b.putBoolean("ok", BootSource.KEY.equals(arg) ? setBootSource(extras) : set(HDMI_KEYS, arg, extras));
            case "set_signal" -> b.putBoolean("ok", setSignal(extras));
            default -> putState(b);
        }
        return b;
    }

    private void putState(Bundle b) {
        synchronized (Count.class) {
            int[] open = OPEN.ports();
            b.putBoolean("active", open.length > 0);
            b.putIntArray("ports", open);
            b.putIntArray("streams", IntStream.of(STREAMING.ports()).filter(p -> NO_SIGNAL.at(p) == 0).toArray());
        }
        b.putBoolean("announces_sessions", true);
        putPortStates(b);
    }

    private void putSwitches(Bundle b, Set<String> keys) {
        for (String k : keys) b.putBoolean(k, Prefs.get(getContext(), k));
    }

    /** The projector's menu writes one switch of {@code keys} (its CEC page; its HDMI page, lumen-hdmiports HdmiPorts.setPref). */
    private boolean set(Set<String> keys, String key, Bundle extras) {
        if (key == null || !keys.contains(key) || extras == null || !extras.containsKey("value")) return false;
        boolean stored = Prefs.set(getContext(), key, extras.getBoolean("value"));
        Log.i(TAG, key + " = " + Prefs.get(getContext(), key) + " (menu) " + stored);
        return stored;
    }

    /** The input to open at power-on (HdmiPorts.setBootSource). */
    private boolean setBootSource(Bundle extras) {
        if (extras == null || !extras.containsKey("value") || !BootSource.set(getContext(), extras.getInt("value", BootSource.HOME))) return false;
        Log.i(TAG, "boot source = " + BootSource.get(getContext()) + " (menu)");
        return true;
    }

    private static boolean setSignal(Bundle extras) {
        if (extras == null || !extras.containsKey("port")) return false;
        HdmiSession.onSignal(extras.getInt("port"), extras.getBoolean("none"));
        return true;
    }

    /** port_ids and port_n (see the class comment), fresh from PortState. */
    private void putPortStates(Bundle b) {
        List<PortState.Snapshot> all = PortState.all(getContext());
        int[] ids = new int[all.size()];
        for (int i = 0; i < ids.length; i++) {
            PortState.Snapshot s = all.get(i);
            ids[i] = s.port;
            Bundle p = new Bundle();
            p.putString("device_state", PortState.name(s.state));
            p.putString("input_id", s.portInputId);
            p.putString("label", s.portLabel);
            p.putInt("input_state", s.inputState);
            p.putBoolean("picture", s.picture);
            if (s.device != null) {
                if (s.childInputId != null) p.putString("child_input_id", s.childInputId);
                p.putInt("power", s.power());
                p.putInt("vendor_id", s.device.getVendorId());
                String own = Brands.realName(s.device);
                if (own != null) p.putString("name", own);
            }
            p.putString("kind", switch (s.brand != null ? s.brand.kind : Brands.KIND_OTHER) {
                case Brands.KIND_CONSOLE -> "console";
                case Brands.KIND_PLAYER -> "player";
                default -> "other";
            });
            p.putInt("accent", s.brand != null ? s.brand.accent : Brands.ACCENT_NEUTRAL);
            if (s.brand != null) p.putString("brand", s.brand.name);
            if (s.title != null) p.putString("title", s.title);
            b.putBundle("port_" + s.port, p);
        }
        b.putIntArray("port_ids", ids);
    }
}
