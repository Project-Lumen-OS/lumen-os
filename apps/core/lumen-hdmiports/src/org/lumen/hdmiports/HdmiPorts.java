// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmiports;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.hardware.hdmi.HdmiDeviceInfo;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/**
 * The reader of org.lumen.tvinput's HDMI ports: their states, which of them is on screen, and the HDMI options (its
 * hdmi_state provider, permission org.lumen.tvinput.permission.HDMI_STATE). Every app that shows or uses a port reads it
 * here.
 */
public final class HdmiPorts {
    private static final String TAG = "LumenHdmiPorts";
    public static final String AUTHORITY = "org.lumen.tvinput.hdmistate";
    public static final Uri URI = Uri.parse("content://" + AUTHORITY);
    /** Announced by the HDMI app on every port change (ContentResolver.notifyChange). */
    public static final Uri PORTS_URI = Uri.parse("content://" + AUTHORITY + "/ports");
    /** An older HDMI app does not announce which ports it shows: it is asked this often. */
    private static final long ASK_MS = 1_000;

    /** The HDMI options of the HDMI app (get_hdmi_prefs / set_hdmi_pref). */
    public static final String AUTO_SWITCH = "auto_switch_on_plug", RETURN_HOME = "return_home_on_unplug",
            BACK_LEAVES = "back_leaves_input", BOOT_SOURCE = "boot_source";
    /** {@link #BOOT_SOURCE}: the home screen, else an HDMI port number. */
    public static final int BOOT_HOME = 0;

    private HdmiPorts() {}

    /** Every HDMI port of the HDMI app, by port number; null when it does not answer. Worker thread (binder). */
    public static List<HdmiPort> read(Context c) {
        Bundle b = call(c, "hdmi_state", null, null);
        return b == null ? null : parse(b);
    }

    /** The ports of a hdmi_state bundle (only the ones with a state: an older HDMI app reports none). */
    public static List<HdmiPort> parse(Bundle b) {
        List<HdmiPort> out = new ArrayList<>();
        int[] ids = b.getIntArray("port_ids");
        if (ids == null) return out;
        for (int id : ids) {
            Bundle p = b.getBundle("port_" + id);
            if (p == null || p.getString("device_state") == null) continue;
            out.add(new HdmiPort(id, p.getString("input_id"), p.getString("child_input_id"), p.getString("label"),
                    p.getString("title"), p.getString("kind"), HdmiPort.state(p.getString("device_state")),
                    p.getInt("input_state", TvInputManager.INPUT_STATE_DISCONNECTED), p.getInt("accent", 0)));
        }
        out.sort(Comparator.comparingInt(p -> p.port));
        return out;
    }

    /**
     * The HDMI port of an input of Android's list, 0 for one that has none. Android writes it into the input of a port and into that of
     * a device behind it. The number at the end of the id ("HW5") is that of the vendor's device: the port's own with XGIMI alone.
     */
    public static int portOf(TvInputInfo i) {
        HdmiDeviceInfo d = i == null ? null : i.getHdmiDeviceInfo();
        return d == null ? 0 : Math.max(0, d.getPortId());
    }

    /**
     * The one wording of a port state in the app's language: the shared text HdmiPort.wordKey names. Every app with
     * this module carries lumen-common-strings (module.conf depends=), so the text is always there.
     */
    public static String words(Context c, int state) {
        String key = HdmiPort.wordKey(state);
        int id = c.getResources().getIdentifier(key, "string", c.getPackageName());
        return id != 0 ? c.getString(id) : key;
    }

    /**
     * The ports on screen now: a session of the HDMI app holds their HDMI hardware for a TvView. [] for none, also without
     * an HDMI app. null when it is not known: no answer, or an old HDMI app that does not name the port. Never on the main
     * thread (a call into another process).
     */
    public static int[] shown(Context c) {
        Shown s = readShown(c);
        return s == null ? null : s.ports;
    }

    /** {@link #shown} as yes or no: an HDMI port is on screen; null when it is not known. */
    public static Boolean showing(Context c) {
        int[] p = shown(c);
        return p == null ? null : p.length > 0;
    }

    /** One answer about the ports on screen; {@code announced}: the HDMI app tells every change by itself. */
    private record Shown(int[] ports, boolean announced) { }

    private static Shown readShown(Context c) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Log.w(TAG, "the ports on screen are not read on the main thread");
            return null;
        }
        if (!installed(c)) return new Shown(new int[0], false);
        Bundle b = call(c, "hdmi_state", null, null);
        if (b == null) return null;
        int[] ports = b.getIntArray("ports");
        if (ports == null && b.getBoolean("active", true)) return null;
        return new Shown(ports == null ? new int[0] : ports, b.getBoolean("announces_sessions", false));
    }

    /**
     * The HDMI options ({@link #AUTO_SWITCH}, {@link #RETURN_HOME}, {@link #BACK_LEAVES}: booleans, {@link #BOOT_SOURCE}:
     * int), or null.
     */
    public static Bundle prefs(Context c) {
        return call(c, "get_hdmi_prefs", null, null);
    }

    /** Its HDMI-CEC switches (lumen-cec CecSettings), or null. */
    public static Bundle cecPrefs(Context c) {
        return call(c, "get_cec_prefs", null, null);
    }

    /** Writes one HDMI option; true when the HDMI app took it. Worker thread. */
    public static boolean setPref(Context c, String key, boolean on) {
        return set(c, "set_hdmi_pref", key, on);
    }

    /** Writes one HDMI-CEC switch, as {@link #setPref}. */
    public static boolean setCecPref(Context c, String key, boolean on) {
        return set(c, "set_cec_pref", key, on);
    }

    private static boolean set(Context c, String method, String key, boolean on) {
        Bundle v = new Bundle();
        v.putBoolean("value", on);
        return ok(call(c, method, key, v));
    }

    public static boolean setBootSource(Context c, int port) {
        Bundle v = new Bundle();
        v.putInt("value", Math.max(BOOT_HOME, port));
        return ok(call(c, "set_hdmi_pref", BOOT_SOURCE, v));
    }

    /**
     * For the app that reads the vendor: nothing comes from the source at {@code port}, which is on screen ({@code none}), or that is not so or
     * not known. The HDMI app then shows "No signal" over its black picture. It forgets it after a few seconds, so it is told again while it
     * holds. Worker thread; false when nobody took it.
     */
    public static boolean tellSignal(Context c, int port, boolean none) {
        Bundle v = new Bundle();
        v.putInt("port", port);
        v.putBoolean("none", none);
        return ok(call(c, "set_signal", null, v));
    }

    private static boolean ok(Bundle r) {
        return r != null && r.getBoolean("ok", false);
    }

    private static Bundle call(Context c, String method, String arg, Bundle extras) {
        try {
            if (!installed(c)) return null;
            return c.getContentResolver().call(URI, method, arg, extras);
        } catch (Throwable t) {
            Log.w(TAG, method + ": " + t);
            return null;
        }
    }

    /** The HDMI app is there. Before the user unlocks it is not found. */
    private static boolean installed(Context c) {
        return c.getPackageManager().resolveContentProvider(AUTHORITY, 0) != null;
    }

    /** A running watch of the port states; {@link #close} ends it. */
    public interface Watch {
        void close();
    }

    /**
     * Runs {@code changed} on {@code h} whenever a port may have changed: the HDMI app's announcement and the
     * framework's input callbacks (a port added, removed, its +5V state, a CEC device's input). Until close().
     */
    public static Watch watch(Context ctx, Handler h, Runnable changed) {
        final Context c = ctx.getApplicationContext();
        final ContentObserver obs = new ContentObserver(h) {
            @Override public void onChange(boolean self) { changed.run(); }
        };
        final TvInputManager.TvInputCallback cb = new TvInputManager.TvInputCallback() {
            @Override public void onInputStateChanged(String id, int state) { changed.run(); }
            @Override public void onInputAdded(String id) { changed.run(); }
            @Override public void onInputRemoved(String id) { changed.run(); }
            @Override public void onInputUpdated(String id) { changed.run(); }
        };
        final TvInputManager tim = c.getSystemService(TvInputManager.class);
        try {
            c.getContentResolver().registerContentObserver(PORTS_URI, false, obs);
        } catch (Throwable t) {
            Log.w(TAG, "ports observer: " + t);
        }
        try {
            if (tim != null) tim.registerCallback(cb, h);
        } catch (Throwable t) {
            Log.w(TAG, "input callback: " + t);
        }
        return () -> {
            c.getContentResolver().unregisterContentObserver(obs);
            if (tim != null) tim.unregisterCallback(cb);
        };
    }

    /**
     * Follows {@link #shown} on the thread of {@code h} (not the main one): {@code changed} gets the ports once at the start
     * and after every change. The HDMI app announces its sessions. One that does not, or does not answer, is asked every
     * {@value #ASK_MS} ms while the screen is on.
     */
    public static Watch watchShown(Context ctx, Handler h, Consumer<int[]> changed) {
        ShownWatch w = new ShownWatch(ctx.getApplicationContext(), h, changed);
        h.post(w::start);
        return w;
    }

    /** Everything on the thread of its handler. */
    private static final class ShownWatch extends BroadcastReceiver implements Watch {
        private final Context c;
        private final Handler h;
        private final Consumer<int[]> changed;
        private final ContentObserver announced;
        private final Runnable look = this::look;
        private boolean hears, screenOn = true, closed;
        private int[] last;

        ShownWatch(Context c, Handler h, Consumer<int[]> changed) {
            this.c = c;
            this.h = h;
            this.changed = changed;
            announced = new ContentObserver(h) {
                @Override public void onChange(boolean self) { look(); }
            };
        }

        void start() {
            try {
                c.getContentResolver().registerContentObserver(PORTS_URI, true, announced);
                hears = true;
            } catch (Throwable t) {
                Log.w(TAG, "shown ports observer, asking instead: " + t);
            }
            PowerManager pm = c.getSystemService(PowerManager.class);
            screenOn = pm == null || pm.isInteractive();
            IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
            f.addAction(Intent.ACTION_SCREEN_OFF);
            c.registerReceiver(this, f, null, h, Context.RECEIVER_NOT_EXPORTED);
            look();
        }

        @Override public void onReceive(Context ctx, Intent i) {
            screenOn = Intent.ACTION_SCREEN_ON.equals(i.getAction());
            if (screenOn) look();
        }

        private void look() {
            h.removeCallbacks(look);
            if (closed) return;
            Shown now = readShown(c);
            if (now != null && !Arrays.equals(now.ports, last)) {
                last = now.ports;
                changed.accept(now.ports);
            }
            if (screenOn && !(hears && now != null && now.announced)) h.postDelayed(look, ASK_MS);
        }

        @Override public void close() {
            h.post(() -> {
                closed = true;
                h.removeCallbacks(look);
                c.getContentResolver().unregisterContentObserver(announced);
                c.unregisterReceiver(this);
            });
        }
    }
}
