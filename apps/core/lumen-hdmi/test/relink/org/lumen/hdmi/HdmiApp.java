// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

import org.lumen.hdmiports.HdmiPorts;
import org.robolectric.Robolectric;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The app of the HDMI inputs in a test, as far as others ask it: the ports that it shows. It writes down what it is told of their signal. */
public final class HdmiApp extends ContentProvider {
    /** "1 none", "2 signal". */
    public static final List<String> TOLD = Collections.synchronizedList(new ArrayList<>());
    private static volatile int[] ports = {};

    public static void install(Application app) {
        ProviderInfo i = new ProviderInfo();
        i.authority = HdmiPorts.AUTHORITY;
        i.name = HdmiApp.class.getName();
        i.packageName = app.getPackageName();
        i.applicationInfo = app.getApplicationInfo();
        shadowOf(app.getPackageManager()).addOrUpdateProvider(i);
        Robolectric.setupContentProvider(HdmiApp.class, HdmiPorts.AUTHORITY);
    }

    /** These ports are on screen now, and whoever watches the app hears of it. */
    public static void shows(Application app, int... now) {
        ports = now;
        app.getContentResolver().notifyChange(HdmiPorts.PORTS_URI, null);
    }

    /** Nothing is on screen, and the app under test knows no input window. */
    public static void forget() {
        ports = new int[0];
        TOLD.clear();
        Object window = InputWindow.get();
        ReflectionHelpers.setField(window, "host", null);
        ReflectionHelpers.setField(window, "session", InputWindow.NONE);
        ReflectionHelpers.setField(window, "source", -1);
        ReflectionHelpers.setField(window, "before", new int[0]);
    }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        Bundle b = new Bundle();
        if ("set_signal".equals(method)) {
            TOLD.add(extras.getInt("port") + (extras.getBoolean("none") ? " none" : " signal"));
            b.putBoolean("ok", true);
            return b;
        }
        b.putIntArray("ports", ports);
        b.putBoolean("announces_sessions", true);
        return b;
    }

    @Override public boolean onCreate() { return true; }

    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }

    @Override public String getType(Uri u) { return null; }

    @Override public Uri insert(Uri u, ContentValues v) { return null; }

    @Override public int delete(Uri u, String s, String[] a) { return 0; }

    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
