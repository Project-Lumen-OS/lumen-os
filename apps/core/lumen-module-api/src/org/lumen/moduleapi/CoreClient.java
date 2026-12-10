// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.os.Bundle;
import android.util.Log;

/**
 * The client side of Lumen Core (CoreProtocol): one call to the Core's provider of this image. Only a provider of a
 * system app is called (CoreProtocol.AUTHORITY resolved first; a non-system package can never answer), the caller
 * needs CoreProtocol.PERMISSION (granted to the Lumen module key and the image's platform key). A module's manifest
 * names the authority in its queries. Used by Lumen Store and by every module. Calls block for the Core's answer:
 * never on the main thread.
 */
public final class CoreClient {
    private static final String TAG = "LumenCoreClient";

    private CoreClient() {}

    /** The package of this image's Core, or null when no system app provides it. */
    public static String corePackage(Context c) {
        ProviderInfo p;
        try {
            p = c.getPackageManager().resolveContentProvider(CoreProtocol.AUTHORITY, PackageManager.MATCH_SYSTEM_ONLY);
        } catch (RuntimeException e) {
            return null;
        }
        if (p == null || p.applicationInfo == null || (p.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) == 0) return null;
        return p.packageName;
    }

    /** One call (blocks); an error Bundle when the image has no Core or the call failed. */
    public static Bundle call(Context c, String op, Bundle args) {
        if (corePackage(c) == null) return error(CoreProtocol.ERR_NOT_READY);
        try {
            Bundle out = c.getContentResolver().call(CoreProtocol.AUTHORITY, op, null, args == null ? new Bundle() : args);
            return out == null ? error(CoreProtocol.ERR_FAILED) : out;
        } catch (SecurityException e) {
            Log.w(TAG, op + ": " + e.getMessage());
            return error(CoreProtocol.ERR_DENIED);
        } catch (RuntimeException e) {
            Log.w(TAG, op + ": " + e);
            return error(CoreProtocol.ERR_FAILED);
        }
    }

    public static boolean ok(Bundle b) {
        return b != null && b.getBoolean(CoreProtocol.KEY_OK, false);
    }

    public static Bundle error(String why) {
        Bundle b = new Bundle();
        b.putBoolean(CoreProtocol.KEY_OK, false);
        b.putString(CoreProtocol.KEY_ERROR, why);
        return b;
    }
}
