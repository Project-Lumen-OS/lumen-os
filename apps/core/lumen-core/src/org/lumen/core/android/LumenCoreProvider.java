// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core.android;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;
import android.util.Log;

import java.util.Map;

import org.lumen.core.CoreCalls;
import org.lumen.moduleapi.CoreClient;
import org.lumen.moduleapi.CoreProtocol;

/**
 * The door of Lumen Core (CoreProtocol): a provider call carries the operation and its arguments, CoreCalls answers.
 * Exported under CoreProtocol.PERMISSION (signature|knownSigner) in each projector manifest; Android does not check a
 * provider's permission for call(), so every call checks it here, and the caller's signer again (CoreGuard). No query,
 * insert, update or delete: those answer nothing. Binder threads: Core gets the menu engine on the main thread
 * (CoreHolder.engine, MenuThread) and the engine hops there for each device call itself.
 */
public final class LumenCoreProvider extends ContentProvider {
    private static final String TAG = "LumenCore";
    private volatile CoreGuard guard;

    @Override public boolean onCreate() { return true; }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Context c = getContext();
        if (c == null) return null;
        int uid = Binder.getCallingUid();
        CoreCalls.Caller who = permitted(c, uid) ? guard(c).classify(uid) : new CoreCalls.Caller(false, false, "uid:" + uid);
        Map<String, Object> out = CoreHolder.calls().call(who, method, Bundles.toMap(extras));
        if (!who.trusted()) Log.w(TAG, "denied " + method + " for " + who);
        return CoreClient.toBundle(out);
    }

    private CoreGuard guard(Context c) {
        CoreGuard g = guard;
        if (g == null) {
            java.util.Set<String> certs = CoreHolder.moduleCerts;
            guard = g = new CoreGuard(c.getApplicationContext(), certs != null ? certs : CoreGuard.moduleCerts(c));
        }
        return g;
    }

    static boolean permitted(Context c, int uid) {
        return uid == Process.myUid() || c.checkCallingPermission(CoreProtocol.PERMISSION) == PackageManager.PERMISSION_GRANTED;
    }

    @Override public Cursor query(Uri uri, String[] p, String s, String[] a, String o) { return null; }

    @Override public String getType(Uri uri) { return null; }

    @Override public Uri insert(Uri uri, ContentValues v) { return null; }

    @Override public int delete(Uri uri, String s, String[] a) { return 0; }

    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
