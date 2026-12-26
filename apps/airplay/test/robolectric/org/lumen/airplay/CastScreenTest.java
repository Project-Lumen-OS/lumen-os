/*
 * Copyright (C) 2026 Lumen OS
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package org.lumen.airplay;

import static com.google.common.truth.Truth.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import java.time.Duration;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.testkit.NamedResources;
import org.lumen.testkit.NoVirtualDevices;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.util.ReflectionHelpers;

/** The casting screen of a projector on a cable: screen mirroring needs Wi-Fi all the same, and the user has the last word. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "w1920dp-h1080dp-mdpi", shadows = {NamedResources.class, NoVirtualDevices.class})
public final class CastScreenTest {
    /** The receiver of screen mirroring of the image. */
    public static final class Receiver extends ContentProvider {
        static boolean enabled;

        @Override public Bundle call(String method, String arg, Bundle extras) {
            Bundle b = new Bundle();
            b.putBoolean("enabled", enabled);
            b.putString("code", enabled ? "NO_WIFI" : "OFF");
            b.putString("name", "projector");
            return b;
        }

        @Override public boolean onCreate() { return true; }
        @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
        @Override public String getType(Uri u) { return null; }
        @Override public Uri insert(Uri u, ContentValues v) { return null; }
        @Override public int delete(Uri u, String s, String[] a) { return 0; }
        @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
    }

    private final Application app = RuntimeEnvironment.getApplication();
    private final WifiManager wifi = app.getSystemService(WifiManager.class);
    private ActivityController<CastActivity> screen;

    @Before
    public void aProjectorOnACable() {
        NamedResources.use(R.class);
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
        Receiver.enabled = true;
        PackageInfo p = new PackageInfo();
        p.packageName = OtherReceivers.MIRACAST;
        p.applicationInfo = new ApplicationInfo();
        p.applicationInfo.packageName = OtherReceivers.MIRACAST;
        p.applicationInfo.flags = ApplicationInfo.FLAG_SYSTEM;
        ProviderInfo provider = new ProviderInfo();
        provider.packageName = OtherReceivers.MIRACAST;
        provider.name = Receiver.class.getName();
        provider.authority = OtherReceivers.MIRACAST;
        provider.applicationInfo = p.applicationInfo;
        p.providers = new ProviderInfo[] {provider};
        shadowOf(app.getPackageManager()).installPackage(p);
        ShadowContentResolver.registerProviderInternal(OtherReceivers.MIRACAST, Robolectric.setupContentProvider(Receiver.class, OtherReceivers.MIRACAST));
        wifi.setWifiEnabled(false);
        screen = Robolectric.buildActivity(CastActivity.class);
    }

    @After
    public void close() { screen.pause().stop().destroy(); }

    /** {@code ms} go by for the screen and for what it asks beside it. */
    private void pass(long ms) {
        Handler worker = ReflectionHelpers.getField(ReflectionHelpers.getField(screen.get(), "others"), "worker");
        for (long t = 0; t < ms; t += 500) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
            shadowOf(worker.getLooper()).idle();
        }
    }

    @Test
    public void theOpenScreenTurnsWifiOnOnce() {
        screen.setup();
        pass(1_000);
        assertThat(wifi.isWifiEnabled()).isTrue();
        wifi.setWifiEnabled(false);                              // the user, while it is open
        pass(30_000);
        assertThat(wifi.isWifiEnabled()).isFalse();
        screen.pause();
        pass(10_000);
        assertThat(wifi.isWifiEnabled()).isFalse();
        screen.resume();                                         // opened again
        pass(1_000);
        assertThat(wifi.isWifiEnabled()).isTrue();
    }

    /** The page looks at the receivers all the time. A press that is under way meanwhile finds its row again. */
    @Test
    public void aRowStaysWhileNothingChanges() {
        screen.setup();
        pass(5_000);
        View row = ReflectionHelpers.getField(screen.get(), "firstRow");
        assertThat(row.requestFocus()).isTrue();
        pass(30_000);
        assertThat(screen.get().getCurrentFocus()).isSameInstanceAs(row);
        Receiver.enabled = false;
        pass(5_000);
        assertThat(row.isAttachedToWindow()).isFalse();
        assertThat(screen.get().getCurrentFocus().getTag()).isEqualTo(row.getTag());
    }

    @Test
    public void withScreenMirroringOffWifiStaysAsItIs() {
        Receiver.enabled = false;
        screen.setup();
        pass(30_000);
        assertThat(wifi.isWifiEnabled()).isFalse();
    }
}
