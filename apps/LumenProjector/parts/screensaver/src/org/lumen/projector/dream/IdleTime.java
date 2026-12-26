// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Debug;
import android.os.ParcelFileDescriptor;
import android.provider.Settings;
import android.util.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;

/**
 * The time until the screensaver where nobody has chosen one: five minutes on every model. The Android of the images comes with fifteen
 * (def_screen_off_timeout of Android TV) and has them stored from the first start on, so the value alone does not tell them from fifteen minutes that somebody chose.
 * Android also stores who wrote a setting: "android" for its own defaults, else the app, ours or the TV settings. Only its dump says that, no call of the provider.
 *
 * <p>Decided once. Any other time stays, "Never" too: earlier images of the Z9X HB wrote that one themselves, in the name of this app, and nobody can tell it from a choice.
 */
final class IdleTime {
    private static final String TAG = "LumenIdle";
    static final long DEFAULT_MS = 300_000L, ANDROID_MS = 900_000L;
    private static final String K_DECIDED = "idle_time_default_v1";
    /** The head of the settings of the projector's one user, the row of the time in it, and the writer of a default. */
    private static final String HEAD = "SYSTEM SETTINGS (user 0)", ROW = " name:" + Settings.System.SCREEN_OFF_TIMEOUT + " ", PKG = " pkg:", ANDROID = "android";

    /** The dump of the settings. */
    interface Dump { Reader open() throws IOException; }

    private IdleTime() {}

    /** "lumen-lamp", at each start of the app until it is decided. While nobody can say who wrote the time it stays, and the next start asks again. */
    static void decide(Context c, SharedPreferences p, Dump dump) {
        if (p.getBoolean(K_DECIDED, false)) return;
        ContentResolver cr = c.getContentResolver();
        long ms = Settings.System.getLong(cr, Settings.System.SCREEN_OFF_TIMEOUT, ANDROID_MS);
        if (ms == ANDROID_MS) {
            // before the end of the first setup nobody has been in any settings
            String by = Settings.Secure.getInt(cr, Settings.Secure.USER_SETUP_COMPLETE, 0) == 0 ? ANDROID : writer(dump);
            if (by == null) {
                Log.w(TAG, "nobody says who wrote the time until the screensaver: it stays, the next start asks again");
                return;
            }
            if (by.equals(ANDROID)) {
                boolean ok = Settings.System.putLong(cr, Settings.System.SCREEN_OFF_TIMEOUT, DEFAULT_MS);
                Log.i(TAG, "the screensaver starts after " + DEFAULT_MS / 60_000L + " min, nobody has chosen a time: " + ok);
                if (!ok) return;
            } else {
                Log.i(TAG, "the screensaver starts after " + ms / 60_000L + " min, chosen in " + by);
            }
        } else {
            Log.i(TAG, "the time until the screensaver stays: " + ms + " ms");
        }
        p.edit().putBoolean(K_DECIDED, true).commit();
    }

    /** The app that wrote the time, "android" for a default or while none is stored, null if the dump does not say it. */
    private static String writer(Dump dump) {
        try (Reader said = dump.open()) {
            BufferedReader lines = new BufferedReader(said);
            boolean here = false;
            for (String line = lines.readLine(); line != null; line = lines.readLine()) {
                if (!here) {
                    here = line.equals(HEAD);
                } else if (line.isEmpty()) {
                    return ANDROID;                                 // the end of these settings, and the time is none of them
                } else if (line.startsWith("_id:") && line.contains(ROW)) {
                    int at = line.indexOf(PKG);
                    return at < 0 ? null : line.substring(at + PKG.length()).split(" ", 2)[0];
                }
            }
        } catch (IOException e) {
            Log.w(TAG, "the dump of the settings: " + e);
        }
        return null;
    }

    /** What {@code dumpsys settings} prints. Its writer ends when nobody reads any more. */
    static Reader settings() throws IOException {
        ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
        new Thread(() -> {
            try (ParcelFileDescriptor in = pipe[1]) {
                Debug.dumpService("settings", in.getFileDescriptor(), new String[0]);
            } catch (Throwable t) {
                Log.w(TAG, "the dump of the settings: " + t);
            }
        }, "lumen-settings").start();
        return new InputStreamReader(new ParcelFileDescriptor.AutoCloseInputStream(pipe[0]));
    }
}
