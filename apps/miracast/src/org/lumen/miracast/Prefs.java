// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.miracast;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Binder;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

import java.nio.charset.StandardCharsets;

import org.lumen.miracast.core.WfdQuality;

/**
 * The settings of the receiver (device-protected storage: readable before the first unlock, at boot). The page, the control
 * provider and the broadcast change them here, and the receiver takes every change at once.
 */
final class Prefs {
    private Prefs() {}

    static final String ENABLED = "enabled";
    static final String ASK = "ask";
    static final String NAME = "name";
    static final String QUALITY = "quality";
    static final String NOTIF_ASKED = "notif_asked";
    /** Build.FINGERPRINT of the system on which the link died after an accepted connection (P2pHealth). */
    static final String CONNECT_BROKEN = "connect_broken_build";

    static final boolean DEF_ENABLED = true;
    static final boolean DEF_ASK = true;

    /** RTP port offered to the source (even; RTCP would be +1). */
    static final int RTP_PORT = 19000;
    /** WFD session management control port we put in our WFD IE (the source's own port comes from its IE). */
    static final int CONTROL_PORT = 7236;

    static SharedPreferences get(Context c) {
        return c.createDeviceProtectedStorageContext().getSharedPreferences("miracast", Context.MODE_PRIVATE);
    }

    static boolean enabled(Context c) {
        return get(c).getBoolean(ENABLED, DEF_ENABLED);
    }

    static boolean ask(Context c) {
        return get(c).getBoolean(ASK, DEF_ASK);
    }

    static WfdQuality quality(Context c) {
        return WfdQuality.parse(get(c).getString(QUALITY, WfdQuality.P1080_60.name()));
    }

    // ------------------------------------------------------------------ changes
    static void setEnabled(Context c, boolean on) {
        change(c, ENABLED + " " + on, get(c).edit().putBoolean(ENABLED, on));
    }

    static void setAsk(Context c, boolean on) {
        change(c, ASK + " " + on, get(c).edit().putBoolean(ASK, on));
    }

    /** The picture quality {@code step} choices away, round. */
    static void stepQuality(Context c, int step) {
        WfdQuality q = quality(c).step(step);
        change(c, QUALITY + " " + q, get(c).edit().putString(QUALITY, q.name()));
    }

    /** The receiver lists the system device name again, not a name of its own. */
    static void followName(Context c) {
        change(c, "follow the device name", get(c).edit().remove(NAME));
    }

    /**
     * One name everywhere: the device name of the system, which AirPlay and this receiver both list. A system that does not
     * let this app write it leaves the name to the receiver alone.
     */
    static void rename(Context c, String typed) {
        String n = typed.replaceAll("\\p{Cntrl}", "").trim();
        if (n.isEmpty()) return;
        try {
            if (Settings.Global.putString(c.getContentResolver(), Settings.Global.DEVICE_NAME, n)) {
                followName(c);
                return;
            }
        } catch (SecurityException e) {
            Log.w(MiracastService.TAG, "device name: " + e);
        }
        change(c, "own name", get(c).edit().putString(NAME, n));
    }

    /** Saved, then the receiver takes it, under its own identity whoever asked for it. */
    private static void change(Context c, String what, SharedPreferences.Editor e) {
        e.commit();
        Log.i(MiracastService.TAG, "set " + what + " by uid " + Binder.getCallingUid());
        long id = Binder.clearCallingIdentity();
        try {
            MiracastService.sync(c);
        } catch (RuntimeException x) {
            Log.w(MiracastService.TAG, "sync after " + what + ": " + x);
        } finally {
            Binder.restoreCallingIdentity(id);
        }
    }

    /**
     * The name phones and computers list: the user's own, else the system device name (Settings >
     * Device name), else the model, as in AirPlay. Wi-Fi Direct device names are at most 32 bytes of UTF-8.
     */
    static String name(Context c) {
        String n = get(c).getString(NAME, null);
        if (n == null || n.trim().isEmpty()) n = systemName(c);
        if (n == null || n.trim().isEmpty()) n = Build.MODEL;
        return clip32(n.trim());
    }

    /** Settings > Device name (Settings.Global device_name, as AirPlay), clipped like a Wi-Fi Direct name; or null. */
    static String systemName(Context c) {
        try {
            String n = Settings.Global.getString(c.getContentResolver(), Settings.Global.DEVICE_NAME);
            return n == null || n.trim().isEmpty() ? null : clip32(n.trim());
        } catch (Throwable t) {
            return null;
        }
    }

    static String clip32(String s) {
        StringBuilder out = new StringBuilder();
        int bytes = 0;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            String ch = new String(Character.toChars(cp));
            int b = ch.getBytes(StandardCharsets.UTF_8).length;
            if (bytes + b > 32) break;
            out.append(ch);
            bytes += b;
            i += Character.charCount(cp);
        }
        return out.toString();
    }
}
