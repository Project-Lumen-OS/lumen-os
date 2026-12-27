/*
 * AirPlay receiver service: keeps the native UxPlay server (libz9xairplay) running and advertised. What a phone plays on it is
 * ReceiverSession, which MirrorActivity shows.
 *
 * Foreground service of type connectedDevice (prerequisite CHANGE_WIFI_MULTICAST_STATE),
 * started at boot (BootReceiver), by the casting page (CastActivity) and by WatchdogJob (which brings it
 * back when its process is gone but not marked "bad"; see WatchdogJob for what it cannot
 * do). Not android:persistent on purpose (no endless crash loop; see AndroidManifest.xml).
 * The native server is health-checked (network changes, every minute) and restarted if its
 * RTSP/HTTP thread has died; the same check re-registers a missing mDNS service.
 * A failed start (library load, NativeBridge.create, no free port 7000-7010, any
 * exception) is never final: it is retried after 5 s, 15 s, 60 s and then every 5 min (sooner
 * when a network comes up, or when WatchdogJob runs), and the notification / settings status
 * say so, so the projector never stays un-advertised silently. Likewise, while RUNNING but not
 * advertised over mDNS for 30 s (NsdPublisher.notVisible: registration failing / stuck / no
 * network), the notification and the settings status say "not visible on the network, retrying".
 *
 * Ported to Java from jqssun/android-airplay-server v0.0.31 service/AirPlayService.kt
 * (GPL-3.0), reduced to what a projector needs: video and audio are rendered natively, the
 * Compose UI is replaced by MirrorActivity, Media3 by HlsPlayer (MediaPlayer).
 *
 * What it holds has a class each: NativeServer (the server and its thread), NsdPublisher (mDNS), NetworkWatch,
 * ReceiverLocks, SessionFocus, MirroringPause, PlayerSession (media keys), ScreenRoute (who draws), ReceiverNotice.
 * Everything here runs on the main thread; the calls of the native server come in on its threads (Cb).
 *
 * Copyright (C) jqssun / android-airplay-server contributors
 * Copyright (C) 2026 Z9X project
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.lumen.airplay;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

import java.util.ArrayList;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

public final class AirPlayService extends Service {
    static final String TAG = "LumenAirPlay";

    static final String ACTION_START = "org.lumen.airplay.action.START";
    static final String ACTION_RELOAD = "org.lumen.airplay.action.RELOAD";

    private static final long NET_SETTLE_MS = 2000;
    private static final long HEALTH_CHECK_MS = 60_000;
    /** Back-off of the start retries: 5 s, 15 s, 60 s, then every 5 min. */
    private static final long[] START_RETRY_MS = {5_000, 15_000, 60_000, 5 * 60_000};

    /** UI listener (main thread). */
    interface Listener { void onAirPlayStateChanged(); }

    private static AirPlayService sInstance;

    /** The running service or null (main thread). */
    static AirPlayService instance() { return sInstance; }

    /** Starts (or reloads) the service if AirPlay is enabled, stops it otherwise. */
    static void reload(Context c) {
        Intent i = new Intent(c, AirPlayService.class).setAction(ACTION_RELOAD);
        try {
            c.startForegroundService(i);
        } catch (Throwable t) {
            Log.w(TAG, "start service: " + t);
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private int gen;                        // main thread: generation of the current server
    private Prefs.Config config;            // config of the running / starting server
    private int startFailures;              // main thread: failed starts since the last success

    // ---- server state (main thread) ----
    ServerState serverState = ServerState.STOPPED;
    int port;
    String advertisedName = "";

    /** Settings.Global device_name changes (Lumen Setup, Android Settings): re-advertise, debounced. */
    private static final long NAME_DEBOUNCE_MS = 500;
    private static final long NAME_SESSION_RETRY_MS = 30_000;
    private ContentObserver nameObserver;
    private final Runnable nameChanged = this::onDeviceNameChanged;

    /** UI listeners; static so a screen can register before the service instance exists. */
    private static final ArrayList<Listener> sListeners = new ArrayList<>();
    private final Set<String> trusted = ConcurrentHashMap.newKeySet();

    private SharedPreferences prefs;
    private NativeServer server;
    private NsdPublisher nsd;
    /** What a phone plays here now, and all that it holds of the projector. */
    ReceiverSession session;
    private ReceiverLocks locks;
    private NetworkWatch networks;
    private ReceiverNotice notice;

    // ------------------------------------------------------------------ lifecycle

    @Override
    public void onCreate() {
        super.onCreate();
        sInstance = this;
        prefs = Prefs.get(this);
        trusted.addAll(Prefs.trusted(prefs));
        server = new NativeServer(main);
        locks = new ReceiverLocks(this);
        networks = new NetworkWatch(getSystemService(ConnectivityManager.class), main, this::onNetworks);
        nsd = new NsdPublisher(this, main, this::told);      // advertised or not: "not visible on the network"
        notice = new ReceiverNotice(this);
        session = new ReceiverSession(this, main, server, locks, this::told);
        watchDeviceName();
        notifyListeners();
    }

    private void watchDeviceName() {
        try {
            nameObserver = new ContentObserver(main) {
                @Override public void onChange(boolean selfChange, Uri uri) {
                    main.removeCallbacks(nameChanged);
                    main.postDelayed(nameChanged, NAME_DEBOUNCE_MS);
                }
            };
            getContentResolver().registerContentObserver(Settings.Global.getUriFor(Settings.Global.DEVICE_NAME),
                    false, nameObserver);
        } catch (Throwable t) {
            nameObserver = null;
            Log.w(TAG, "device name observer: " + t);
        }
    }

    /** Main thread: the device name changed; the receiver is re-created (new mDNS records) if it is ours. */
    private void onDeviceNameChanged() {
        if (config == null || serverState == ServerState.STOPPED) return;      // not running: next start reads it
        if (new Prefs.Config(this).sameAs(config)) return;                     // an AirPlay-only name is set
        if (session.active()) {
            // never cut a running mirror / audio session for a rename: retry later
            main.postDelayed(nameChanged, NAME_SESSION_RETRY_MS);
            return;
        }
        Log.i(TAG, "device name changed: re-advertising");
        applyConfig();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // a service started with startForegroundService must call startForeground, even to stop
        notice.promote(notificationText());
        if (!prefs.getBoolean(Prefs.ENABLED, Prefs.DEF_ENABLED)) {
            Log.i(TAG, "AirPlay is turned off");
            WatchdogJob.cancel(this);
            shutdownServer();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }
        WatchdogJob.schedule(this);
        applyConfig();
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        main.removeCallbacks(nameChanged);
        session.quiet();   // before the thread of the server quits
        if (nameObserver != null) {
            getContentResolver().unregisterContentObserver(nameObserver);
            nameObserver = null;
        }
        shutdownServer();
        server.quit();
        session.release();
        if (sInstance == this) sInstance = null;
        notifyListeners();
        super.onDestroy();
    }

    // ------------------------------------------------------------------ server control

    /** (Re)creates the native server when the settings differ from the running one. */
    private void applyConfig() {
        Prefs.Config c = new Prefs.Config(this);
        if (c.sameAs(config) && (serverState == ServerState.RUNNING || serverState == ServerState.STARTING)) {
            return;
        }
        boolean restart = serverState != ServerState.STOPPED;
        if (config != null && !c.sameAs(config)) startFailures = 0;   // new settings: fresh back-off
        main.removeCallbacks(retryStart);
        config = c;
        final int g = ++gen;
        if (restart) {
            if (serverState != ServerState.ERROR) Log.i(TAG, "settings changed, restarting the receiver");
            session.end(true);
            nsd.unpublish();
            server.stop(session::serverGone);
        }
        serverState = ServerState.STARTING;
        locks.holdMulticast();
        networks.start();
        notifyListeners();
        server.start(this, c, new Cb(this, g), up -> onStarted(g, c, up), why -> onStartFailed(g, why));
    }

    private void shutdownServer() {
        boolean wasUp = serverState != ServerState.STOPPED;
        gen++;
        serverState = ServerState.STOPPED;   // first, so no notification is re-posted while stopping
        config = null;
        main.removeCallbacks(healthCheck);
        main.removeCallbacks(retryStart);
        startFailures = 0;
        session.end(true);
        nsd.unpublish();
        main.removeCallbacks(republish);
        networks.stop();
        locks.letMulticast();
        if (wasUp) server.stop(session::serverGone);
        notifyListeners();
    }

    private void onStarted(int g, Prefs.Config c, NativeServer.Up up) {
        if (g != gen) return;   // superseded; its stop is already queued
        if (startFailures > 0) Log.i(TAG, "AirPlay receiver started after " + startFailures + " failed attempt(s)");
        startFailures = 0;
        main.removeCallbacks(retryStart);
        serverState = ServerState.RUNNING;
        port = up.port;
        advertisedName = c.name;
        String rn = up.raopName != null && !up.raopName.isEmpty() ? up.raopName : c.name;
        nsd.publish(c.name, rn, port, up.raopTxt, up.airplayTxt);
        Log.i(TAG, "AirPlay receiver on port " + port);
        session.serverThere();
        told();
        main.removeCallbacks(healthCheck);
        main.postDelayed(healthCheck, HEALTH_CHECK_MS);
    }

    private final Runnable healthCheck = this::checkServerHealth;

    /**
     * Main thread: asks the native server (on its thread) whether its RTSP/HTTP thread is
     * still serving, and restarts the receiver if it is not: it would otherwise stay
     * advertised and show RUNNING while accepting nothing. Runs every HEALTH_CHECK_MS and on
     * network changes.
     */
    private void checkServerHealth() {
        main.removeCallbacks(healthCheck);
        if (serverState != ServerState.RUNNING) return;
        main.postDelayed(healthCheck, HEALTH_CHECK_MS);
        nsd.check();   // a registration that is missing or never completed: register it again
        final int g = gen;
        server.check(() -> {
            if (g != gen || serverState != ServerState.RUNNING) return;
            Log.w(TAG, "the AirPlay server thread has stopped; restarting the receiver");
            config = null;   // forces applyConfig to recreate the native server
            applyConfig();
        });
    }

    private void onStartFailed(int g, String why) {
        if (g != gen) return;
        serverState = ServerState.ERROR;
        long delay = START_RETRY_MS[Math.min(startFailures, START_RETRY_MS.length - 1)];
        startFailures++;
        Log.e(TAG, "AirPlay receiver could not start (" + why + "), failure " + startFailures
                + ", retrying in " + delay / 1000 + " s");
        main.removeCallbacks(retryStart);
        main.postDelayed(retryStart, delay);
        told();
    }

    /** Main thread: a failed start is retried (back-off in START_RETRY_MS) as long as AirPlay is on. */
    private final Runnable retryStart = () -> {
        if (serverState != ServerState.ERROR) return;
        if (!prefs.getBoolean(Prefs.ENABLED, Prefs.DEF_ENABLED)) return;
        Log.i(TAG, "retrying the AirPlay receiver start (attempt " + (startFailures + 1) + ")");
        config = null;   // forces applyConfig to create the native server again
        applyConfig();
    };

    /** WatchdogJob / a network coming up: retry a failed start now instead of at the back-off time. */
    void retryIfFailed(String why) {
        if (serverState != ServerState.ERROR) return;
        Log.i(TAG, "start retry brought forward: " + why);
        main.removeCallbacks(retryStart);
        main.postDelayed(retryStart, NET_SETTLE_MS);
    }

    // ------------------------------------------------------------------ native callbacks

    /**
     * NativeBridge.Callback for one server generation. Runs on native threads: only posts to
     * the main thread (stale generations are ignored there). Every method is declared here,
     * because the native side looks them up on this class.
     */
    static final class Cb implements NativeBridge.Callback {
        private final AirPlayService s;
        private final int g;

        Cb(AirPlayService s, int g) {
            this.s = s;
            this.g = g;
        }

        private void post(Runnable r) {
            s.main.post(() -> {
                if (g == s.gen) r.run();
            });
        }

        @Override public void onEvent(int what, int a, int b) { post(() -> s.session.event(what, a, b)); }
        @Override public void onPin(String pin) { post(() -> s.session.code(pin)); }
        @Override public void onMetadata(byte[] dmap) {
            Dmap.Track t = Dmap.track(dmap);
            post(() -> s.session.track(t));
        }
        @Override public void onCoverArt(byte[] image) {
            Bitmap bmp = s.session.decode(image);
            post(() -> s.session.cover(bmp));
        }
        @Override public void onProgress(long start, long current, long end) {
            post(() -> s.session.progress(start, current, end));
        }
        @Override public void onDacp(String dacpId, String activeRemote) {
            post(() -> s.session.dacp().update(dacpId, activeRemote));
        }
        @Override public void onVideoPlay(String url, float startSec) { post(() -> s.session.playVideo(url, startSec)); }
        @Override public void onVideoScrub(float sec) { post(() -> s.session.player().scrub(sec)); }
        @Override public void onVideoRate(float rate) { post(() -> s.session.player().setRate(rate)); }
        @Override public void onVideoStop() { post(() -> s.session.endVideo(false)); }
        @Override public boolean isTrustedClient(String pk) { return pk != null && s.trusted.contains(pk); }
        @Override public void onTrustClient(String deviceId, String pk, String name) {
            if (pk == null || pk.isEmpty()) return;
            Log.i(TAG, "one more sender is trusted");
            s.trusted.add(pk);
            s.main.post(s::saveTrusted);          // also when this server is on its way out: the user has given the code
        }
    }

    private void saveTrusted() {
        prefs.edit().putStringSet(Prefs.TRUSTED, new TreeSet<>(trusted)).apply();
    }

    /** False: the disk did not take it, and the phones are trusted again when the receiver starts anew. */
    static boolean forgetTrusted(Context c) {
        boolean gone = Prefs.get(c).edit().remove(Prefs.TRUSTED).commit();
        AirPlayService s = sInstance;
        if (s != null) s.trusted.clear();
        return gone;
    }

    static void addListener(Listener l) {
        if (!sListeners.contains(l)) sListeners.add(l);
    }

    static void removeListener(Listener l) {
        sListeners.remove(l);
    }

    /** Something that the notification and the screens show has changed. */
    private void told() {
        updateNotification();
        notifyListeners();
    }

    private static void notifyListeners() {
        for (Listener l : new ArrayList<>(sListeners)) l.onAirPlayStateChanged();
    }

    // ------------------------------------------------------------------ network changes

    private final Runnable republish = () -> {
        if (serverState != ServerState.RUNNING) return;
        Log.i(TAG, "network changed, re-announcing AirPlay");
        nsd.republish();
        checkServerHealth();
    };

    private void onNetworks(NetworkAddresses.Change c) {
        // the receiver failed to start: a network that came up / changed is worth a retry now
        if (serverState == ServerState.ERROR && networks.up() && c != NetworkAddresses.Change.SAME) retryIfFailed("network changed");
        // a network is up: retry a registration that failed (or gave up) while it was not
        if (networks.up() && serverState == ServerState.RUNNING) {
            nsd.ensureRegistered();
            checkServerHealth();   // httpd may have died on a network error meanwhile
        }
        if (c != NetworkAddresses.Change.OTHER) return;   // the first report after a start: the initial publish covers it
        main.removeCallbacks(republish);
        if (networks.up()) main.postDelayed(republish, NET_SETTLE_MS);
    }

    // ------------------------------------------------------------------ what it says of itself

    private String notificationText() {
        if (serverState == ServerState.ERROR) return getString(R.string.notif_error);
        if (session.pin != null) return getString(R.string.notif_pin, session.pin);
        if (session.active()) return getString(R.string.notif_session);
        if (notVisible()) return getString(R.string.notif_not_visible);
        return getString(R.string.notif_ready, config != null ? config.name : Prefs.name(this));
    }

    /** RUNNING, but the mDNS advertisement has been missing for a while (retries go on). */
    boolean notVisible() {
        return serverState == ServerState.RUNNING && nsd != null && nsd.notVisible();
    }

    private void updateNotification() {
        if (serverState != ServerState.STOPPED) notice.update(notificationText());
    }
}
