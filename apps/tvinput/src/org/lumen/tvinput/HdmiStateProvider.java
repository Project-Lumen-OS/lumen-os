// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
/*
 * Copyright (C) 2026 Z9X project.
 */
package org.lumen.tvinput;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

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
 * Lumen OS 1.0 (CEC settings live in the projector's quick panel, cec spec 3.1 Prefs):
 * "get_cec_prefs" -> {cec_one_touch_play, cec_control, cec_internal_on_exit}; "set_cec_pref", arg = one
 * of those keys, extras {value: boolean} -> {ok}.
 * The HDMI options (the menu's HDMI page, lumen-hdmiports): "get_hdmi_prefs" -> {auto_switch_on_plug,
 * return_home_on_unplug, back_leaves_input: boolean, boot_source: int (0 home, else the HDMI port)}; "set_hdmi_pref", arg = one of those
 * keys, extras {value: boolean or int} -> {ok}.
 * Authority org.lumen.tvinput.hdmistate, exported, guarded by the signature permission
 * org.lumen.tvinput.permission.HDMI_STATE (checked by hand in call(): the framework enforces the
 * provider's read/write permissions only for query/insert/update/delete, not for call()).
 * The state lives in this (persistent) process: if it dies, every session died with it.
 */
public final class HdmiStateProvider extends ContentProvider {
    private static final String TAG = "LumenHdmiState";
    static final String PERMISSION = "org.lumen.tvinput.permission.HDMI_STATE";
    private static final String METHOD = "hdmi_state";
    private static final String METHOD_GET_CEC = "get_cec_prefs";
    private static final String METHOD_SET_CEC = "set_cec_pref";
    private static final String METHOD_GET_HDMI = "get_hdmi_prefs";
    private static final String METHOD_SET_HDMI = "set_hdmi_pref";
    /** Notified (ContentResolver.notifyChange) when "ports" changed (lumen-hdmiports HdmiPorts.watchShown). */
    private static final Uri SHOWN_URI = Uri.parse(PortState.URI + "/shown");
    private static final String[] HDMI_KEYS = {Prefs.AUTO_SWITCH, Prefs.RETURN_HOME, Prefs.BACK_LEAVES};
    private static final String[] CEC_KEYS = {Prefs.CEC_ONE_TOUCH_PLAY, Prefs.CEC_CONTROL, Prefs.CEC_INTERNAL_ON_EXIT};

    /** Open-session count per HDMI port (index = port id; the Z9X has ports 1 and 2). */
    private static final int[] sCount = new int[8];
    /** Streaming-session count per HDMI port (a picture is up), guarded by sCount. */
    private static final int[] sStreams = new int[8];
    /** Count per HDMI port of sessions that hold the hardware, are tuned and report no video (no signal). */
    private static final int[] sNoSignal = new int[8];

    /** HdmiSession worker thread: a session started (true) or stopped (false) streaming. */
    static void onSessionStreaming(int port, boolean on) {
        synchronized (sCount) {
            if (port < 0 || port >= sStreams.length) return;
            sStreams[port] = Math.max(0, sStreams[port] + (on ? 1 : -1));
        }
    }

    /** HdmiSession worker thread: a session started (true) or stopped (false) reporting no signal. */
    static void onSessionNoSignal(int port, boolean on) {
        synchronized (sCount) {
            if (port < 0 || port >= sNoSignal.length) return;
            sNoSignal[port] = Math.max(0, sNoSignal[port] + (on ? 1 : -1));
        }
    }

    /** A session on {@code port} streams a picture. Any thread. */
    static boolean streaming(int port) {
        synchronized (sCount) {
            return port >= 0 && port < sStreams.length && sStreams[port] > 0;
        }
    }

    /** A session on {@code port} reports no signal. Any thread. */
    static boolean noSignal(int port) {
        synchronized (sCount) {
            return port >= 0 && port < sNoSignal.length && sNoSignal[port] > 0;
        }
    }

    /** HdmiSession worker thread: a session got (true) or lost (false) its hardware. */
    static void onSessionHardware(Context c, int port, boolean holds) {
        synchronized (sCount) {
            if (port < 0 || port >= sCount.length) return;
            sCount[port] = Math.max(0, sCount[port] + (holds ? 1 : -1));
            Log.i(TAG, "HDMI " + port + " sessions " + sCount[port]);
        }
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
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (!METHOD.equals(method) && !METHOD_GET_CEC.equals(method) && !METHOD_SET_CEC.equals(method)
                && !METHOD_GET_HDMI.equals(method) && !METHOD_SET_HDMI.equals(method)) return null;
        if (getContext() == null
                || getContext().checkCallingPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            throw new SecurityException("needs " + PERMISSION);
        }
        Bundle b = new Bundle();
        if (METHOD_GET_CEC.equals(method)) {
            for (String k : CEC_KEYS) b.putBoolean(k, Prefs.get(getContext(), k));
            return b;
        }
        if (METHOD_GET_HDMI.equals(method)) {
            for (String k : HDMI_KEYS) b.putBoolean(k, Prefs.get(getContext(), k));
            b.putInt(BootSource.KEY, BootSource.get(getContext()));
            return b;
        }
        if (METHOD_SET_HDMI.equals(method)) {
            b.putBoolean("ok", setHdmiPref(arg, extras));
            return b;
        }
        if (METHOD_SET_CEC.equals(method)) {
            boolean known = false;
            for (String k : CEC_KEYS) known |= k.equals(arg);
            if (!known || extras == null || !extras.containsKey("value")) {
                b.putBoolean("ok", false);
                return b;
            }
            boolean v = extras.getBoolean("value");
            Prefs.set(getContext(), arg, v);
            Log.i(TAG, "CEC pref " + arg + " = " + v + " (projector panel)");
            b.putBoolean("ok", true);
            return b;
        }
        int n = 0, ns = 0;
        int[] tmp = new int[sCount.length];
        int[] tmpS = new int[sStreams.length];
        synchronized (sCount) {
            for (int p = 0; p < sCount.length; p++) if (sCount[p] > 0) tmp[n++] = p;
            for (int p = 0; p < sStreams.length; p++) if (sStreams[p] > 0) tmpS[ns++] = p;
        }
        int[] ports = new int[n];
        System.arraycopy(tmp, 0, ports, 0, n);
        int[] streams = new int[ns];
        System.arraycopy(tmpS, 0, streams, 0, ns);
        b.putBoolean("active", n > 0);
        b.putIntArray("ports", ports);
        b.putIntArray("streams", streams);
        b.putBoolean("announces_sessions", true);
        putPortStates(b);
        return b;
    }

    /** The menu's HDMI page writes one HDMI option (lumen-hdmiports HdmiPorts.setPref / setBootSource). */
    private boolean setHdmiPref(String key, Bundle extras) {
        if (extras == null || !extras.containsKey("value")) return false;
        if (BootSource.KEY.equals(key)) {
            if (!BootSource.set(getContext(), extras.getInt("value", BootSource.HOME))) return false;
            Log.i(TAG, "boot source = " + BootSource.get(getContext()) + " (menu)");
            return true;
        }
        for (String k : HDMI_KEYS) {
            if (!k.equals(key)) continue;
            Prefs.set(getContext(), k, extras.getBoolean("value"));
            Log.i(TAG, "HDMI pref " + k + " = " + Prefs.get(getContext(), k) + " (menu)");
            return true;
        }
        return false;
    }

    /** port_ids and port_n (see the class comment), fresh from PortState. */
    private void putPortStates(Bundle b) {
        java.util.List<PortState.Snapshot> all = PortState.all(getContext());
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
            int kind = s.brand != null ? s.brand.kind : Brands.KIND_OTHER;
            p.putString("kind", kind == Brands.KIND_CONSOLE ? "console" : kind == Brands.KIND_PLAYER ? "player" : "other");
            p.putInt("accent", s.brand != null ? s.brand.accent : Brands.ACCENT_NEUTRAL);
            if (s.brand != null) p.putString("brand", s.brand.name);
            if (s.title != null) p.putString("title", s.title);
            b.putBundle("port_" + s.port, p);
        }
        b.putIntArray("port_ids", ids);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
