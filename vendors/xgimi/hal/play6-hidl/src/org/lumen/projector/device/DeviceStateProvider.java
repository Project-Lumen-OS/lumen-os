// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.device;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

import org.lumen.projector.Device;
import org.lumen.projector.battery.Battery;

/**
 * The internal battery for the corner of Lumen Home (apps/home ProjectorBridge), authority {@value #AUTHORITY}. Read only.
 * call("battery") gives level (int, percent, -1 while present is false), present (there is one and its level was read),
 * adapter (the power adapter is in), charging (it is in and the battery is not full yet), full and eco (power saving). An
 * observer of {@code content://org.lumen.projector.device/battery} hears of every change. Any other method: null.
 *
 * <p>It needs no permission, as Android gives the battery to every app (ACTION_BATTERY_CHANGED). The answer is what {@link Battery}
 * agreed on last and never reaches the HAL, so a caller cannot make this app talk to the vendor. Any app can declare the authority on
 * a projector without this provider, so a reader checks that it belongs to the system.
 */
public final class DeviceStateProvider extends ContentProvider {
    private static final String TAG = "LumenBattery", BATTERY = "battery";
    public static final String AUTHORITY = "org.lumen.projector.device";
    static final Uri BATTERY_URI = Uri.parse("content://" + AUTHORITY + "/" + BATTERY);

    /** Nothing here: the provider starts with the process, before the app may do anything. */
    @Override
    public boolean onCreate() {
        return true;
    }

    /** {@link Battery} agreed on another state. Any thread, no HAL call. */
    public static void changed(Context app) {
        if (app == null) return;
        try {
            app.getContentResolver().notifyChange(BATTERY_URI, null);
        } catch (RuntimeException e) {
            Log.w(TAG, "notifyChange: " + e);
        }
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (!BATTERY.equals(method)) return null;
        Battery.State s = Battery.current();
        boolean present = s != null && s.level != null && Device.hasBattery();
        Bundle b = new Bundle();
        b.putBoolean("present", present);
        b.putInt("level", present ? s.level : -1);
        b.putBoolean("adapter", s != null && Boolean.TRUE.equals(s.adapter));
        b.putBoolean("charging", s != null && s.charging());
        b.putBoolean("full", s != null && Boolean.TRUE.equals(s.full));
        b.putBoolean("eco", s != null && Boolean.TRUE.equals(s.eco));
        return b;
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
