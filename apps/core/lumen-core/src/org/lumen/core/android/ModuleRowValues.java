// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.content.Context;
import android.os.Bundle;
import android.util.Log;

import org.lumen.moduleapi.CoreProtocol;

/**
 * A module row's value through the module's row provider (authority {@code <package>.lumen_module}, protected by
 * CoreProtocol.HOST_PERMISSION, which only this image's platform-signed apps hold): "get" and "set" with the row id,
 * the value a string (toggle "on" / "off", choice a token). Blocks on the module's process: never on the main thread.
 */
public final class ModuleRowValues {
    private static final String TAG = "LumenCore";

    private ModuleRowValues() {}

    /** The row's value, or null when the module did not answer. */
    public static String get(Context c, String pkg, String id) {
        Bundle r = call(c, pkg, CoreProtocol.METHOD_GET, id, null);
        return r == null ? null : r.getString(CoreProtocol.KEY_VALUE);
    }

    /** Writes the row's value; true when the module took it. */
    public static boolean set(Context c, String pkg, String id, String value) {
        Bundle r = call(c, pkg, CoreProtocol.METHOD_SET, id, value);
        return r != null && r.getBoolean(CoreProtocol.KEY_OK, false);
    }

    private static Bundle call(Context c, String pkg, String method, String id, String value) {
        Bundle extras = new Bundle();
        if (value != null) extras.putString(CoreProtocol.KEY_VALUE, value);
        try {
            return c.getContentResolver().call(CoreProtocol.authority(pkg), method, id, extras);
        } catch (RuntimeException e) {
            Log.w(TAG, pkg + " " + method + " " + id + ": " + e);
            return null;
        }
    }
}
