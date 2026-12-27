// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.os.Bundle;
import android.os.IBinder;
import android.util.Log;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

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

    /** The Core as a {@link CorePort} (a module's ModuleLink): Map in, Map out; the session token travels as a Binder. */
    public static CorePort port(Context c) {
        Context app = c.getApplicationContext();
        return (op, args) -> toMap(call(app, op, toBundle(args)));
    }

    /**
     * Asks Core for a screen, beside its main thread, because every call waits: {@code show} gets the answer on the main thread, and nothing
     * when the screen is closed by then.
     */
    public static <T> void ask(Activity screen, Function<CorePort, T> question, Consumer<T> show) {
        CorePort core = port(screen);
        Thread t = new Thread(() -> {
            T answer = question.apply(core);
            screen.runOnUiThread(() -> {
                if (!screen.isFinishing()) show.accept(answer);
            });
        }, "lumen-core-question");
        t.setDaemon(true);
        t.start();
    }

    /** The values that travel between a module and Core, both ways. Any other one is left out. */
    public static Bundle toBundle(Map<String, Object> m) {
        Bundle b = new Bundle();
        if (m == null) return b;
        m.forEach((key, value) -> {
            if (value instanceof String v) b.putString(key, v);
            else if (value instanceof Boolean v) b.putBoolean(key, v);
            else if (value instanceof Integer v) b.putInt(key, v);
            else if (value instanceof Long v) b.putLong(key, v);
            else if (value instanceof String[] v) b.putStringArray(key, v);
            else if (value instanceof int[] v) b.putIntArray(key, v);
            else if (value instanceof byte[] v) b.putByteArray(key, v);       // level 9: a card's image
            else if (value instanceof IBinder v) b.putBinder(key, v);         // the session's token
        });
        return b;
    }

    static Map<String, Object> toMap(Bundle b) {
        Map<String, Object> m = new HashMap<>();
        for (String k : b.keySet()) {
            Object v = b.get(k);
            if (v != null) m.put(k, v);
        }
        return m;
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
