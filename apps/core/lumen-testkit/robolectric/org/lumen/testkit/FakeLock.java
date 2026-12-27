// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import static org.robolectric.Shadows.shadowOf;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.robolectric.Robolectric;

/** The door of the child lock as the other apps reach it: Lumen Home with an answer that the test gives, and the sign that it writes for all. */
public final class FakeLock extends ContentProvider {
    /** Its signs: the lock is off; it acts everywhere; the same with HDMI 1 picked by the parent; the same with the time used up. */
    public static final String OFF = "lock=0\n", ACTS = "lock=1\nrange=global\nchild=0\nboot_pin=0\nboot_child=0\nallowed=\nboot=x\n",
            HDMI1_PICKED = ACTS.replace("allowed=", "allowed=input:" + FakePorts.id(1)), TIME_OVER = HDMI1_PICKED + "limit=1\n";

    /** OLDER: a Home of before the door, which only tells its state. */
    public enum Says { OPEN, ASKED, NOTHING, OLDER }

    /** What Home answers now, on any thread. */
    public static volatile Says says;
    /** The questions, "start com.films", "enter input:...", "left input:...". */
    public static final List<String> CALLS = new CopyOnWriteArrayList<>();
    /** The state that an older Home tells. */
    public static volatile String state;
    /** What the password screen would start. */
    public static volatile Intent then;

    /** Lumen Home is on the projector. {@code sign} null: it has not said yet how the lock stands. */
    public static void install(Context app, String sign, Says answer) {
        CALLS.clear();
        then = null;
        says = answer;
        ProviderInfo i = new ProviderInfo();
        i.authority = "org.lumen.parental";
        i.name = FakeLock.class.getName();
        i.packageName = app.getPackageName();
        i.applicationInfo = app.getApplicationInfo();
        shadowOf(app.getPackageManager()).addOrUpdateProvider(i);
        Robolectric.setupContentProvider(FakeLock.class, i.authority);
        sign(app, sign);
    }

    public static void sign(Context app, String sign) { Settings.Global.putString(app.getContentResolver(), "lumen_child_lock", sign); }

    /** The first setup is over. */
    public static void setupDone(Context app) {
        for (String flag : new String[] {"user_setup_complete", "tv_user_setup_complete"}) Settings.Secure.putInt(app.getContentResolver(), flag, 1);
    }

    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String key, Bundle extras) {
        Bundle b = new Bundle();
        boolean older = says == Says.OLDER;
        if ("state".equals(method)) {
            b.putBoolean("ok", older);
            b.putString("state", state);
            return b;
        }
        if (!"left".equals(method)) then = extras.getParcelable("then", Intent.class);
        b.putBoolean("ok", !older);
        b.putBoolean("asked", says == Says.ASKED);
        CALLS.add(method + " " + key);
        return says == Says.NOTHING ? null : b;
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }

    @Override public String getType(Uri u) { return null; }

    @Override public Uri insert(Uri u, ContentValues v) { return null; }

    @Override public int delete(Uri u, String s, String[] a) { return 0; }

    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
