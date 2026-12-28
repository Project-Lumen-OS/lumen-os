// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.screen;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.media.tv.TvContract;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Handler;
import android.provider.Settings;
import android.util.Log;

import org.lumen.hdmiports.HdmiPorts;
import org.lumen.home.App;
import org.lumen.home.model.HomeLayout;
import org.lumen.home.proj.ProjectorBridge;
import org.lumen.home.ui.StatusView;
import org.lumen.home.watch.WatchLaunch;
import org.lumen.home.watch.WatchPick;
import org.lumen.home.weather.Weather;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * What Home hears of while it is on screen: the time, apps, drives, HDMI ports, the network, the battery, the updater, Continue
 * watching and a layout that somebody else wrote. Each one goes to the part of the page that it is about.
 */
public final class Events {
    private final Context mContext;
    private final App mApp;
    private final Handler mMain;
    private final HomeContent mContent;
    private final ClockAndWeather mClock;
    private final UpdateNotice mUpdate;
    private final StatusView mCorner;
    private final Runnable mOtherLayout;

    private final List<BroadcastReceiver> mReceivers = new ArrayList<>();
    private final List<ContentObserver> mObservers = new ArrayList<>();
    private boolean mUnlockedHeard;
    private HdmiPorts.Watch mPorts;
    private ConnectivityManager.NetworkCallback mNet;

    /** {@code otherLayout}: the settings backup or another app wrote the layout. */
    public Events(Context c, App app, Handler main, HomeContent content, ClockAndWeather clock, UpdateNotice update, StatusView corner,
                  Runnable otherLayout) {
        mContext = c;
        mApp = app;
        mMain = main;
        mContent = content;
        mClock = clock;
        mUpdate = update;
        mCorner = corner;
        mOtherLayout = otherLayout;
    }

    public void start() {
        hear(null, i -> {
            if (Intent.ACTION_SCREEN_ON.equals(i.getAction())) Weather.clearPause();   // a wake: ask again at once
            mClock.tick();
        }, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_LOCALE_CHANGED, Intent.ACTION_SCREEN_ON);
        hear("package", i -> mContent.loadSoon(watchApp(i)), Intent.ACTION_PACKAGE_ADDED, Intent.ACTION_PACKAGE_REMOVED, Intent.ACTION_PACKAGE_CHANGED);
        hear("file", i -> mContent.loadSoon(false), Intent.ACTION_MEDIA_MOUNTED, Intent.ACTION_MEDIA_UNMOUNTED, Intent.ACTION_MEDIA_REMOVED);
        // the updater's nudge (only holders of its OTA_STATE permission receive it): read its state again
        hear(null, i -> mUpdate.refresh(), ProjectorBridge.ACTION_UPDATE_STATE);
        mApp.setHomeListener(() -> mContent.loadSoon(false));
        // a cable in or out, a device asleep
        mPorts = HdmiPorts.watch(mContext, mMain, () -> mContent.loadSoon(false));
        unlocked();
        // Home's own writes are on screen already (or on the way): only another writer's layout is laid out. The settings
        // provider is direct boot aware, unlike TvProvider
        observe(Settings.Secure.getUriFor(HomeLayout.KEY), false, () -> {
            if (mContent.layoutOfOthers()) mOtherLayout.run();
        });
        network();
    }

    public void stop() {
        for (BroadcastReceiver r : mReceivers) quietly(() -> mContext.unregisterReceiver(r));
        for (ContentObserver o : mObservers) quietly(() -> mContext.getContentResolver().unregisterContentObserver(o));
        if (mNet != null) quietly(() -> mContext.getSystemService(ConnectivityManager.class).unregisterNetworkCallback(mNet));
        if (mPorts != null) mPorts.close();
        mApp.setHomeListener(null);
        mReceivers.clear();
        mObservers.clear();
        mUnlockedHeard = false;
        mNet = null;
        mPorts = null;
    }

    /** The update that waits, Continue watching and the battery. Nobody tells of them before the unlock, which calls this again. */
    public void unlocked() {
        if (mUnlockedHeard || !mApp.gate().unlocked()) return;
        mUnlockedHeard = true;
        mUpdate.refresh();
        observe(TvContract.WatchNextPrograms.CONTENT_URI, true, () -> mContent.loadSoon(false));
        observe(TvContract.PreviewPrograms.CONTENT_URI, true, () -> {
            if (!mApp.layout().current().recommendingApps().isEmpty()) mContent.loadSoon(false);
        });
        // the projector app of a projector with a battery of its own tells of it, after the unlock too. The others have nobody to ask
        if (!ProjectorBridge.hasDeviceState(mContext)) return;
        observe(ProjectorBridge.DEVICE_BATTERY_URI, false, this::battery);
        battery();
    }

    private void battery() {
        mApp.io().post(() -> {
            ProjectorBridge.Battery b = ProjectorBridge.battery(mContext);
            mMain.post(() -> mCorner.setBattery(b));
        });
    }

    private void network() {
        NetworkMark.show(mContext, mCorner);
        mNet = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network n) {
                mMain.post(() -> {
                    mContent.loadSoon(true);
                    Weather.clearPause();
                    mClock.refresh();
                    NetworkMark.show(mContext, mCorner);
                });
            }

            @Override
            public void onCapabilitiesChanged(Network n, NetworkCapabilities nc) {
                mMain.post(() -> NetworkMark.show(mContext, mCorner));
            }

            @Override
            public void onLost(Network n) {
                mMain.post(() -> NetworkMark.show(mContext, mCorner));
            }
        };
        try {
            mContext.getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(mNet);
        } catch (Throwable t) {
            mNet = null;
        }
    }

    /**
     * A package of the where-to-watch table was added, removed or changed: it may switch the TMDB showcase on or off
     * ({@link WatchPick#canPlay}), so the reload also asks the network lane for the titles.
     */
    private boolean watchApp(Intent i) {
        Uri u = i.getData();
        String pkg = u == null ? null : u.getSchemeSpecificPart();
        return pkg != null && WatchLaunch.table(mContext).of(pkg) != null;
    }

    private void hear(String scheme, Consumer<Intent> then, String... actions) {
        IntentFilter f = new IntentFilter();
        for (String a : actions) f.addAction(a);
        if (scheme != null) f.addDataScheme(scheme);
        BroadcastReceiver r = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                then.accept(i);
            }
        };
        mContext.registerReceiver(r, f, Context.RECEIVER_EXPORTED);
        mReceivers.add(r);
    }

    private void observe(Uri uri, boolean below, Runnable then) {
        ContentObserver o = new ContentObserver(mMain) {
            @Override
            public void onChange(boolean self) {
                then.run();
            }
        };
        try {
            mContext.getContentResolver().registerContentObserver(uri, below, o);
            mObservers.add(o);
        } catch (Throwable t) {
            Log.w(App.TAG, "no news of " + uri + ": " + t);
        }
    }

    private static void quietly(Runnable r) {
        try {
            r.run();
        } catch (Throwable ignored) {
            // it was not registered
        }
    }
}
