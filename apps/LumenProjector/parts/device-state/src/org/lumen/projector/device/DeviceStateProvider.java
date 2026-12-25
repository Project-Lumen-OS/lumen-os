// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.device;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

import org.lumen.projector.Family;

/**
 * What Lumen Home asks about the projector (apps/home ProjectorBridge), authority {@value #AUTHORITY}. Read only. A model
 * without this provider has every tile and no battery.
 *
 * <ul>
 * <li>call("battery") gives a Bundle, query(content://org.lumen.projector.device/battery) one row, with the fields of
 *     {@link BatteryFacts}: level (int), adapter, charging, full, present, eco (boolean, in the row 0 or 1). While present is
 *     false the others say nothing.
 * <li>An observer of that Uri hears of every change of one of the six.
 * <li>call("caps") gives a Bundle with "unsupported": the tiles of Home's Projector tab that this projector does not have, by the
 *     tile's intent of apps/home InputSource.tiles ("section:eye", "miracast"). Home hides them.
 * <li>Any other method or Uri: null.
 * </ul>
 *
 * It needs no permission: Android gives the battery to every app (ACTION_BATTERY_CHANGED), and the rest is a list of tile
 * names. An answer never reaches the HAL, so a caller cannot make this app talk to the vendor. Any app can declare the authority on a
 * projector without this provider, so a reader checks that it belongs to the system's projector app.
 */
public final class DeviceStateProvider extends ContentProvider {
    private static final String TAG = "LumenBattery";
    public static final String AUTHORITY = "org.lumen.projector.device";
    static final String BATTERY = "battery", CAPS = "caps", UNSUPPORTED = "unsupported";
    static final Uri BATTERY_URI = Uri.parse("content://" + AUTHORITY + "/" + BATTERY);
    private static final String[] COLUMNS = {"level", "adapter", "charging", "full", "present", "eco"};

    /** What the last notification announced. */
    private static BatteryFacts sNotified;

    /** Nothing here: the provider starts with the process, before the app may do anything. */
    @Override
    public boolean onCreate() {
        return true;
    }

    /** The family read its battery: observers hear of it when one of the six values changed. Any thread, no HAL call. */
    public static void batteryRead(Context app) {
        if (app == null) return;
        BatteryFacts now = Family.battery();
        synchronized (DeviceStateProvider.class) {
            if (now.equals(sNotified)) return;
            sNotified = now;
        }
        try {
            app.getContentResolver().notifyChange(BATTERY_URI, null);
        } catch (Throwable t) {
            Log.w(TAG, "notifyChange: " + t);
        }
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle b = new Bundle();
        if (BATTERY.equals(method)) {
            BatteryFacts f = Family.battery();
            b.putInt("level", f.level);
            b.putBoolean("adapter", f.adapter);
            b.putBoolean("charging", f.charging);
            b.putBoolean("full", f.full);
            b.putBoolean("present", f.present);
            b.putBoolean("eco", f.eco);
            return b;
        }
        if (CAPS.equals(method)) {
            b.putStringArray(UNSUPPORTED, Family.unsupportedHomeTiles(getContext()));
            return b;
        }
        return null;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        if (uri == null || !BATTERY.equals(uri.getLastPathSegment())) return null;
        BatteryFacts f = Family.battery();
        MatrixCursor c = new MatrixCursor(COLUMNS, 1);
        c.addRow(new Object[] {f.level, bit(f.adapter), bit(f.charging), bit(f.full), bit(f.present), bit(f.eco)});
        Context ctx = getContext();
        if (ctx != null) c.setNotificationUri(ctx.getContentResolver(), BATTERY_URI);
        return c;
    }

    private static int bit(boolean v) {
        return v ? 1 : 0;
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
