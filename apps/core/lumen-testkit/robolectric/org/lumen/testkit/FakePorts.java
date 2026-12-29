// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import static org.robolectric.Shadows.shadowOf;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.media.tv.TvInputInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.UserHandle;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.robolectric.Robolectric;

/**
 * The HDMI app as every other app reaches it, on a projector with three ports: a soundbar on the first, a console on the second, which is
 * on screen, and nothing on the third. Lumen Home and the menu are asked about the same one, and {@link #SAID} is what both have to say,
 * with the names that the user gave the ports in Android in place of its own.
 */
public final class FakePorts extends ContentProvider {
    /** The number, the name of the port, the name of the device, the text of the state, whether it is on screen. */
    public static final String[][] SAID = {
            {"1", "HDMI 1 (ARC)", "LG WOWCAST", "lumen_asleep", ""},
            {"2", "HDMI 2", "PlayStation 5", "lumen_connected", "on screen"},
            {"3", "HDMI 3", "", "lumen_not_connected", ""}};
    private static final String AUTHORITY = "org.lumen.tvinput.hdmistate";
    private static final String[] STATES = {"asleep", "on", "disconnected"}, KINDS = {"other", "console", "other"};

    /** The ports on screen. */
    public static int[] shown;
    /** What was written: "boot_source=2". */
    public static final List<String> WRITTEN = new ArrayList<>();

    /** The HDMI app is installed and runs. */
    public static void install(Context app) {
        shown = new int[] {2};
        WRITTEN.clear();
        ProviderInfo i = new ProviderInfo();
        i.authority = AUTHORITY;
        i.name = FakePorts.class.getName();
        i.packageName = app.getPackageName();
        i.applicationInfo = app.getApplicationInfo();
        shadowOf(app.getPackageManager()).addOrUpdateProvider(i);
        Robolectric.setupContentProvider(FakePorts.class, AUTHORITY);
    }

    /** The input of an HDMI port, with the number that the vendor gave its device: that of the port with XGIMI. */
    public static String id(int port) { return "org.lumen.tvinput/.HdmiInputService/HW" + port; }

    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        Bundle b = new Bundle();
        if ("set_hdmi_pref".equals(method)) {
            WRITTEN.add(arg + "=" + extras.get("value"));
            b.putBoolean("ok", true);
        } else if ("hdmi_state".equals(method)) {
            b.putIntArray("port_ids", new int[] {3, 1, 2});                       // the provider promises no order
            b.putIntArray("ports", shown);
            b.putBoolean("active", shown.length > 0);
            Map<String, String> named = TvInputInfo.TvInputSettings.getCustomLabels(getContext(), UserHandle.myUserId());
            for (int i = 0; i < SAID.length; i++) {
                Bundle p = new Bundle();
                p.putString("input_id", id(i + 1));
                p.putString("label", named.getOrDefault(id(i + 1), SAID[i][1]));
                p.putString("title", SAID[i][2]);
                p.putString("kind", KINDS[i]);
                p.putString("device_state", STATES[i]);
                b.putBundle("port_" + SAID[i][0], p);
            }
        }
        return b;
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }

    @Override public String getType(Uri u) { return null; }

    @Override public Uri insert(Uri u, ContentValues v) { return null; }

    @Override public int delete(Uri u, String s, String[] a) { return 0; }

    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
